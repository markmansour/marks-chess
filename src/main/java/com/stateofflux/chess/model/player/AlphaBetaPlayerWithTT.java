package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

import static com.stateofflux.chess.App.uci_logger;

public class AlphaBetaPlayerWithTT extends BasicNegaMaxPlayer {
    final static Logger logger = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
    final static Logger xml = LoggerFactory.getLogger("com.stateofflux.chess.alpha-beta-debugging");

    private static final long DEFAULT_TIME_ALLOCATION = TimeUnit.MINUTES.toNanos(5);
    private static final long DEFAULT_INCREMENT_ALLOCATION = TimeUnit.SECONDS.toNanos(5);

    private TranspositionTable tt;
    private int tableHits;
    private final Timer timer;
    private long increment;
    private boolean timedOut;
    private Move lastMove;
    private List<Move> principalVariation = new ArrayList<>();
    private List<Move> rootBestMoves = new ArrayList<>();   // equal-scoring root moves of the current search
    private boolean hashMoveOrdering = true;
    private boolean noDeadline;
    private int hashSizeInMb = TranspositionTable.DEFAULT_HASH_SIZE_IN_MB;
    private int timeCheckCounter;

    /** Nodes between clock reads. Must be a power of two. */
    static final int TIME_CHECK_INTERVAL = 256;

    public AlphaBetaPlayerWithTT(PlayerColor color, Evaluator evaluator) {
        this(color, evaluator, DEFAULT_TIME_ALLOCATION);
    }

    public AlphaBetaPlayerWithTT(PlayerColor color, Evaluator evaluator, long timeAllocatedForPlayer) {
        this(color, evaluator, timeAllocatedForPlayer, System::nanoTime);
    }

    /** @param clock monotonic nanosecond source; tests inject their own. */
    public AlphaBetaPlayerWithTT(PlayerColor color, Evaluator evaluator, long timeAllocatedForPlayer, LongSupplier clock) {
        super(color, evaluator);
        tt = new TranspositionTable();
        tableHits = 0;
        timer = Timer.create(timeAllocatedForPlayer, clock);
        timedOut = false;
    }

    @Override
    protected Comparator<Move> getComparator() {
        if (this.moveComparator == null)
            this.moveComparator = new MvvLvaMoveComparator();

        return moveComparator;
    }

    // in Nanos.
    @Override
    public void setIncrement(long increment) {
        this.increment = increment;
        this.noDeadline = false;
    }

    @Override
    public void setNoDeadline() {
        this.noDeadline = true;
    }

    // in Nanos.  An unset increment (0) falls back to the default allocation for non-UCI callers.
    public long getIncrement() {
        if (noDeadline)
            return Timer.NO_DEADLINE;
        return (this.increment == 0) ? DEFAULT_INCREMENT_ALLOCATION : this.increment;
    }

    @Override
    public void reset() {
        super.reset();
        tableHits = 0;
        tt.clear();
    }

    @Override
    public Move getNextMove(Game game) {
        reset();
        timeCheckCounter = 0;
        timedOut = false;

        // A single legal move needs no search.
        MoveList<Move> rootMoves = game.generateMoves();
        if (rootMoves.size() == 1) {
            Move only = rootMoves.get(0);
            principalVariation = new ArrayList<>(List.of(only));
            return only;
        }

        timer.startIncrementCountdown(getIncrement());
        int maxDepth = getSearchDepth();
        List<Move> bestVariation = new ArrayList<>();
        List<Move> chosenRootMoves = new ArrayList<>();

        // Set the ply unless the caller has already set the ply string
        if(xml.isDebugEnabled() && MDC.getCopyOfContextMap() != null && !MDC.getCopyOfContextMap().containsKey("ply"))
            MDC.put("ply", String.format("%03d", game.getClock()));

        uci_logger.atDebug().log("info string depth set to {}; increment set to {}ms", maxDepth, getIncrement() == Timer.NO_DEADLINE ? -1 : TimeUnit.NANOSECONDS.toMillis(getIncrement()));

        logger.atDebug().log("starting iterative deepening with fen: \"{}\"", game.asFen());

         xml.atDebug().log("<chess player=\"{}\" search-depth=\"{}\" fen-string=\"{}\">", game.getActivePlayerColor(), maxDepth, game.asFen());

        // Iterative Deepening loop
        for (int depth = 1; depth <= maxDepth && !timedOut; depth++) {
            xml.atDebug().log("<iteration depth=\"{}\">", depth);

            List<Move> currentVariation = new ArrayList<>();
            int score = alphaBeta(game, depth, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 0, currentVariation);

            // throw away timed out values.  Is there a way to use them?
            if (!currentVariation.isEmpty() && !timedOut) {
                bestVariation = new ArrayList<>(currentVariation);
                chosenRootMoves = new ArrayList<>(rootBestMoves);
                logger.atDebug().log("taking the new best variation of {}", bestVariation);
            } else {
                logger.atDebug().log("Timed out");
            }

            // info depth 10 seldepth 14 multipv 1 score cp 27 nodes 144979 nps 2163865 hashfull 54 tbhits 0 time 67 pv e2e4 d7d5 e4d5 g8f6 g1f3 d8d5 b1c3 d5e6 d1e2
            xml.atDebug().log("<search-summary>info depth {} score {} nodes {} nps {} hashfull {} time {} pv {}</search-summary>",
                depth,
                score,
                getNodesVisited(),
                getNodesVisited() * 1000L / (TimeUnit.NANOSECONDS.toMillis(timer.incrementTimeUsed()) + 1),
                tt.getHashfull(),
                TimeUnit.NANOSECONDS.toMillis(timer.incrementTimeUsed()),
                currentVariation.stream().map(Move::toLongSan).collect(Collectors.joining(" "))
            );
            xml.atDebug().log("</iteration>");

            uci_logger.atInfo().log("info depth {} score {} nodes {} nps {} hashfull {} time {} pv {}",
                depth,
                score,
                getNodesVisited(),
                getNodesVisited() * 1000L / (TimeUnit.NANOSECONDS.toMillis(timer.incrementTimeUsed()) + 1),
                tt.getHashfull(),
                TimeUnit.NANOSECONDS.toMillis(timer.incrementTimeUsed()),
                currentVariation.stream().map(Move::toLongSan).collect(Collectors.joining(" "))
            );
        }
        xml.atDebug().log("</chess>");

        if(xml.isDebugEnabled())
            MDC.remove("ply");

        logger.atDebug().log("best variation: {}", bestVariation);
        principalVariation = bestVariation;

        // Play a random move among the equal-scoring root moves for variety. This does not touch the
        // search, the PV, or the TT, so node counts stay reproducible.
        if (!chosenRootMoves.isEmpty())
            return chosenRootMoves.get(ThreadLocalRandom.current().nextInt(chosenRootMoves.size()));

        return bestVariation.get(0);
    }

    /** The principal variation found by the most recent search. */
    public List<Move> getPrincipalVariation() {
        return principalVariation;
    }

    /** Enable or disable hash-move ordering (on by default). Used to measure its effect A/B. */
    public void setHashMoveOrdering(boolean enabled) {
        this.hashMoveOrdering = enabled;
    }

    public boolean isHashMoveOrdering() {
        return hashMoveOrdering;
    }

    /*
     * The pseudocode that adds transposition table functions to negamax with alpha/beta pruning is given as follows
     *   -> https://en.wikipedia.org/wiki/Negamax
     *
     * function negamax(node, depth, α, β, color) is
     *     alphaOrig := α
     *
     *     (* Transposition Table Lookup; node is the lookup key for ttEntry *)
     *     ttEntry := transpositionTableLookup(node)
     *     if ttEntry is valid and ttEntry.depth ≥ depth then
     *         if ttEntry.flag = EXACT then
     *             return ttEntry.value
     *         else if ttEntry.flag = LOWERBOUND then
     *             α := max(α, ttEntry.value)
     *         else if ttEntry.flag = UPPERBOUND then
     *             β := min(β, ttEntry.value)
     *
     *         if α ≥ β then
     *             return ttEntry.value
     *
     *     if depth = 0 or node is a terminal node then
     *         return color × the heuristic value of node
     *
     *     childNodes := generateMoves(node)
     *     childNodes := orderMoves(childNodes)
     *     value := −∞
     *     for each child in childNodes do
     *         value := max(value, −negamax(child, depth − 1, −β, −α, −color))
     *         α := max(α, value)
     *         if α ≥ β then
     *             break
     *
     *     (* Transposition Table Store; node is the lookup key for ttEntry *)
     *     ttEntry.value := value
     *     if value ≤ alphaOrig then
     *         ttEntry.flag := UPPERBOUND
     *     else if value ≥ β then
     *         ttEntry.flag := LOWERBOUND
     *     else
     *         ttEntry.flag := EXACT
     *     ttEntry.depth := depth
     *     ttEntry.is_valid := true
     *     transpositionTableStore(node, ttEntry)
     *
     *     return value
     *
     * (* Initial call for Player A's root node *)
     *    negamax(rootNode, depth, −∞, +∞, 1)
     */
    public int alphaBeta(Game game, int depth, int alpha, int beta, int ply, List<Move> principalVariation) {
        int alphaOrig = alpha;

        // ply is the distance from the root of this search. It is used for mate-distance bookkeeping
        // in the transposition table and for terminal mate scoring; using the absolute game clock
        // here would bake the game's move number into stored mate scores and corrupt them.
        TranspositionTable.Entry existingEntry = tt.get(game.getZobristKey(), ply);
        if (existingEntry != null && existingEntry.depth() >= depth) {
            tableHits++;

            if (existingEntry.nt() == TranspositionTable.NodeType.EXACT) {
                return existingEntry.score();
            } else if (existingEntry.nt() == TranspositionTable.NodeType.LOWER_BOUND) {
                alpha = Math.max(alpha, existingEntry.score());
            } else if (existingEntry.nt() == TranspositionTable.NodeType.UPPER_BOUND)
                beta = Math.min(beta, existingEntry.score());

            if (alpha >= beta) {
                return existingEntry.score();
            }
        }

        /*
         * The player state will always be the next players turn.  This is because the previous call from alphabeta completed
         * a move(), which updates the board AND changes the current player.
         *
         * e.g. if white just moved, then the board knows it is black's turn.
         *
         * So when we call the evaluation function and white has just moved, it will give us a value for black's view
         * of the board.
         *
         * The resulting call to alphabeta flips the sign of the result, thus changing the evaluation results from
         * black's view back to white's view.
         *
         * So, if white just had its turn, and it is in a dominant position we want to return a negative number as it
         * will be flipped once the recursion unwinds.
         */
        if (depth == 0) {
            principalVariation.clear();
            int evaluatedScore = evaluate(game, ply);

            xml.atDebug().log("<evaluate player=\"{}\" depth-remaining=\"{}\" alpha=\"{}\" beta=\"{}\" move=\"{}\" score=\"{}\"/>",
                game.getActivePlayerColor(),
                depth,
                alpha,
                beta,
                lastMove.toLongSan(),
                evaluatedScore
            );

            return evaluatedScore;
        }

        MoveList<Move> moves = game.generateMoves();

        // node is terminal as there are no more moves: checkmate (side to move is in check) or
        // stalemate (a draw). Score it here using the distance from the root so that shorter
        // mates are preferred, rather than handing it to the material evaluator.
        if (moves.isEmpty()) {
            principalVariation.clear();
            int terminalScore = game.isChecked() ? -(Evaluator.MATE_VALUE - ply) : 0;

            xml.atDebug().log("<evaluate player=\"{}\" depth-remaining=\"{}\" alpha=\"{}\" beta=\"{}\" move=\"{}\" score=\"{}\"/>",
                game.getActivePlayerColor(),
                depth,
                alpha,
                beta,
                lastMove.toLongSan(),
                terminalScore
            );

            return terminalScore;
        }

        moves.sort(getComparator());

        // Hash-move ordering: search the transposition table's stored best move first. This is the
        // main payoff of the TT for move ordering. Matching against the generated move list also
        // validates the move, so a garbage move from a key collision is simply ignored. The toggle
        // exists so the gain can be measured A/B in a single process.
        if (hashMoveOrdering && existingEntry != null)
            orderHashMoveFirst(moves, existingEntry.getBestMove());

        int value = Evaluator.MIN_VALUE;
        List<List<Move>> bestVariations = new ArrayList<>();
        int evaluatedCount = 0;

        xml.atDebug().log("<node depth=\"{}\" move=\"{}\">", depth, lastMove == null ? "no-move-yet" : lastMove.toLongSan());

        for (Move move : moves) {
            game.move(move);
            lastMove = move;
            nodesVisited++;

            // are we out of time?  Every TIME_CHECK_INTERVAL nodes, read the clock.  A dedicated counter
            // (not nodesVisited) so the check cannot be skipped.
            if ((++timeCheckCounter & (TIME_CHECK_INTERVAL - 1)) == 0 && !timedOut && timer.incrementIsUsed()) {
                logger.atDebug().log("timing out after {}ms (allocation of {}ms)",
                    TimeUnit.NANOSECONDS.toMillis(timer.incrementTimeUsed()),
                    TimeUnit.NANOSECONDS.toMillis(timer.getIncrementAllocation()));
                timedOut = true;
            }

            // even if we've timed out, keep going one more time to ensure we have a best move as the cost
            // of an extra iteration should be cheap
            if (timedOut && !bestVariations.isEmpty()) {
                game.undo();
                break;
            }

            List<Move> childVariation = new ArrayList<>();

            int score = -alphaBeta(game, depth - 1, -beta, -alpha, ply + 1, childVariation);
            evaluatedCount++;
            game.undo();

            if (score == value) {
                childVariation.add(0, move);
                bestVariations.add(new ArrayList<>(childVariation));
            } else if (score > value) {
                value = score;

                bestVariations.clear();
                childVariation.add(0, move);
                bestVariations.add(new ArrayList<>(childVariation));
            }

            alpha = Math.max(alpha, value);

            if (alpha >= beta)
                break;  // Alpha-beta cutoff
        }

        // The PV and the stored TT move are always the first best variation, so the search is fully
        // deterministic (reproducible PV, TT, and node counts). Tie-break variety for the move
        // actually played is applied later, in getNextMove, without affecting the search.
        principalVariation.clear();
        principalVariation.addAll(bestVariations.get(0));
        Move bestMove = bestVariations.get(0).get(0);

        if (ply == 0) {
            rootBestMoves.clear();
            for (List<Move> variation : bestVariations)
                rootBestMoves.add(variation.get(0));
        }

        updateTranspositionTable(game, value, bestMove, alphaOrig, beta, depth, ply);

        xml.atDebug().log("<summary alpha=\"{}\" beta=\"{}\" score= \"{}\" total=\"{}\" pruned=\"{}\" best-move=\"{}\" history=\"{}\"/>", alpha, beta, value, moves.size(), moves.size() - evaluatedCount, bestMove.toLongSan(), principalVariation.stream().map(Move::toLongSan).collect(Collectors.joining(" ")));
        xml.atDebug().log("</node>");

        return value;
    }

    /**
     * Moves the transposition table's stored best move to the front of {@code moves} so it is
     * searched first. The move is identified by its from/to/promotion; if no legal move matches
     * (e.g. the entry came from a colliding position) the list is left unchanged.
     */
    void orderHashMoveFirst(MoveList<Move> moves, Move hashMove) {
        for (int i = 1; i < moves.size(); i++) {
            Move m = moves.get(i);
            if (m.getFrom() == hashMove.getFrom()
                && m.getTo() == hashMove.getTo()
                && m.getPromotionPiece() == hashMove.getPromotionPiece()) {
                moves.remove(i);
                moves.add(0, m);
                return;
            }
        }
    }

    private void updateTranspositionTable(Game game, int value, Move best, int alphaOrig, int beta, int depth, int ply) {
        TranspositionTable.NodeType nt;
        if (value <= alphaOrig)
            nt = TranspositionTable.NodeType.UPPER_BOUND;
        else if (value >= beta)
            nt = TranspositionTable.NodeType.LOWER_BOUND;
        else
            nt = TranspositionTable.NodeType.EXACT;

        // ply (distance from the search root), not the absolute game clock, so stored mate scores
        // are node-relative and reusable across searches.
        tt.put(game.getZobristKey(), value, best, nt, depth, ply);
    }

    public int getTableHits() {
        return tableHits;
    }

    /** The live transposition table; exposed so tests can check it is not reallocated. */
    public TranspositionTable getTranspositionTable() {
        return tt;
    }

    public int getTtEntries() {
        return tt.getActiveEntries();
    }

    public int getTtHashSize() {
        return tt.getMaxEntries();
    }

    @Override
    public void setHashInMb(int hashSize) {
        if (hashSize == hashSizeInMb)
            return;   // same size: keep the existing table (reset() clears it)
        logger.atDebug().log("resizing hash to {} mb", hashSize);
        tt = new TranspositionTable(hashSize);
        hashSizeInMb = hashSize;
    }
}

