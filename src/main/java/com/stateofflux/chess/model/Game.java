package com.stateofflux.chess.model;

import java.lang.invoke.MethodHandles;
import java.util.*;
import java.util.function.Predicate;

import com.stateofflux.chess.model.pieces.*;
import com.stateofflux.chess.model.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/*
 * Only legal moves can happen through the Game object.  It acts as the
 * validation layer of the Board object.
 */
public class Game {

    private static final int SQUARE_LENGTH = 2;                       // "e4"
    private static final int LONG_NOTATION_NO_PROMOTION_LENGTH = 2 * SQUARE_LENGTH;  // "e2e4"
    private static final int LONG_NOTATION_PROMOTION_LENGTH = LONG_NOTATION_NO_PROMOTION_LENGTH + 1;  // "b7b8Q"
    private static final int SAN_SQUARE_AND_SUFFIX_LENGTH = SQUARE_LENGTH + 1;  // destination plus one check/mate marker
    private static final char FIRST_RANK_CHAR = '1';
    private static final char LAST_RANK_CHAR = '8';
    private static final char FIRST_FILE_CHAR = 'a';
    private static final char LAST_FILE_CHAR = 'h';
    private static final String QUEEN_SIDE_CASTLE_SAN = "O-O-O";
    private static final String KING_SIDE_CASTLE_SAN = "O-O";
    private static final int SPINNING_CLOCK_LIMIT = 4000;
    final static Logger logger = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
    /** Room for any position's moves (the most known is 218), so a list never grows. */
    public static final int MOVE_LIST_CAPACITY = 220;
    /** The 50-move rule, in halfmoves: a draw once this many pass without a capture or pawn move. */
    public static final int FIFTY_MOVE_RULE_HALFMOVES = 100;
    /** A position can recur no sooner than this many plies later (each side moves out and back). */
    private static final int MIN_REPETITION_PLIES = 4;
    /** Positions with the same side to move are this many plies apart. */
    private static final int PLIES_PER_MOVE = 2;
    /** Threefold repetition: the current position plus this many earlier occurrences. */
    private static final int THREEFOLD_EARLIER_OCCURRENCES = 2;
    private static final int INITIAL_HISTORY_CAPACITY = 64;
    private static final int TACTICAL_MOVE_LIST_CAPACITY = 32;
    /** UCI notation for a null move. */
    private static final String UCI_NULL_MOVE = "0000";


    protected final Board board;
    protected PlayerColor activePlayerColor;

    private boolean check = false;
    private boolean limitMovesTo50 = true;
    private final int depth;
    private int clock;
    private boolean outOfTime = false;
    private int movesWithoutCaptureOrPawnMove = 0;   // the FEN halfmove clock (for the 50-move rule)
    private int fullmoveCounter = 1;                  // the FEN fullmove counter

    /*
     * Move history as parallel arrays, one slot per ply, grown on demand. Each slot holds what undo()
     * needs: the board's journal mark (square changes are rolled back from the journal) and the
     * scalar state from before the move.
     */
    private int historySize = 0;
    private Move[] historyMove = new Move[INITIAL_HISTORY_CAPACITY];
    private int[] historyJournalMark = new int[INITIAL_HISTORY_CAPACITY];
    private int[] historyEnPassant = new int[INITIAL_HISTORY_CAPACITY];
    private int[] historyCastling = new int[INITIAL_HISTORY_CAPACITY];
    private int[] historyHalfmove = new int[INITIAL_HISTORY_CAPACITY];
    private int[] historyFullmove = new int[INITIAL_HISTORY_CAPACITY];
    private long[] historyHash = new long[INITIAL_HISTORY_CAPACITY];
    private boolean[] historyCheck = new boolean[INITIAL_HISTORY_CAPACITY];
    private int[] historyRepetitionFloor = new int[INITIAL_HISTORY_CAPACITY];
    // Repetition scans stop at this history index: a null move (a pass) is not a legal move, so
    // positions before it must not count as repeats of positions after it.
    private int repetitionFloor = 0;

    // --------------------------- Constructors ---------------------------

    // game with no players - used for analysis
    public Game() {
        this.depth = 0;
        this.board = new Board();

        setActivePlayerColor(PlayerColor.WHITE);
        setClock(0);
    }

    public Game(String fenString) {
        this(fenString, 0);
    }

    // game that can start midway through - used for analysis
    public Game(String fenString, int depth) {
        FenString fen = new FenString(fenString);
        this.depth = depth;
        this.board = new Board(fen.getPiecePlacement());

        setActivePlayerColor(fen.getActivePlayerColor());
        board.setCastlingRightsFromFen(fen.getCastlingRights());
        board.setEnPassantTargetFromFen(fen.getEnPassantTarget());
        setClock(0);   // ply counter for this session; absolute prior plies are unknown
        movesWithoutCaptureOrPawnMove = fen.getHalfmoveClock();
        fullmoveCounter = fen.getFullmoveCounter();
        setActivePlayerIsInCheck();
    }

    public Game(Pgn pgn) {
        this();

        for(var move : pgn.getMoves()) {
            this.move(move.whiteMove());
            if(! move.blackMove().isBlank())
                this.move(move.blackMove());
        }
    }

    // --------------------------- Static Methods ---------------------------
    static public Game fromSan(String san) {
        Game g = new Game();
        List<PgnMove> pgnMoves = Pgn.fromSan(san);

        for(var pgnMove : pgnMoves) {
            g.move(pgnMove.whiteMove());

            if(! pgnMove.blackMove().isBlank()) {
                g.move(pgnMove.blackMove());
            }

//            g.getBoard().printOccupied();
        }

        return g;
    }

    // --------------------------- Playing ---------------------------
    public void play(Player white, Player black) {
        Player[] players = { white, black };
        int playerIndex = 0;
        Player currentPlayer;

        while(!isOver()) {
            currentPlayer = players[playerIndex % 2];
            Move move = currentPlayer.getNextMove(this);
            move(move);
            playerIndex++;

            logger.atInfo().log("{}/{}({}): move({}) -> {} ({}) - nv: {}",
                currentPlayer.getClass().getSimpleName(),
                currentPlayer.getEvaluator().toString(),
                currentPlayer.getSearchDepth(),
                move,
                asFen(),
                currentPlayer,
                currentPlayer.getNodesVisited());
        }
    }

    // --------------------------- Instance Methods ---------------------------
    public String getPiecePlacement() {
        return this.getBoard().toFen();
    }

    public Board getBoard() {
        return this.board;
    }

    private void removeEnPassantIfAttackingPieceIsPinned(Move move) {
        // if the move doesn't trigger en passant, then exit
        if(move.getEnPassantTarget() == PawnMoves.NO_EN_PASSANT_VALUE)
            return;

        boolean enPassantToTheEast = doesEnPassantPieceExist(move, move.getTo() - 1);
        boolean enPassantToTheWest = doesEnPassantPieceExist(move, move.getTo() + 1);
        boolean eastEnPassantExposesCheck = enPassantToTheEast && doesMoveExposeCheck(move, move.getTo() - 1);
        boolean westEnPassantExposesCheck = enPassantToTheWest && doesMoveExposeCheck(move, move.getTo() + 1);

        if(eastEnPassantExposesCheck && westEnPassantExposesCheck) { // two en passant and they both expose check
            move.clearEnPassant();
            board.clearEnPassantTarget();
        } else if(enPassantToTheEast && !enPassantToTheWest && eastEnPassantExposesCheck) {  // west only en passant
            move.clearEnPassant();
            board.clearEnPassantTarget();
        } else if(!enPassantToTheEast && enPassantToTheWest && westEnPassantExposesCheck) {  // east only en passant
            move.clearEnPassant();
            board.clearEnPassantTarget();
        }
    }

    private boolean doesMoveExposeCheck(Move move, int location) {
        boolean exposesCheck = false;

        Piece enPassantPiece = getBoard().get(location);
        Move enPassantMove = new Move(enPassantPiece, location, move.getEnPassantTarget(), true);

        // Probe the en passant capture and roll it back. The probe is not in the move history, so
        // en passant and the Zobrist key are saved and restored here.
        int mark = board.mark();
        int backupEnPassant = board.getEnPassantTarget();
        long hash = getZobristKey();

        board.update(enPassantMove);
        board.setEnPassantTarget(move.getEnPassantTarget());

        if(isPlayerInCheck(getActivePlayerColor().otherColor())) {
            exposesCheck = true;
        }

        board.rollback(mark);
        board.restoreEnPassantTarget(backupEnPassant);
        board.forceZobristKey(hash);

        return exposesCheck;
    }

    private boolean doesEnPassantPieceExist(Move move, int location) {
        Piece enPassantPiece;

        if (Board.rank(location) == Board.rank(move.getTo())) { // same rank
            enPassantPiece = getBoard().get(location);

            return (enPassantPiece.isPawn() &&
                enPassantPiece.getColor() != move.getPiece().getColor());
        }

        return false;
    }

    // --------------------------- Players ---------------------------

    private void setActivePlayerColor(PlayerColor activePlayerColor) {
        if(this.activePlayerColor != null)
            board.updateZobristKeyFlipPlayer(this.activePlayerColor);  // xor out the old color

        this.activePlayerColor = activePlayerColor;
        board.updateZobristKeyFlipPlayer(this.activePlayerColor); // xor in the new color
    }

    public PlayerColor getActivePlayerColor() {
        return this.activePlayerColor;
    }

    public PlayerColor getWaitingPlayer() {
        return this.activePlayerColor.otherColor();
    }

    private void setActivePlayerIsInCheck() {
        setPlayerIsInCheck(getActivePlayerColor());
    }
    // review the other players moves that could attack the king

    private void setPlayerIsInCheck(PlayerColor playerColor) {
        this.check = isPlayerInCheck(playerColor);
    }

    private boolean isPlayerInCheck(PlayerColor playerColor) {
        int kingLocation = board.getKingLocation(playerColor);
        if(kingLocation == -1) return true;  // this only happens in testing scenarios.
        return board.locationUnderAttack(playerColor.otherColor(), kingLocation);
    }

    private void switchActivePlayer() {
        board.updateZobristKeyFlipPlayer(activePlayerColor);
        this.activePlayerColor = this.getWaitingPlayer();
        board.updateZobristKeyFlipPlayer(activePlayerColor);
    }
    // --------------------------- Moves ---------------------------

    public MoveList<Move> generateMoves() {
        return generateMovesFor(getActivePlayerColor());
    }
    // This method generates moves at a board level (batch) instead of calculating moves a single position at a time.

    /*
     * iterate over all pieces on the board
     * for each piece, generate the moves for that piece
     * store the moves in a list
     * return number of moves
     * 1 ply
     *
     * generateMoves() can be thought of as a method for the client to use.  The client is the thing that understands
     * valid moves.  The server enforces that the move is technically correct (i.e. a pawn can move 2 paces from the
     * start position) but not fancy rules like en passant and castling.  Is this right???
     *
     * This method should not be called as part of the "move" method as it would be too expensive.
     */
    public MoveList<Move> generateMovesFor(PlayerColor playerColor) {
        return generateMovesInto(new MoveList<>(new ArrayList<>(MOVE_LIST_CAPACITY)), playerColor);
    }

    /**
     * Fills {@code out} (cleared first) with the legal moves for the side to move, exactly as
     * {@link #generateMoves()} returns them. Lets the search reuse one list per ply instead of
     * allocating one per node.
     */
    public MoveList<Move> generateMovesInto(MoveList<Move> out) {
        return generateMovesInto(out, getActivePlayerColor());
    }

    private MoveList<Move> generateMovesInto(MoveList<Move> out, PlayerColor playerColor) {
        out.clear();
        pseudoLegalMovesInto(out, playerColor);

        if (depth > 0)
            return out;

        cleanUpMoves(out, playerColor);

        return out;
    }

    /**
     * Legal captures, en passant captures and promotions for the side to move: what quiescence searches
     * when not in check. Equal, element for element, to generateMoves() filtered to those moves.
     */
    public MoveList<Move> generateTacticalMoves() {
        return generateTacticalMovesInto(new MoveList<>(new ArrayList<>(TACTICAL_MOVE_LIST_CAPACITY)));
    }

    /** Fills {@code out} (cleared first) exactly as {@link #generateTacticalMoves()} returns its moves. */
    public MoveList<Move> generateTacticalMovesInto(MoveList<Move> out) {
        PlayerColor us = getActivePlayerColor();
        out.clear();
        board.tacticalMoves(out, us);
        cleanUpMoves(out, us);
        return out;
    }

    /**
     * Whether the side to move has any legal move. Cheap in the common case, checked in this order:
     * a king step to a square that isn't attacked (never a castle or en passant capture), then, when
     * not in check, any move by a piece that isn't pinned (such moves can't expose the king). Falls
     * back to full generation only when neither finds one.
     */
    public boolean hasLegalMove() {
        PlayerColor us = getActivePlayerColor();
        PlayerColor them = us.otherColor();
        long kings = board.getKings(us);
        if (Long.bitCount(kings) != 1)
            return !generateMoves().isEmpty();

        int king = Long.numberOfTrailingZeros(kings);
        long own = us.isWhite() ? board.getWhite() : board.getBlack();
        long occupied = board.getOccupied();
        long targets = KingMoves.KING_MOVES[king] & ~own;
        while (targets != 0) {
            if (board.attackersTo(Long.numberOfTrailingZeros(targets), them, occupied ^ kings) == 0)
                return true;
            targets &= targets - 1;
        }

        if (!isChecked()) {
            long unpinned = ~pinnedPieces(king, us, them, occupied);
            long opponent = us.isWhite() ? board.getBlack() : board.getWhite();

            long pieces = board.getKnights(us) & unpinned;
            while (pieces != 0) {
                if ((KnightMoves.KNIGHT_MOVES[Long.numberOfTrailingZeros(pieces)] & ~own) != 0) return true;
                pieces &= pieces - 1;
            }
            long queens = board.getQueens(us);
            pieces = (board.getRooks(us) | queens) & unpinned;
            while (pieces != 0) {
                if ((StraightLineMoves.getRookAttacks(Long.numberOfTrailingZeros(pieces), occupied) & ~own) != 0) return true;
                pieces &= pieces - 1;
            }
            pieces = (board.getBishops(us) | queens) & unpinned;
            while (pieces != 0) {
                if ((StraightLineMoves.getBishopAttacks(Long.numberOfTrailingZeros(pieces), occupied) & ~own) != 0) return true;
                pieces &= pieces - 1;
            }
            long pawns = board.getPawns(us) & unpinned;
            long pawnMoves = us.isWhite()
                ? ((pawns << Board.RANK_STEP) & ~occupied) | ((pawns << Board.ANTI_DIAGONAL_STEP) & ~Board.FILE_H & opponent) | ((pawns << Board.DIAGONAL_STEP) & ~Board.FILE_A & opponent)
                : ((pawns >>> Board.RANK_STEP) & ~occupied) | ((pawns >>> Board.DIAGONAL_STEP) & ~Board.FILE_H & opponent) | ((pawns >>> Board.ANTI_DIAGONAL_STEP) & ~Board.FILE_A & opponent);
            if (pawnMoves != 0)
                return true;
        }
        return !generateMoves().isEmpty();
    }

    public MoveList<Move> pseudoLegalMoves() {
        return pseudoLegalMoves(getActivePlayerColor());
    }

    public MoveList<Move> pseudoLegalMoves(PlayerColor playerColor) {
        return pseudoLegalMovesInto(new MoveList<>(new ArrayList<>(MOVE_LIST_CAPACITY)), playerColor);
    }

    private MoveList<Move> pseudoLegalMovesInto(MoveList<Move> playerMoves, PlayerColor playerColor) {
        board.rookMoves(playerMoves, playerColor);
        board.knightMoves(playerMoves, playerColor);
        board.bishopMoves(playerMoves, playerColor);
        board.queenMoves(playerMoves, playerColor);
        board.kingMoves(playerMoves, playerColor);
        board.pawnMoves(playerMoves, playerColor);

        return playerMoves;
    }

    /*
     * Removes pseudo-legal moves that leave the mover's king attacked, keeping the list order.
     *
     * Most moves are decided from check and pin masks without touching the board. Castling, en passant
     * captures and double pushes that set an en passant target are still made and undone: they are rare,
     * and making them writes back into the Move (en passant target), which callers rely on. Fast-path
     * captures get the capture piece that making the move would have recorded, because move ordering and
     * the transposition table read it before the move is played.
     */
    private void cleanUpMoves(MoveList<Move> playerMoves, PlayerColor us) {
        List<Move> moves = playerMoves.delegate;
        PlayerColor them = us.otherColor();
        long kings = board.getKings(us);

        if (Long.bitCount(kings) != 1) {  // test positions only; keep the exhaustive check
            retainIf(moves, this::isLegalByMakeUnmake);
            return;
        }

        int king = Long.numberOfTrailingZeros(kings);
        long occupied = board.getOccupied();
        long checkers = board.attackersTo(king, them, occupied);
        long checkMask = checkers == 0 ? ~0L
            : Long.bitCount(checkers) > 1 ? 0L
            : checkers | Lines.BETWEEN[king][Long.numberOfTrailingZeros(checkers)];
        long pinned = pinnedPieces(king, us, them, occupied);

        retainIf(moves, move -> isLegal(move, king, checkMask, pinned, occupied, them));
    }

    private boolean isLegal(Move move, int king, long checkMask, long pinned, long occupied, PlayerColor them) {
        if (move.isCastling() || move.isEnPassant() || move.isEnPassantCapture(board.getEnPassantTarget()))
            return isLegalByMakeUnmake(move);

        int from = move.getFrom();
        int to = move.getTo();
        long toBit = 1L << to;

        if (move.isCapture()) {
            Piece captured = board.get(to);
            if (captured != Piece.EMPTY) move.setCapturePiece(captured);
        }

        if (from == king)
            return board.attackersTo(to, them, occupied ^ (1L << king)) == 0;

        if ((toBit & checkMask) == 0)
            return false;

        return (pinned & (1L << from)) == 0 || (Lines.LINE[king][from] & toBit) != 0;
    }

    // Own pieces that are the only piece between the king and an enemy slider on its line.
    private long pinnedPieces(int king, PlayerColor us, PlayerColor them, long occupied) {
        long queens = board.getQueens(them);
        long snipers = (StraightLineMoves.getRookAttacks(king, 0L) & (board.getRooks(them) | queens))
            | (StraightLineMoves.getBishopAttacks(king, 0L) & (board.getBishops(them) | queens));
        long ours = us.isWhite() ? board.getWhite() : board.getBlack();
        long pinned = 0L;

        while (snipers != 0) {
            int sniper = Long.numberOfTrailingZeros(snipers);
            snipers &= snipers - 1;
            long between = Lines.BETWEEN[king][sniper] & occupied;
            if (between != 0 && (between & (between - 1)) == 0 && (between & ours) != 0)
                pinned |= between;
        }

        return pinned;
    }

    // The pre-T3 rule: castling never escapes check; otherwise make the move and test the mover's king.
    // Like the pre-T3 filter, it assumes the moves belong to the active player (isChecked() and move()
    // read the active colour); generateMoves() is the only caller of generateMovesFor().
    private boolean isLegalByMakeUnmake(Move move) {
        if (isChecked() && move.isCastling())
            return false;

        move(move);
        boolean legal = !isPlayerInCheck(getActivePlayerColor().otherColor());
        undo();

        return legal;
    }

    private static void retainIf(List<Move> moves, Predicate<Move> keep) {
        int kept = 0;
        for (int i = 0, n = moves.size(); i < n; i++) {
            Move move = moves.get(i);
            if (keep.test(move)) moves.set(kept++, move);
        }
        moves.subList(kept, moves.size()).clear();
    }

    /*
     * Long Algebraic notation without piece names is in the format
     * <FROM_AS_SQUARE_COORDS><TO_AS_SQUARE_COORDS><PROMOTION>
     * e.g.
     * - c2c3  <-- move pawn one space
     * - b7b8Q <-- queen promotion
     */
    public void moveLongNotation(String action) {
        String from, to;
        from = action.substring(0,2);
        to = action.substring(SQUARE_LENGTH, LONG_NOTATION_NO_PROMOTION_LENGTH);
        Piece promotion = (action.length() == LONG_NOTATION_PROMOTION_LENGTH) ? Piece.getPieceByPieceChar(action.substring(LONG_NOTATION_NO_PROMOTION_LENGTH, LONG_NOTATION_PROMOTION_LENGTH)) : null;

        int fromSquare = FenString.squareToLocation(from);
        int toSquare = FenString.squareToLocation(to);
        Piece piece = board.get(fromSquare);

        Move m = new Move(piece, fromSquare, toSquare, board.get(toSquare) != Piece.EMPTY);

        if((piece == Piece.WHITE_PAWN && toSquare >= Square.A8) || (piece == Piece.BLACK_PAWN && toSquare <= Square.H1))
            m.setPromotion(promotion);
        else {
            updateMoveForCastling(m);
            m.updateForEnPassant(getBoard().getWhitePawnBoard(), getBoard().getBlackPawnBoard());
            removeEnPassantIfAttackingPieceIsPinned(m);
        }

        move(m);
    }

    /*
     * This method simply finds the source and target positions.  It doesn't check if the
     * for any conditions such as whether the king is in check.
     *
     * Examples:
     * d3 - implied pawn + destination
     * dxe3 - implied pawn + rank + destination
     * d3xe3 im implied pawn + rank + file + capture + destination
     * d3+ - implied pawn + destination + check
     * Nxc8* - checkmate
     * Nd3 - piece + destination
     * Ncd3 - piece + rank + destination
     * N5d3 - piece + file + destination
     * Nc5d3 - piece + rank + file + destination
     * O-O   - king side castle
     * O-O-O - queen side castle
     * e8=Q  - pawn promotion
     * e8=Q+  - pawn promotion and check
     *
     * need to work backward from the destination to the source.
     * 1. the piece type can be derived from the action (first char)
     * 2. source has to be derived from the destination
     *
     * when there is ambiguity
     *    [https://www.chessprogramming.org/Algebraic_Chess_Notation#Ambiguities], use
     *    the following rules in order:
     *    1. file of departure if different
     *    2. rank of departure if the files are the same but the ranks differ
     *    3. the complete origin square coordinate otherwise
     *
     */
    public void move(String action) {
        logger.atDebug().log("action ({}): {}", getActivePlayerColor(), action);
        Move move = sanToMove(action);

        move(move);
    }

    public Move sanToMove(String action) {
        Piece promotionPiece;
        Move move;

        // Castling
        move = extractCastlingMove(action);

        if (move == null) {
            // Promotion
            int promotionMarker = action.indexOf('=');
            if (promotionMarker >= 0) {
                promotionPiece = Piece.getPieceByPieceChar(action.substring(promotionMarker + 1, promotionMarker + 2));
                action = action.substring(0, promotionMarker);
            } else
                promotionPiece = Piece.EMPTY;

            move = extractMoveFromAlgebraicNotation(action);
            move.setPromotion(promotionPiece);  // ok to set to null
            move.updateForEnPassant(getBoard().getWhitePawnBoard(), getBoard().getBlackPawnBoard());
        }

        return move;
    }

    public void move(Move move) {
        if (historySize == historyMove.length) growHistory();

        int slot = historySize++;
        historyMove[slot] = move;
        historyJournalMark[slot] = board.mark();
        historyEnPassant[slot] = board.getEnPassantTarget();
        historyCastling[slot] = board.getCastlingRights();
        historyHalfmove[slot] = movesWithoutCaptureOrPawnMove;
        historyFullmove[slot] = fullmoveCounter;
        historyHash[slot] = board.getZobristKey();
        historyCheck[slot] = check;

        updateBoard(move);
        switchActivePlayer();
        setActivePlayerIsInCheck();
        incrementClock();
        update50MoveRule(move);
        // The fullmove counter advances after black completes a move (active player is now white).
        if(getActivePlayerColor().isWhite())
            fullmoveCounter++;
    }

    public Move undo() {
        if (historySize > 0 && historyMove[historySize - 1] == null) {   // a null move: undo it properly
            undoNullMove();
            return null;
        }
        int slot = --historySize;
        Move move = historyMove[slot];
        historyMove[slot] = null;  // don't retain the Move

        // Square changes come back from the board's journal; scalars are restored directly and the
        // Zobrist key is restored wholesale, so none of these steps does incremental Zobrist work.
        board.rollback(historyJournalMark[slot]);
        board.restoreEnPassantTarget(historyEnPassant[slot]);
        board.restoreCastlingRights(historyCastling[slot]);
        check = historyCheck[slot];
        activePlayerColor = activePlayerColor.otherColor();
        board.forceZobristKey(historyHash[slot]);

        decrementClock();
        movesWithoutCaptureOrPawnMove = historyHalfmove[slot];
        fullmoveCounter = historyFullmove[slot];

        return move;
    }

    /**
     * Null move for search: the side to move passes. Clears the en passant square and flips the side
     * (both updating the Zobrist key), and sets a repetition floor so positions before the pass are
     * never matched as repeats. The halfmove clock is unchanged. Must not be called in check; undo
     * with {@link #undoNullMove()}.
     */
    public void makeNullMove() {
        if (historySize == historyMove.length) growHistory();

        int slot = historySize++;
        historyMove[slot] = null;
        historyJournalMark[slot] = board.mark();
        historyEnPassant[slot] = board.getEnPassantTarget();
        historyCastling[slot] = board.getCastlingRights();
        historyHalfmove[slot] = movesWithoutCaptureOrPawnMove;
        historyFullmove[slot] = fullmoveCounter;
        historyHash[slot] = board.getZobristKey();
        historyCheck[slot] = check;
        historyRepetitionFloor[slot] = repetitionFloor;

        board.clearEnPassantTarget();
        switchActivePlayer();
        setActivePlayerIsInCheck();
        incrementClock();
        if (getActivePlayerColor().isWhite())
            fullmoveCounter++;
        repetitionFloor = historySize;
    }

    public void undoNullMove() {
        int slot = --historySize;
        board.rollback(historyJournalMark[slot]);
        board.restoreEnPassantTarget(historyEnPassant[slot]);
        board.restoreCastlingRights(historyCastling[slot]);
        check = historyCheck[slot];
        activePlayerColor = activePlayerColor.otherColor();
        board.forceZobristKey(historyHash[slot]);
        decrementClock();
        movesWithoutCaptureOrPawnMove = historyHalfmove[slot];
        fullmoveCounter = historyFullmove[slot];
        repetitionFloor = historyRepetitionFloor[slot];
    }

    /** Whether the side to move has a knight, bishop, rook or queen (null-move zugzwang guard). */
    public boolean hasNonPawnMaterial() {
        PlayerColor us = getActivePlayerColor();
        return (board.getKnights(us) | board.getBishops(us) | board.getRooks(us) | board.getQueens(us)) != 0;
    }

    private void growHistory() {
        int capacity = historyMove.length * 2;
        historyMove = Arrays.copyOf(historyMove, capacity);
        historyJournalMark = Arrays.copyOf(historyJournalMark, capacity);
        historyEnPassant = Arrays.copyOf(historyEnPassant, capacity);
        historyCastling = Arrays.copyOf(historyCastling, capacity);
        historyHalfmove = Arrays.copyOf(historyHalfmove, capacity);
        historyFullmove = Arrays.copyOf(historyFullmove, capacity);
        historyHash = Arrays.copyOf(historyHash, capacity);
        historyCheck = Arrays.copyOf(historyCheck, capacity);
        historyRepetitionFloor = Arrays.copyOf(historyRepetitionFloor, capacity);
    }

    private void update50MoveRule(Move move) {
        if(move.isCapture() || move.getPiece() == Piece.WHITE_PAWN || move.getPiece() == Piece.BLACK_PAWN)
            movesWithoutCaptureOrPawnMove = 0;
        else
            movesWithoutCaptureOrPawnMove++;
    }

    void updateMoveForCastling(Move m) {
        int from = m.getFrom();
        int to = m.getTo();

        // if it is a castling
        if (from == CastlingHelper.WHITE_INITIAL_KING_LOCATION) { // e1
            if (to == CastlingHelper.WHITE_KING_SIDE_CASTLING_KING_LOCATION && board.canCastlingWhiteKingSide()) { // g1
                m.setCastling(CastlingHelper.WHITE_KING_SIDE_INITIAL_ROOK_LOCATION, CastlingHelper.WHITE_KING_SIDE_CASTLING_ROOK_LOCATION);
            } else if (to == CastlingHelper.WHITE_QUEEN_SIDE_CASTLING_KING_LOCATION && board.canCastlingWhiteQueenSide()) { // b1
                m.setCastling(CastlingHelper.WHITE_QUEEN_SIDE_INITIAL_ROOK_LOCATION, CastlingHelper.WHITE_QUEEN_SIDE_CASTLING_ROOK_LOCATION);
            }
        } else if (from == CastlingHelper.BLACK_INITIAL_KING_LOCATION) { // g8 || b8
            if (to == CastlingHelper.BLACK_KING_SIDE_CASTLING_KING_LOCATION && board.canCastlingBlackKingSide()) {
                m.setCastling(CastlingHelper.BLACK_KING_SIDE_INITIAL_ROOK_LOCATION, CastlingHelper.BLACK_KING_SIDE_CASTLING_ROOK_LOCATION);
            } else if (to == CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_KING_LOCATION && board.canCastlingBlackQueenSide()) {
                m.setCastling(CastlingHelper.BLACK_QUEEN_SIDE_INITIAL_ROOK_LOCATION, CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_ROOK_LOCATION);
            }
        }
    }

    private void updateBoard(Move move) {
        int removed = this.getBoard().update(move);
        removeCastlingRightsFor(move, removed);
        board.setEnPassantTarget(move.getEnPassantTarget());   // set en passant
        removeEnPassantIfAttackingPieceIsPinned(move);         // determine if it should be removed (or not)
        board.setEnPassantTarget(move.getEnPassantTarget());   // set the en passant with the updated info
    }

    public String getMoveHistory() {
        StringBuilder sb = new StringBuilder();

        for(int i = 0; i < historySize; i++) {
            if(i % 2 == 0) sb.append((i / 2) + 1).append(". ");
            sb.append(historyMove[i] == null ? UCI_NULL_MOVE : historyMove[i].toLongSan()).append(" ");
        }

        return sb.toString();
    }

    private Move extractMoveFromAlgebraicNotation(String action) {
        int destination = FenString.squareToLocation(action);
        int source = -1;
        int[] possibleSourceLocations;

        int takeMarker = action.contains("x") ? 1 : 0;
        String sourceHint = switch (action.charAt(action.length() - 1)) {
            case '+', '*', '#' -> action.substring(0, action.length() - SAN_SQUARE_AND_SUFFIX_LENGTH - takeMarker);
            default -> action.substring(0, action.length() - 2 - takeMarker);
        };

        char pieceToMoveChar = sourceHint.isEmpty() ? 0 : sourceHint.charAt(0);
        String sourceHintWithoutPiece;

        switch(pieceToMoveChar) {
            case Piece.KING_ALGEBRAIC,
                Piece.QUEEN_ALGEBRAIC,
                Piece.ROOK_ALGEBRAIC,
                Piece.BISHOP_ALGEBRAIC,
                Piece.KNIGHT_ALGEBRAIC
                -> sourceHintWithoutPiece = sourceHint.substring(1);
            default -> sourceHintWithoutPiece = sourceHint;
        }

        char rankSpecified = 0;  // 1-8
        char fileSpecified = 0;  // a-h
        char firstChar;

        switch(sourceHintWithoutPiece.length()) {
            case 1:
                firstChar = sourceHintWithoutPiece.charAt(0);
                if(firstChar >= FIRST_RANK_CHAR && firstChar <= LAST_RANK_CHAR)
                    rankSpecified = firstChar;
                else if (firstChar >= FIRST_FILE_CHAR && firstChar <= LAST_FILE_CHAR) {
                    fileSpecified = firstChar;
                }
                break;
            case 2:
                rankSpecified = sourceHintWithoutPiece.charAt(0);
                fileSpecified = sourceHintWithoutPiece.charAt(1);
                break;
            default:
                break;  // no source hint
        }

        int tempLocation;
        boolean capture = false;

        possibleSourceLocations =
            switch(pieceToMoveChar) {
                case Piece.KING_ALGEBRAIC -> this.getBoard().getKingLocations(this.getActivePlayerColor());
                case Piece.QUEEN_ALGEBRAIC -> this.getBoard().getQueenLocations(this.getActivePlayerColor());
                case Piece.BISHOP_ALGEBRAIC -> this.getBoard().getBishopLocations(this.getActivePlayerColor());
                case Piece.KNIGHT_ALGEBRAIC -> this.getBoard().getKnightLocations(this.getActivePlayerColor());
                case Piece.ROOK_ALGEBRAIC -> this.getBoard().getRookLocations(this.getActivePlayerColor());
                default -> this.getBoard().getPawnLocations(this.getActivePlayerColor());
            };

        Piece piece = null;

        for (int possibleSourceLocation : possibleSourceLocations) {
            tempLocation = possibleSourceLocation;
            piece = this.getBoard().get(tempLocation);
            PieceMovesInterface pm = piece.generateMoves(this.board, tempLocation, board.getCastlingRights(), board.getEnPassantTarget());

            // if the piece being reviewed isn't in the rank specified then skip over it
            if (rankSpecified != 0 && ((FIRST_RANK_CHAR + (Board.rank(tempLocation))) != rankSpecified)) {
                continue;
            }

            // if the piece being reviewed isn't in the file specified then skip over it
            if (fileSpecified != 0 && ((FIRST_FILE_CHAR + Board.file(tempLocation)) != fileSpecified)) {
                continue;
            }

            if ((pm.getNonCaptureMoves() & (1L << destination)) != 0) {
                source = tempLocation;
                break;
            }

            if ((pm.getCaptureMoves() & (1L << destination)) != 0) {
                capture = true;
                source = tempLocation;
                break;
            }
        }

        assert(source != -1);  // source wasn't found in the possible locations

        Move move = new Move(piece, source, destination, capture);
        if(capture) move.setCapturePiece(board.get(destination));

        return move;
    }

    private Move extractCastlingMove(String action) {
        Piece castlingPiece = null;
        int sourceLocation = -1;
        int destinationLocation = -1;
        int secondarySourceLocation = -1;
        int secondaryDestinationLocation = -1;
        Move move;

        if (QUEEN_SIDE_CASTLE_SAN.equals(action)) {  // queen side castling
            if (this.getActivePlayerColor() == PlayerColor.BLACK) {
                castlingPiece = Piece.BLACK_KING;
                sourceLocation = CastlingHelper.BLACK_INITIAL_KING_LOCATION;
                destinationLocation = CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_KING_LOCATION;
                secondarySourceLocation = CastlingHelper.BLACK_QUEEN_SIDE_INITIAL_ROOK_LOCATION;
                secondaryDestinationLocation = CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_ROOK_LOCATION;
            } else if (this.getActivePlayerColor() == PlayerColor.WHITE) {
                castlingPiece = Piece.WHITE_KING;
                sourceLocation = CastlingHelper.WHITE_INITIAL_KING_LOCATION;
                destinationLocation = CastlingHelper.WHITE_QUEEN_SIDE_CASTLING_KING_LOCATION;
                secondarySourceLocation = CastlingHelper.WHITE_QUEEN_SIDE_INITIAL_ROOK_LOCATION;
                secondaryDestinationLocation = CastlingHelper.WHITE_QUEEN_SIDE_CASTLING_ROOK_LOCATION;
            }
        } else if (KING_SIDE_CASTLE_SAN.equals(action)) { // king side castle
            if (this.getActivePlayerColor() == PlayerColor.BLACK) {
                castlingPiece = Piece.BLACK_KING;
                sourceLocation = CastlingHelper.BLACK_INITIAL_KING_LOCATION;
                destinationLocation = CastlingHelper.BLACK_KING_SIDE_CASTLING_KING_LOCATION;
                secondarySourceLocation = CastlingHelper.BLACK_KING_SIDE_INITIAL_ROOK_LOCATION;
                secondaryDestinationLocation = CastlingHelper.BLACK_KING_SIDE_CASTLING_ROOK_LOCATION;
            } else if (this.getActivePlayerColor() == PlayerColor.WHITE) {
                castlingPiece = Piece.WHITE_KING;
                sourceLocation = CastlingHelper.WHITE_INITIAL_KING_LOCATION;
                destinationLocation = CastlingHelper.WHITE_KING_SIDE_CASTLING_KING_LOCATION;
                secondarySourceLocation = CastlingHelper.WHITE_KING_SIDE_INITIAL_ROOK_LOCATION;
                secondaryDestinationLocation = CastlingHelper.WHITE_KING_SIDE_CASTLING_ROOK_LOCATION;
            }
        }

        if(castlingPiece != null) {
            move = new Move(castlingPiece, sourceLocation, destinationLocation, Move.NON_CAPTURE);
            move.setCastling(secondarySourceLocation, secondaryDestinationLocation);

            return move;
        }

        return null;
    }

    private void removeCastlingRightsFor(Move m, int removedLocation) {
        if(m.isCapture()) {
            switch(removedLocation) {
                case CastlingHelper.WHITE_QUEEN_SIDE_INITIAL_ROOK_LOCATION: board.clearCastlingWhiteQueenSide(); break;
                case CastlingHelper.WHITE_KING_SIDE_INITIAL_ROOK_LOCATION:  board.clearCastlingWhiteKingSide(); break;
                case CastlingHelper.BLACK_QUEEN_SIDE_INITIAL_ROOK_LOCATION: board.clearCastlingBlackQueenSide(); break;
                case CastlingHelper.BLACK_KING_SIDE_INITIAL_ROOK_LOCATION:  board.clearCastlingBlackKingSide(); break;
                default: break;  // the captured piece wasn't on a rook's starting square
            }
        }

        switch(m.getFrom()) {
            case CastlingHelper.WHITE_INITIAL_KING_LOCATION: board.clearCastlingWhite(); break;
            case CastlingHelper.BLACK_INITIAL_KING_LOCATION: board.clearCastlingBlack(); break;
            case CastlingHelper.WHITE_QUEEN_SIDE_INITIAL_ROOK_LOCATION: board.clearCastlingWhiteQueenSide(); break;
            case CastlingHelper.WHITE_KING_SIDE_INITIAL_ROOK_LOCATION: board.clearCastlingWhiteKingSide(); break;
            case CastlingHelper.BLACK_QUEEN_SIDE_INITIAL_ROOK_LOCATION: board.clearCastlingBlackQueenSide(); break;
            case CastlingHelper.BLACK_KING_SIDE_INITIAL_ROOK_LOCATION: board.clearCastlingBlackKingSide(); break;
            default: break;  // the moving piece didn't start on a king or rook square
        }
    }

    /*
     * <FEN> ::= <Piece Placement>
     * ' ' <Side to move>
     * ' ' <Castling ability>
     * ' ' <En passant target square>
     * ' ' <HalfMove clock>
     * ' ' <FullMove counter>
     */
    public String asFen() {
        return this.getPiecePlacement() +
            ' ' +
            this.getActivePlayerColor() +
            ' ' +
            board.getCastlingRightsForFen() +
            ' ' +
            this.board.getEnPassantTargetAsFen() +
            ' ' +
            this.getHalfMoveClock() +
            ' ' +
            this.getFullMoveCounter();
    }

    public String asFenNoCounters() {
        return this.getPiecePlacement() +
            ' ' +
            this.getActivePlayerColor() +
            ' ' +
            board.getCastlingRightsForFen() +
            ' ' +
            this.board.getEnPassantTargetAsFen();
    }

    public Move getLastMove() {
        if(historySize == 0)
            return null;

        return historyMove[historySize - 1];
    }

    // --------------------------- check game state ---------------------------

    public boolean isChecked() {
        return check;
    }

    public boolean isDraw() {
        return exceededMoves() ||
            isStalemate() ||
            hasInsufficientMaterials() ||
            isRepetition();
    }

    public boolean isCheckmated() {
        return isChecked() && generateMoves().isEmpty();
    }

    // 3-fold repetition
    // https://en.wikipedia.org/wiki/Threefold_repetition
    public boolean isRepetition() {
        int n = THREEFOLD_EARLIER_OCCURRENCES;
        long[] temp = historyHash;  // only the first historySize slots are live
        int length = historySize;
        if (length >= MIN_REPETITION_PLIES) {
            long lastKey = getZobristKey();
            int rep = 0;

            // looking for two other matches in the history, moving in reverse order, and only looking at moves for the same color (-2).
            for(int x = length - MIN_REPETITION_PLIES; x >= repetitionFloor; x -= PLIES_PER_MOVE) {   // not past a null move
                if(temp[x] == lastKey && ++rep >= n)
                    return true;
            }
        }
        return false;
    }

    /**
     * Draw test for the search: the 50-move rule, or the current position already occurred (with the
     * same side to move) since the last capture or pawn move. One earlier occurrence is enough inside
     * a search: if a position can repeat once, either side can repeat it again.
     */
    public boolean isDrawForSearch() {
        if (movesWithoutCaptureOrPawnMove >= FIFTY_MOVE_RULE_HALFMOVES)
            return true;
        long key = getZobristKey();
        // historyHash[x] is the position before move x, i.e. (historySize - x) plies ago. Positions older
        // than the halfmove clock are separated from this one by an irreversible move.
        int oldest = Math.max(repetitionFloor, historySize - movesWithoutCaptureOrPawnMove);
        for (int x = historySize - MIN_REPETITION_PLIES; x >= oldest; x -= PLIES_PER_MOVE)
            if (historyHash[x] == key)
                return true;
        return false;
    }

    public boolean isOver() {
        return isCheckmated() || hasResigned() || isStalemate() || hasInsufficientMaterials() || exceededMoves() || isRepetition() || isSpinning();
    }

    private boolean isSpinning() {
        return this.clock > SPINNING_CLOCK_LIMIT;
    }

    public boolean exceededMoves() {
        return limitMovesTo50 && past50moves();
    }

    public boolean past50moves() {
        return movesWithoutCaptureOrPawnMove >= FIFTY_MOVE_RULE_HALFMOVES;
    }

    public boolean hasInsufficientMaterials() {
        return getBoard().hasInsufficientMaterials(isOutOfTime());
    }

    public void markTimeComplete() {
        outOfTime = true;
    }

    public boolean isOutOfTime() {
        return outOfTime;
    }

    public boolean isStalemate() {
        return !isChecked() && generateMoves().isEmpty();
    }

    public boolean hasResigned() {
        return false;
    }

    public long getZobristKey() {
        return board.getZobristKey();
    }
    public long calculateFullZorbistKey() {
        return board.calculateFullZorbistKey(getActivePlayerColor());
    }

    // --------------------------- clocks ---------------------------
    public void setClock(int clock) { this.clock = clock; }
    public int getClock() { return this.clock; }
    public void incrementClock() { this.clock++; }
    public void decrementClock() { this.clock--; }

    public int getFullMoveCounter() {
        return this.fullmoveCounter;
    }

    public int getHalfMoveClock() {
        return this.movesWithoutCaptureOrPawnMove;
    }

    // --------------------------- Performance and Debugging ---------------------------
    public SortedMap<String, Long> perftAtRoot(int depth) {
        SortedMap<String, Long> perftResults = new TreeMap<>();

        MoveList<Move> moves = this.generateMoves();

        long moveCounter;

        for (var move : moves) {
//            logger.atInfo().log("root move: {}", move);

            if(depth > 1) {
                move(move);
                moveCounter = perft(depth - 1);
//            logger.atInfo().log("perft: {} {}", move, moveCounter);
                undo();
            } else {
                moveCounter = 1;
            }

            perftResults.put(move.toLongSan(), moveCounter);
        }

        // printPerft(perftResults);

        return perftResults;
    }

    public long perft(int depth) {
//        logger.atInfo().log("perft FEN: {}", this.asFen());
        MoveList<Move> moves = this.generateMoves();

        if (depth == 1)
            return moves.size();

        long moveCounter = 0;

        for (var move : moves) {
//            logger.atInfo().log("move: {}", move);
            move(move);
            moveCounter += perft(depth - 1);
            undo();
        }

        return moveCounter;
    }

    public void printPerft(SortedMap<String, Long> perftResults) {
        logger.atInfo().log("Perft Results");
        logger.atInfo().log("-------------");
        for(var r : perftResults.entrySet()) {
            logger.atInfo().log("{} {}", r.getKey(), r.getValue());
        }

        logger.atInfo().log("Nodes searched: {}", perftResults.values().stream().reduce(0L, Long::sum));
    }

    public void printOccupied() {
        board.printOccupiedBoard();

        logger.atDebug().log("   abcdefgh");
        logger.atDebug().log("--------------------------");
        logger.atDebug().log("FEN:           {}", asFen());
        logger.atDebug().log("isOver:        {}", isOver());
        logger.atDebug().log("Winner is:     {}", getWinner());
        logger.atDebug().log("move count:    {}", historySize);
        logger.atDebug().log("moves:         {}", getMoveHistory());
        logger.atDebug().log("");
        logger.atDebug().log("isCheckmated:  {}", isCheckmated());
        logger.atDebug().log("isDraw?:       {}", isDraw());
        logger.atDebug().log("hasResigned:   {}", hasResigned());
        logger.atDebug().log("isStalemate:   {}", isStalemate());
        logger.atDebug().log("hasRepeated:   {}", isRepetition());
        logger.atDebug().log("");
        logger.atDebug().log("exceededMoves: {}", exceededMoves());
        logger.atDebug().log("is spinning:   {}", isSpinning());
        logger.atDebug().log("hasInsufficientMaterials: {}", hasInsufficientMaterials());
        logger.atDebug().log("--------------------------");
    }

    public String getWinner() {
        if(isDraw()) return "Draw";
        if(isStalemate()) return "Stalemate";
        if(isCheckmated()) return "Checkmate: " + getActivePlayerColor().otherColor();
        if(exceededMoves()) return "Moves exceeded";
        return "unknown";
    }
}
