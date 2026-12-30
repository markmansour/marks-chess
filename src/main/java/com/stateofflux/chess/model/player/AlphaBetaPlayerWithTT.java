package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.lang.invoke.MethodHandles;
import com.stateofflux.chess.model.pieces.Piece;
import java.util.ArrayList;
import java.util.List;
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
    private AlphaBetaPlayerWithTT tablePartner;   // shares tt; see shareTableWith
    private int tableHits;
    private final Timer timer;
    private long increment;
    private boolean timedOut;
    private Move lastMove;
    private List<Move> principalVariation = new ArrayList<>();
    private boolean hashMoveOrdering = true;
    private boolean noDeadline;
    private int hashSizeInMb = TranspositionTable.DEFAULT_HASH_SIZE_IN_MB;
    private int timeCheckCounter;

    private static final String MDC_PLY_KEY = "ply";

    /** Nodes between clock reads. Must be a power of two. */
    static final int TIME_CHECK_INTERVAL = 256;

    /** Quiescence stops extending past this distance from the root and evaluates statically. */
    static final int MAX_PLY = 128;

    /** Late-move reductions apply from this remaining depth, and from this many moves searched. */
    static final int LMR_MIN_DEPTH = 3;
    static final int LMR_MIN_MOVES = 3;
    /** Reduce by LMR_REDUCTION plies, or LMR_DEEP_REDUCTION from LMR_DEEP_MOVES moves and LMR_DEEP_DEPTH depth. */
    static final int LMR_REDUCTION = 1;
    static final int LMR_DEEP_REDUCTION = 2;
    static final int LMR_DEEP_MOVES = 6;
    static final int LMR_DEEP_DEPTH = 6;
    /** Null-move pruning applies from this remaining depth up. */
    static final int NULL_MOVE_MIN_DEPTH = 3;
    /** The null-move search is NULL_MOVE_REDUCTION plies shallower, or NULL_MOVE_DEEP_REDUCTION above NULL_MOVE_DEEP_DEPTH. */
    static final int NULL_MOVE_REDUCTION = 2;
    static final int NULL_MOVE_DEEP_REDUCTION = 3;
    static final int NULL_MOVE_DEEP_DEPTH = 6;
    /** Score of a drawn position: repetition, the 50-move rule, or stalemate. */
    static final int DRAW_SCORE = 0;
    /** Scores at or beyond this are mate scores (mate within MAX_PLY plies). */
    static final int MATE_THRESHOLD = Evaluator.MATE_VALUE - MAX_PLY;

    private boolean useTranspositionTable = true;

    // Quiet-move ordering. Killers: per ply, the last two quiet moves that caused a beta cutoff there.
    // History: per side and from/to square, how often (weighted by depth squared) a quiet move cut off.
    static final int WHITE_SIDE = 0;
    static final int BLACK_SIDE = 1;
    private static final int SIDES = 2;
    private static final int SQUARES = 64;
    private static final int KILLERS_PER_PLY = 2;
    private final Move[][] killers = new Move[MAX_PLY + 1][KILLERS_PER_PLY];
    private final int[][][] history = new int[SIDES][SQUARES][SQUARES];
    // Per-ply scratch for sorting moves by score, so ordering allocates nothing at a node.
    private final Move[][] sortMoves = new Move[MAX_PLY + 1][Game.MOVE_LIST_CAPACITY];
    private final int[][] sortScores = new int[MAX_PLY + 1][Game.MOVE_LIST_CAPACITY];

    // One reusable move list per ply, shared by alphaBeta and quiesce. A node's list stays live while
    // its children run, but children only use deeper plies, and quiesce at a node's own ply runs
    // before that node generates moves. Lists hold the Move objects only until the ply is reused;
    // killers, the PV and the TT keep their own references.
    private final List<MoveList<Move>> plyMoveLists = new ArrayList<>(MAX_PLY + 1);

    // Ordering bands: hash move, then captures and promotions, then killers, then quiet moves by history.
    private static final int HASH_MOVE_SCORE = 1 << 30;
    private static final int TACTICAL_SCORE = 1 << 28;
    private static final int KILLER_SCORE = 1 << 27;
    private static final int PRIMARY_KILLER_SCORE = KILLER_SCORE + 1;   // the newer killer first
    private static final int HISTORY_MAX = 1 << 26;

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
        ageQuietMoveOrdering();

        // A single legal move needs no search.
        MoveList<Move> rootMoves = game.generateMoves();
        if (rootMoves.isEmpty()) {
            // Mate or stalemate: no move to play. UCI callers answer "bestmove 0000".
            principalVariation = new ArrayList<>();
            return null;
        }
        if (rootMoves.size() == 1) {
            Move only = rootMoves.get(0);
            principalVariation = new ArrayList<>(List.of(only));
            return only;
        }

        timer.startIncrementCountdown(getIncrement());
        int maxDepth = getSearchDepth();
        List<Move> bestVariation = new ArrayList<>();

        // Set the ply unless the caller has already set the ply string
        if(xml.isDebugEnabled() && MDC.getCopyOfContextMap() != null && !MDC.getCopyOfContextMap().containsKey(MDC_PLY_KEY))
            MDC.put(MDC_PLY_KEY, String.format("%03d", game.getClock()));

        uci_logger.atDebug().log("info string depth set to {}; increment set to {}ms", maxDepth, getIncrement() == Timer.NO_DEADLINE ? -1 : TimeUnit.NANOSECONDS.toMillis(getIncrement()));

        logger.atDebug().log("starting iterative deepening with fen: \"{}\"", game.asFen());

         xml.atDebug().log("<chess player=\"{}\" search-depth=\"{}\" fen-string=\"{}\">", game.getActivePlayerColor(), maxDepth, game.asFen());

        // Iterative Deepening loop
        for (int depth = 1; depth <= maxDepth && !timedOut; depth++) {
            // The node counter checks the clock only every TIME_CHECK_INTERVAL nodes, so the deadline can pass
            // between iterations unnoticed; a new iteration would then run until its first check.
            if (depth > 1 && timer.incrementIsUsed())
                break;
            xml.atDebug().log("<iteration depth=\"{}\">", depth);

            List<Move> currentVariation = new ArrayList<>();
            int score = alphaBeta(game, depth, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 0, currentVariation);

            // throw away timed out values.  Is there a way to use them?
            if (!currentVariation.isEmpty() && !timedOut) {
                bestVariation = new ArrayList<>(currentVariation);
                logger.atDebug().log("taking the new best variation of {}", bestVariation);
            } else {
                logger.atDebug().log("Timed out");
            }

            // info depth 10 seldepth 14 multipv 1 score cp 27 nodes 144979 nps 2163865 hashfull 54 tbhits 0 time 67 pv e2e4 d7d5 e4d5 g8f6 g1f3 d8d5 b1c3 d5e6 d1e2
            xml.atDebug().log("<search-summary>info depth {} score {} nodes {} nps {} hashfull {} time {} pv {}</search-summary>",
                depth,
                score,
                getNodesVisited(),
                nodesPerSecond(),
                tt.getHashfull(),
                TimeUnit.NANOSECONDS.toMillis(timer.incrementTimeUsed()),
                currentVariation.stream().map(Move::toLongSan).collect(Collectors.joining(" "))
            );
            xml.atDebug().log("</iteration>");

            // An interrupted iteration's score is only a search-window bound and its variation is partial.
            if (!timedOut)
                uci_logger.atInfo().log("info depth {} score {} nodes {} nps {} hashfull {} time {} pv {}",
                    depth,
                    score,
                    getNodesVisited(),
                    nodesPerSecond(),
                    tt.getHashfull(),
                    TimeUnit.NANOSECONDS.toMillis(timer.incrementTimeUsed()),
                    currentVariation.stream().map(Move::toLongSan).collect(Collectors.joining(" "))
                );
        }
        xml.atDebug().log("</chess>");

        if(xml.isDebugEnabled())
            MDC.remove(MDC_PLY_KEY);

        // The deadline passed before depth 1 completed, so no variation survived. Any legal move beats
        // forfeiting; the root moves are already generated.
        if (bestVariation.isEmpty())
            bestVariation = new ArrayList<>(List.of(rootMoves.get(0)));

        logger.atDebug().log("best variation: {}", bestVariation);
        principalVariation = bestVariation;

        // Play the PV move. Root moves that score "equal" to it were searched with a narrower window,
        // so their scores are upper bounds; picking among them at random played worse moves, more
        // often the deeper the search. Openings books supply variety in testing.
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
        return alphaBeta(game, depth, alpha, beta, ply, principalVariation, true);
    }

    /** @param nullMoveAllowed false directly after a null move, so two passes never follow each other. */
    private int alphaBeta(Game game, int depth, int alpha, int beta, int ply, List<Move> principalVariation,
                          boolean nullMoveAllowed) {
        // Past the deadline the iteration will be discarded, so search nothing more. Without this a node
        // still searched its first move and its null move in full, a recursion that grows exponentially with
        // the remaining depth: in deep endgame iterations it ran hundreds of milliseconds past the deadline.
        if (timedOut)
            return alpha;

        int alphaOrig = alpha;

        // Repetition or the 50-move rule: a draw. Not at the root, which must return a move. Checked
        // before the TT, whose entries don't know the path that reached this position.
        if (ply > 0 && game.isDrawForSearch()) {
            principalVariation.clear();
            // Checkmate on the 100th halfmove beats the 50-move rule. (A repeated position can't be mate.)
            if (game.isChecked() && game.getHalfMoveClock() >= Game.FIFTY_MOVE_RULE_HALFMOVES && game.generateMoves().isEmpty())
                return -(Evaluator.MATE_VALUE - ply);
            return DRAW_SCORE;
        }

        // ply is the distance from the root of this search. It is used for mate-distance bookkeeping
        // in the transposition table and for terminal mate scoring; using the absolute game clock
        // here would bake the game's move number into stored mate scores and corrupt them.
        TranspositionTable.Entry existingEntry = useTranspositionTable ? tt.get(game.getZobristKey(), ply) : null;
        // Use a stored bound only when it settles this node outright. Narrowing alpha or beta here
        // instead would make updateTranspositionTable misclassify a fail-low as EXACT (it compares
        // against the original alpha), storing an upper bound as an exact score.
        if (existingEntry != null && existingEntry.depth() >= depth) {
            int s = existingEntry.score();
            TranspositionTable.NodeType nt = existingEntry.nt();
            if (nt == TranspositionTable.NodeType.EXACT
                || (nt == TranspositionTable.NodeType.LOWER_BOUND && s >= beta)
                || (nt == TranspositionTable.NodeType.UPPER_BOUND && s <= alpha)) {
                tableHits++;
                return s;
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
            principalVariation.clear();   // quiescence moves are not part of the PV
            return quiesce(game, alpha, beta, ply);
        }

        // Null-move pruning: if passing (letting the opponent move twice) still leaves us at or above
        // beta after a reduced search, a real move almost certainly would too, so cut off. Not in
        // check (passing would be illegal), not at the root, not twice in a row, not near mate
        // scores, and not without pieces (in pawn endings zugzwang makes passing look too good).
        if (nullMoveAllowed && ply > 0 && depth >= NULL_MOVE_MIN_DEPTH && !game.isChecked()
            && beta < MATE_THRESHOLD && game.hasNonPawnMaterial() && evaluate(game, ply) >= beta) {
            int reduction = depth > NULL_MOVE_DEEP_DEPTH ? NULL_MOVE_DEEP_REDUCTION : NULL_MOVE_REDUCTION;
            game.makeNullMove();
            countNode();
            int score = -alphaBeta(game, depth - 1 - reduction, -beta, -beta + 1, ply + 1, new ArrayList<>(), false);
            game.undoNullMove();
            if (score >= beta && !timedOut) {
                principalVariation.clear();
                // A mate found after a pass is not a proven mate; return a plain cutoff. Not stored in
                // the transposition table.
                return score >= MATE_THRESHOLD ? beta : score;
            }
        }

        MoveList<Move> moves = game.generateMovesInto(movesForPly(ply));

        // node is terminal as there are no more moves: checkmate (side to move is in check) or
        // stalemate (a draw). Score it here using the distance from the root so that shorter
        // mates are preferred, rather than handing it to the material evaluator.
        if (moves.isEmpty()) {
            principalVariation.clear();
            int terminalScore = game.isChecked() ? -(Evaluator.MATE_VALUE - ply) : DRAW_SCORE;

            if (xml.isDebugEnabled())   // guard: the arguments (toLongSan) cost time at every node even when debug is off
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

        // Hash-move ordering: search the transposition table's stored best move first. This is the
        // main payoff of the TT for move ordering. Matching against the generated move list also
        // validates the move, so a garbage move from a key collision is simply ignored. The toggle
        // exists so the gain can be measured A/B in a single process.
        Move hashMove = hashMoveOrdering && existingEntry != null ? existingEntry.getBestMove() : null;
        int side = game.getActivePlayerColor().isWhite() ? WHITE_SIDE : BLACK_SIDE;
        orderMoves(moves, hashMove, ply, side);

        int value = Evaluator.MIN_VALUE;
        List<Move> bestVariation = null;
        int evaluatedCount = 0;
        boolean nodeInCheck = game.isChecked();
        Move[] plyKillers = killers[Math.min(ply, MAX_PLY)];

        if (xml.isDebugEnabled())   // guard: toLongSan costs time at every node even when debug is off
            xml.atDebug().log("<node depth=\"{}\" move=\"{}\">", depth, lastMove == null ? "no-move-yet" : lastMove.toLongSan());

        for (Move move : moves) {
            game.move(move);
            lastMove = move;
            countNode();

            // even if we've timed out, keep going one more time to ensure we have a best move as the cost
            // of an extra iteration should be cheap
            // (After a timeout that child returns at once: see the check at the top of alphaBeta.)
            if (timedOut && bestVariation != null) {
                game.undo();
                break;
            }

            List<Move> childVariation = new ArrayList<>();

            // Principal variation search: the first move (best by ordering) gets the full window; the
            // rest only need to prove they are no better than alpha, which a null window does cheaply.
            // One that beats alpha, but not beta, is searched again with the full window for its score.
            int score;
            if (evaluatedCount == 0) {
                score = -alphaBeta(game, depth - 1, -beta, -alpha, ply + 1, childVariation, true);
            } else {
                // Late-move reductions: quiet moves late in the ordering rarely matter, so search them
                // shallower first and at full depth only if they beat alpha. Never the hash move,
                // captures, promotions, killers, checks, or moves out of check.
                int reduction = 0;
                if (depth >= LMR_MIN_DEPTH && evaluatedCount >= LMR_MIN_MOVES && !nodeInCheck && !game.isChecked()
                    && !move.isCapture() && !move.isPromoting() && !sameMove(move, hashMove)
                    && !sameMove(move, plyKillers[0]) && !sameMove(move, plyKillers[1]))
                    reduction = evaluatedCount >= LMR_DEEP_MOVES && depth >= LMR_DEEP_DEPTH ? LMR_DEEP_REDUCTION : LMR_REDUCTION;

                score = -alphaBeta(game, depth - 1 - reduction, -alpha - 1, -alpha, ply + 1, childVariation, true);
                if (reduction > 0 && score > alpha && !timedOut) {
                    childVariation.clear();
                    score = -alphaBeta(game, depth - 1, -alpha - 1, -alpha, ply + 1, childVariation, true);
                }
                if (score > alpha && score < beta && !timedOut) {
                    childVariation.clear();
                    score = -alphaBeta(game, depth - 1, -beta, -alpha, ply + 1, childVariation, true);
                }
            }
            evaluatedCount++;
            game.undo();

            // Strictly greater: the first of equal scores wins. Later moves are searched with a
            // narrower window, so an equal score from them is usually an upper bound, not a tie.
            if (bestVariation == null || score > value) {
                value = score;
                childVariation.add(0, move);
                bestVariation = childVariation;
            }

            alpha = Math.max(alpha, value);

            if (alpha >= beta) {
                // Not after a timeout: the child's score is then a placeholder, and history outlives the search.
                if (!move.isCapture() && !move.isPromoting() && !timedOut)
                    recordQuietCutoff(move, ply, side, depth);
                break;  // Alpha-beta cutoff
            }
        }

        principalVariation.clear();
        principalVariation.addAll(bestVariation);
        Move bestMove = bestVariation.get(0);

        // After a timeout the scores below this node are partial; don't let them outlive the iteration.
        if (useTranspositionTable && !timedOut)
            updateTranspositionTable(game, value, bestMove, alphaOrig, beta, depth, ply);

        if (xml.isDebugEnabled())   // guard: formatting the variation costs time at every node even when debug is off
            xml.atDebug().log("<summary alpha=\"{}\" beta=\"{}\" score= \"{}\" total=\"{}\" pruned=\"{}\" best-move=\"{}\" history=\"{}\"/>", alpha, beta, value, moves.size(), moves.size() - evaluatedCount, bestMove.toLongSan(), principalVariation.stream().map(Move::toLongSan).collect(Collectors.joining(" ")));
        xml.atDebug().log("</node>");

        return value;
    }

    /**
     * Quiescence search: at the horizon, keep searching captures and promotions until the position is
     * quiet, so the evaluation is not taken in the middle of an exchange. The side to move may "stand
     * pat" on the static evaluation instead of capturing. In check there is no standing pat: every
     * legal evasion is searched, and no evasions means mate. Fail-soft; no TT use; PV-neutral.
     */
    int quiesce(Game game, int alpha, int beta, int ply) {
        if (timedOut)
            return alpha;   // the iteration will be discarded; see alphaBeta

        boolean inCheck = game.isChecked();
        int best;

        if (!inCheck) {
            // Stalemate first: the stand-pat score below would otherwise hide it. Usually settled by one
            // safe king step.
            if (!game.hasLegalMove())
                return DRAW_SCORE;
            // Stand pat before generating moves: most leaves cut off here.
            best = evaluate(game, ply);
            if (best >= beta || ply >= MAX_PLY || timedOut)
                return best;
            alpha = Math.max(alpha, best);
        } else {
            best = Evaluator.MIN_VALUE;
        }

        // In check: every legal evasion, and none is mate. Otherwise only captures, en passant and
        // promotions; none means a quiet position (stalemate was ruled out above).
        MoveList<Move> buffer = movesForPly(ply);
        MoveList<Move> moves = inCheck ? game.generateMovesInto(buffer) : game.generateTacticalMovesInto(buffer);
        if (moves.isEmpty())
            return inCheck ? -(Evaluator.MATE_VALUE - ply) : best;
        if (inCheck && (ply >= MAX_PLY || timedOut))
            return evaluate(game, ply);

        int epTarget = game.getBoard().getEnPassantTarget();
        int n = moves.size();
        Move[] ms = sortMovesFor(ply, n);
        int[] scores = sortScoresFor(ply, n);
        for (int i = 0; i < n; i++) {
            Move m = moves.get(i);
            ms[i] = m;
            scores[i] = quiescenceOrder(m, epTarget);
        }
        sortByScore(moves, ms, scores, n);

        for (Move move : moves) {
            game.move(move);
            lastMove = move;
            countNode();
            int score = -quiesce(game, -beta, -alpha, ply + 1);
            game.undo();

            if (score > best) {
                best = score;
                if (best > alpha)
                    alpha = best;
                if (alpha >= beta)
                    break;
            }
            if (timedOut)
                break;   // the iteration will be discarded
        }
        return best;
    }

    /** The reusable move list for a ply; beyond MAX_PLY (not reached in practice) a fresh one. */
    private MoveList<Move> movesForPly(int ply) {
        if (ply > MAX_PLY)
            return new MoveList<>(new ArrayList<>(Game.MOVE_LIST_CAPACITY));
        while (plyMoveLists.size() <= ply)
            plyMoveLists.add(new MoveList<>(new ArrayList<>(Game.MOVE_LIST_CAPACITY)));
        return plyMoveLists.get(ply);
    }

    // Quiescence ordering: material gained dominates; the attacker's value breaks ties.
    private static final int QUIESCENCE_GAIN_WEIGHT = 10;
    private static final int QUIESCENCE_ATTACKER_DIVISOR = 10;

    /** MVV-LVA with en passant (victim: a pawn) and promotions ranked by the promoted piece. */
    static int quiescenceOrder(Move m, int epTarget) {
        int victim = m.isCapture() ? MvvLvaMoveComparator.pieceToValue(m.getCapturePiece())
            : m.isEnPassantCapture(epTarget) ? MvvLvaMoveComparator.PAWN_VALUE : 0;
        int promotion = m.isPromoting() ? MvvLvaMoveComparator.pieceToValue(m.getPromotionPiece()) : 0;
        return (victim + promotion) * QUIESCENCE_GAIN_WEIGHT
            - MvvLvaMoveComparator.pieceToValue(m.getPiece()) / QUIESCENCE_ATTACKER_DIVISOR;
    }

    /**
     * Orders moves for the main search: the hash move, then captures and promotions (most valuable
     * victim, then least valuable attacker), then the two killers for this ply, then quiet moves by
     * history score. Stable, so equal scores keep generation order.
     */
    void orderMoves(MoveList<Move> moves, Move hashMove, int ply, int side) {
        int n = moves.size();
        Move[] ms = sortMovesFor(ply, n);
        int[] scores = sortScoresFor(ply, n);
        Move[] plyKillers = killers[Math.min(ply, MAX_PLY)];
        for (int i = 0; i < n; i++) {
            Move m = moves.get(i);
            ms[i] = m;
            if (hashMove != null && sameMove(m, hashMove)) scores[i] = HASH_MOVE_SCORE;
            else if (m.isCapture() || m.isPromoting()) scores[i] = TACTICAL_SCORE + tacticalOrder(m);
            else if (sameMove(m, plyKillers[0])) scores[i] = PRIMARY_KILLER_SCORE;
            else if (sameMove(m, plyKillers[1])) scores[i] = KILLER_SCORE;
            else scores[i] = history[side][m.getFrom()][m.getTo()];
        }
        sortByScore(moves, ms, scores, n);
    }

    /** Sorts the first n moves by score, writing them back to the list. Stable: equal scores keep generation order. */
    private static void sortByScore(MoveList<Move> moves, Move[] ms, int[] scores, int n) {
        // Insertion sort, descending and stable: lists are short.
        for (int i = 1; i < n; i++) {
            Move m = ms[i];
            int sc = scores[i];
            int j = i - 1;
            while (j >= 0 && scores[j] < sc) {
                ms[j + 1] = ms[j];
                scores[j + 1] = scores[j];
                j--;
            }
            ms[j + 1] = m;
            scores[j + 1] = sc;
        }
        for (int i = 0; i < n; i++)
            moves.set(i, ms[i]);
    }

    /** This ply's scratch moves; a fresh array beyond MAX_PLY or for a list longer than the scratch (neither happens in practice). */
    private Move[] sortMovesFor(int ply, int n) {
        return ply <= MAX_PLY && n <= Game.MOVE_LIST_CAPACITY ? sortMoves[ply] : new Move[n];
    }

    private int[] sortScoresFor(int ply, int n) {
        return ply <= MAX_PLY && n <= Game.MOVE_LIST_CAPACITY ? sortScores[ply] : new int[n];
    }

    /**
     * MVV-LVA for captures, plus the promoted piece's value on the same victim scale. An en passant
     * capture's victim isn't recorded until the move is made; it is always a pawn.
     */
    static int tacticalOrder(Move m) {
        int score = 0;
        if (m.isCapture()) {
            Piece captured = m.getCapturePiece();
            int victim = captured == null || captured.isEmpty()
                ? MvvLvaMoveComparator.PAWN_VALUE : MvvLvaMoveComparator.pieceToValue(captured);
            score += MvvLvaMoveComparator.mvvLva(victim, m.getPiece());
        }
        if (m.isPromoting())
            score += MvvLvaMoveComparator.pieceToValue(m.getPromotionPiece()) * MvvLvaMoveComparator.VICTIM_WEIGHT;
        return score;
    }

    private long nodesPerSecond() {
        long millis = TimeUnit.NANOSECONDS.toMillis(timer.incrementTimeUsed());
        return getNodesVisited() * TimeUnit.SECONDS.toMillis(1) / (millis + 1);   // +1: no divide by zero
    }

    private static boolean sameMove(Move m, Move other) {
        return other != null && m.getFrom() == other.getFrom() && m.getTo() == other.getTo()
            && m.getPromotionPiece() == other.getPromotionPiece();
    }

    private void recordQuietCutoff(Move move, int ply, int side, int depth) {
        Move[] plyKillers = killers[Math.min(ply, MAX_PLY)];
        if (!sameMove(move, plyKillers[0])) {
            plyKillers[1] = plyKillers[0];
            plyKillers[0] = move;
        }
        int[] row = history[side][move.getFrom()];
        row[move.getTo()] += depth * depth;
        if (row[move.getTo()] >= HISTORY_MAX)
            ageHistory();
    }

    /** Called at the start of each search: killers are position-specific; history is halved. */
    private void ageQuietMoveOrdering() {
        for (Move[] k : killers) { k[0] = null; k[1] = null; }
        ageHistory();
    }

    private void ageHistory() {
        for (int[][] bySide : history)
            for (int[] row : bySide)
                for (int to = 0; to < SQUARES; to++)
                    row[to] >>= 1;
    }

    /** Counts a node and, every TIME_CHECK_INTERVAL nodes, reads the clock. */
    private void countNode() {
        nodesVisited++;
        // A dedicated counter (not nodesVisited) so the check cannot be skipped.
        if ((++timeCheckCounter & (TIME_CHECK_INTERVAL - 1)) == 0 && !timedOut && timer.incrementIsUsed()) {
            logger.atDebug().log("timing out after {}ms (allocation of {}ms)",
                TimeUnit.NANOSECONDS.toMillis(timer.incrementTimeUsed()),
                TimeUnit.NANOSECONDS.toMillis(timer.getIncrementAllocation()));
            timedOut = true;
        }
    }

    /** Test hook: disable every transposition-table probe and store (and so hash-move ordering). */
    void setUseTranspositionTable(boolean enabled) {
        this.useTranspositionTable = enabled;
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
        if (tablePartner != null) {
            tablePartner.tt = tt;
            tablePartner.hashSizeInMb = hashSize;
        }
    }

    /**
     * Use one transposition table for both players, so the UCI Hash option bounds the engine's total table memory.
     * Safe because only one player searches at a time and each search clears the table first. Resizing either player
     * resizes the shared table.
     */
    public void shareTableWith(AlphaBetaPlayerWithTT other) {
        tt = other.tt;
        hashSizeInMb = other.hashSizeInMb;
        tablePartner = other;
        other.tablePartner = this;
    }
}

