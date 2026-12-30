package com.stateofflux.chess.model;

import java.lang.invoke.MethodHandles;
import java.util.Arrays;

import com.stateofflux.chess.model.pieces.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Board {
    final static Logger logger = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());

    public static final long RANK_1 = 0xffL;
    public static final long RANK_2 = 0xff00L;
    public static final long RANK_3 = 0xff0000L;
    public static final long RANK_4 = 0xff000000L;
    public static final long RANK_5 = 0xff00000000L;
    public static final long RANK_6 = 0xff0000000000L;
    public static final long RANK_7 = 0xff000000000000L;
    public static final long RANK_8 = 0xff00000000000000L;

    // Bitboard shift amounts. Square index = rank * 8 + file (a1 = 0, h8 = 63), so shifting left moves
    // towards rank 8 and shifting right towards rank 1. Mask the wrapped file after a sideways step.
    public static final int RANK_STEP = 8;            // one rank
    public static final int FILE_STEP = 1;            // one file
    public static final int DIAGONAL_STEP = 9;        // a1-h8 direction: << is up-right, >>> is down-left
    public static final int ANTI_DIAGONAL_STEP = 7;   // h1-a8 direction: << is up-left, >>> is down-right

    public static final int SQUARES = 64;
    public static final int FILES = 8;
    public static final int RANKS = 8;
    public static final int LAST_FILE = FILES - 1;
    public static final int LAST_RANK = RANKS - 1;
    public static final int LAST_SQUARE = SQUARES - 1;
    public static final int RANK_SHIFT = 3;                 // location >> RANK_SHIFT = rank (div FILES)
    public static final int FILE_MASK = FILES - 1;          // location & FILE_MASK = file (modulo FILES)
    public static final int DOUBLE_RANK_STEP = 2 * RANK_STEP;  // a pawn's initial two-square push
    public static final int DECIMAL_RADIX = 10;
    public static final char RANK_SEPARATOR = '/';          // FEN rank separator
    private static final int INITIAL_PAWN_COUNT = FILES;
    private static final int TOFEN_CAPACITY = 100;   // initial StringBuilder size for toFen()
    private static final int LAST_RANK_START = LAST_RANK * FILES;  // a8: first square of the top rank

    public static final long FILE_H = 0x8080808080808080L;
    public static final long FILE_G = 0x4040404040404040L;
    public static final long FILE_F = 0x2020202020202020L;
    public static final long FILE_E = 0x1010101010101010L;
    public static final long FILE_D = 0x808080808080808L;
    public static final long FILE_C = 0x404040404040404L;
    public static final long FILE_B = 0x202020202020202L;
    public static final long FILE_A = 0x101010101010101L;

    private final ZobristHasher zobristHasher;
    private long[] boards;

    // caches
    private long occupiedBoard;
    private long blackBoard;
    private long whiteBoard;
    private long blackBoardWithoutKing;
    private long whiteBoardWithoutKing;
    private Piece[] pieceCache;

    // instance vars
    protected int castlingRights;
    private int enPassantTarget;

    /*
     * Change journal for make/unmake. Every square change made through setByBoard, clearByBoard or
     * clearLocation appends one packed entry; rollback(mark) reverses entries back to a mark.
     * Entry layout: bit 15 = op (1 = set, 0 = clear), bits 11-14 = board index,
     * bits 6-10 = piece-cache index at that square before the change, bits 0-5 = location.
     */
    private static final int JOURNAL_SET = 1 << 15;
    private static final Piece[] PIECE_BY_INDEX = new Piece[Piece.SIZE];
    static {
        for (Piece p : Piece.values()) PIECE_BY_INDEX[p.getIndex()] = p;
    }
    private static final int JOURNAL_CAPACITY = 256;
    private static final int LOCATION_BITS = 6;
    private static final int PIECE_INDEX_SHIFT = LOCATION_BITS;
    private static final int PIECE_INDEX_BITS = 5;
    private static final int BOARD_INDEX_SHIFT = PIECE_INDEX_SHIFT + PIECE_INDEX_BITS;
    private static final int BOARD_INDEX_BITS = 4;
    private static final int LOCATION_MASK = (1 << LOCATION_BITS) - 1;
    private static final int PIECE_INDEX_MASK = (1 << PIECE_INDEX_BITS) - 1;
    private static final int BOARD_INDEX_MASK = (1 << BOARD_INDEX_BITS) - 1;
    private int[] journal = new int[JOURNAL_CAPACITY];
    private int journalSize = 0;

    // --------------------------- Constructors ---------------------------
    /*
     * RANKS:
     *   8 | 56 57 58 59 60 61 62 63 (MSB,
     *   7 | 48 49 50 51 52 53 54 55 left)
     *   6 | 40 41 42 43 44 45 46 47
     *   5 | 32 33 34 35 36 37 38 39
     *   4 | 24 25 26 27 28 29 30 31
     *   3 | 16 17 18 19 20 21 22 23
     *   2 |  8  9 10 11 12 13 14 15
     *   1 |  0  1  2  3  4  5  6  7 (LSB, right)
     * -------------------------------------------
     * FILES: a  b  c  d  e  f  g  h
     */
    public Board() {
        boards = new long[Piece.SIZE];
        pieceCache = new Piece[SQUARES];
        zobristHasher = new ZobristHasher();

        setDefaultCastlingRights();
        clearPieceCache();  // initialize all space to Piece.EMPTY

        setByBoard(Piece.WHITE_KING,   Square.E1);
        setByBoard(Piece.WHITE_QUEEN,  Square.D1);
        setByBoard(Piece.WHITE_ROOK,   Square.A1);
        setByBoard(Piece.WHITE_ROOK,   Square.H1);
        setByBoard(Piece.WHITE_KNIGHT, Square.B1);
        setByBoard(Piece.WHITE_KNIGHT, Square.G1);
        setByBoard(Piece.WHITE_BISHOP, Square.C1);
        setByBoard(Piece.WHITE_BISHOP, Square.F1);
        setByBoard(Piece.WHITE_PAWN,   Square.A2);
        setByBoard(Piece.WHITE_PAWN,   Square.B2);
        setByBoard(Piece.WHITE_PAWN,   Square.C2);
        setByBoard(Piece.WHITE_PAWN,   Square.D2);
        setByBoard(Piece.WHITE_PAWN,   Square.E2);
        setByBoard(Piece.WHITE_PAWN,   Square.F2);
        setByBoard(Piece.WHITE_PAWN,   Square.G2);
        setByBoard(Piece.WHITE_PAWN,   Square.H2);

        setByBoard(Piece.BLACK_KING,   Square.E8);
        setByBoard(Piece.BLACK_QUEEN,  Square.D8);
        setByBoard(Piece.BLACK_ROOK,   Square.H8);
        setByBoard(Piece.BLACK_ROOK,   Square.A8);
        setByBoard(Piece.BLACK_KNIGHT, Square.B8);
        setByBoard(Piece.BLACK_KNIGHT, Square.G8);
        setByBoard(Piece.BLACK_BISHOP, Square.C8);
        setByBoard(Piece.BLACK_BISHOP, Square.F8);
        setByBoard(Piece.BLACK_PAWN,   Square.A7);
        setByBoard(Piece.BLACK_PAWN,   Square.B7);
        setByBoard(Piece.BLACK_PAWN,   Square.C7);
        setByBoard(Piece.BLACK_PAWN,   Square.D7);
        setByBoard(Piece.BLACK_PAWN,   Square.E7);
        setByBoard(Piece.BLACK_PAWN,   Square.F7);
        setByBoard(Piece.BLACK_PAWN,   Square.G7);
        setByBoard(Piece.BLACK_PAWN,   Square.H7);

        calculateAllCacheBoards();
        journalSize = 0;  // setup writes are never rolled back

        enPassantTarget = PawnMoves.NO_EN_PASSANT_VALUE;  // set to -1 and don't update zobrist key.  May be better to have a non 0 value (64) so that it is always set and unset?
    }

    /*
     * Build a board using a fen string
     */
    public Board(String fen) {
        boards = new long[Piece.SIZE];
        pieceCache = new Piece[SQUARES];
        zobristHasher = new ZobristHasher();

        enPassantTarget = PawnMoves.NO_EN_PASSANT_VALUE;
        clearPieceCache();  // initialize all squares to Piece.EMPTY before populating
        this.populate(fen);
        populatePieceCache();
        calculateAllCacheBoards();
        journalSize = 0;  // setup writes are never rolled back
    }

    // --------------------------- Static Methods ---------------------------
    public static int rank(int location) {
        return location >> RANK_SHIFT;   // div 8
    }

    public static int file(int location) {
        return location & FILE_MASK;  // modulo 8
    }

    /** returns locations from 0-63 **/
    public static int[] bitboardToArray(long l) {
        int[] result = new int[Long.bitCount(l)];
        int counter = 0;

        // Visit only the set bits, lowest first: the same ascending order as a scan of all squares.
        for (long bits = l; bits != 0; bits &= bits - 1) {
            result[counter++] = Long.numberOfTrailingZeros(bits);
        }

        return result;
    }

    // --------------------------- Static Debugging Methods ---------------------------
    public static void printOccupied(long board) {
        String reversedLong = longToReversedBinaryString(board);

        for (int rank = LAST_RANK; rank >= 0; rank--) {
            logger.atInfo().log("{}: {}",
                rank + 1,
                reversedLong.substring(rank * FILES, (rank + 1) * FILES).replace('0', '.'));
        }

        logger.atInfo().log("   abcdefgh");
    }

    public static String longToReversedBinaryString(long l) {
        StringBuilder sb = new StringBuilder();
        sb.append("0".repeat(Long.numberOfLeadingZeros(l)));
        sb.append(Long.toBinaryString(l));

        return sb.reverse().toString();
    }

    // --------------------------- Instance Methods ---------------------------

    public void printOccupiedBoard() {
        StringBuilder prettyBoard = new StringBuilder(SQUARES);

        for (int i = 0; i < SQUARES; i++) {
            prettyBoard.insert(i, get(i));
        }

        CharSequence[] ranks = new CharSequence[RANKS];

        for (int i = LAST_RANK; i >= 0; i--) {
            ranks[i] = prettyBoard.subSequence(i * FILES, (i + 1) * FILES).toString().replace("", " ");
            logger.atDebug().log("{}: {}", i + 1, ranks[i]);
        }
        logger.atDebug().log("-+-----------------");
        logger.atDebug().log("    a b c d e f g h");
    }

    public long[] getBoards() {
        return boards;
    }

    private void populate(String fen) {
        char[] fenCh = fen.toCharArray();
        int rank = LAST_RANK;
        int location = LAST_RANK_START;

        for (char element : fenCh) {
            if (element == RANK_SEPARATOR) {
                if (Board.file(location) != 0)
                    throw new IllegalArgumentException("Invalid FEN: " + fen);

                location = --rank * FILES;

                continue;
            }

            // break if the fenCH[i] is a digit
            if (Character.isDigit(element)) {
                location += Character.digit(element, DECIMAL_RADIX);
                continue;
            }

            location = set(element, location);
        }
    }

    public void setByBoard(Piece piece, int location) {
        assert location >= 0;

        long bit = 1L << location;
        // One piece per square: the incremental caches (and clearByBoard) rely on it.
        assert (occupiedBoard & bit) == 0 : "setByBoard onto occupied square " + location;
        record(JOURNAL_SET, piece.getIndex(), location);
        this.boards[piece.getIndex()] |= bit;
        setCacheBits(piece.getIndex(), bit);
        zobristHasher.updatePiece(piece, location);
        pieceCache[location] = piece;
    }

    public void clearByBoard(Piece piece, int boardIndex, int location) {
        if(piece == Piece.EMPTY)
            return;

        long bit = 1L << location;
        record(0, boardIndex, location);
        this.boards[boardIndex] &= ~bit;
        clearCacheBits(boardIndex, bit);
        zobristHasher.updatePiece(piece, location);
        pieceCache[location] = Piece.EMPTY;
    }

    /*
     * Keep the aggregate cache boards in step with a single-square change, so update() need not
     * recompute them from all piece boards. Board indices 0-5 are white (0 is the king), 6-11 black
     * (6 is the king). EMPTY (12) contributes to no colour cache, matching calculateAllCacheBoards().
     */
    private void setCacheBits(int boardIndex, long bit) {
        occupiedBoard |= bit;
        if (boardIndex < Piece.PIECE_TYPES_PER_SIDE) {
            whiteBoard |= bit;
            if (boardIndex != 0) whiteBoardWithoutKing |= bit;
        } else if (boardIndex < Piece.COLORED_PIECE_COUNT) {
            blackBoard |= bit;
            if (boardIndex != Piece.PIECE_TYPES_PER_SIDE) blackBoardWithoutKing |= bit;
        }
    }

    private void clearCacheBits(int boardIndex, long bit) {
        long keep = ~bit;
        occupiedBoard &= keep;
        if (boardIndex < Piece.PIECE_TYPES_PER_SIDE) {
            whiteBoard &= keep;
            whiteBoardWithoutKing &= keep;
        } else if (boardIndex < Piece.COLORED_PIECE_COUNT) {
            blackBoard &= keep;
            blackBoardWithoutKing &= keep;
        }
    }

    private void record(int op, int boardIndex, int location) {
        if (journalSize == journal.length) journal = Arrays.copyOf(journal, journal.length * 2);
        journal[journalSize++] = op | (boardIndex << BOARD_INDEX_SHIFT) | (pieceCache[location].getIndex() << PIECE_INDEX_SHIFT) | location;
    }

    /** The current journal position, to pass to rollback(). */
    public int mark() {
        return journalSize;
    }

    /*
     * Undo every square change made since mark, newest first, restoring the piece boards, the cache
     * boards and the piece cache. The Zobrist key is not touched: callers restore it wholesale.
     */
    public void rollback(int mark) {
        assert mark >= 0 && mark <= journalSize : "rollback to " + mark + " beyond journal size " + journalSize;
        for (int i = journalSize - 1; i >= mark; i--) {
            int entry = journal[i];
            int location = entry & LOCATION_MASK;
            int boardIndex = (entry >>> BOARD_INDEX_SHIFT) & BOARD_INDEX_MASK;
            long bit = 1L << location;

            if ((entry & JOURNAL_SET) != 0) {
                boards[boardIndex] &= ~bit;
                clearCacheBits(boardIndex, bit);
            } else {
                boards[boardIndex] |= bit;
                setCacheBits(boardIndex, bit);
            }
            pieceCache[location] = PIECE_BY_INDEX[(entry >>> PIECE_INDEX_SHIFT) & PIECE_INDEX_MASK];
        }
        journalSize = mark;
    }

    /** True when the cache boards match a full recomputation from the piece boards. Test support. */
    boolean cachesConsistent() {
        // Mirrors calculateAllCacheBoards() exactly.
        long occupied = 0L, whiteNoKing = 0L, blackNoKing = 0L;
        for (int i = 0; i < boards.length; i++) occupied |= boards[i];
        for (int i = 1; i < Piece.PIECE_TYPES_PER_SIDE; i++) whiteNoKing |= boards[i];
        for (int i = Piece.PIECE_TYPES_PER_SIDE + 1; i < Piece.COLORED_PIECE_COUNT; i++) blackNoKing |= boards[i];
        return occupied == occupiedBoard
            && whiteNoKing == whiteBoardWithoutKing
            && blackNoKing == blackBoardWithoutKing
            && (whiteNoKing | boards[Piece.WHITE_KING.getIndex()]) == whiteBoard
            && (blackNoKing | boards[Piece.BLACK_KING.getIndex()]) == blackBoard;
    }

    // TODO: This is only used in one place.  Can I remove it?
    protected void clearLocation(Piece p, int location) {
        long bitToClear = 1L << location;
        boolean cleared = false;
        for(int i = 0; i < boards.length; i++) {
            if((boards[i] & bitToClear) != 0) {
                // clear the bit at the location on all boards
                // zobristHasher.toggleZorbistMask(bitToClear);
                record(0, i, location);
                boards[i] &= ~bitToClear;
                clearCacheBits(i, bitToClear);
                cleared = true;
                break;
            }
        }

        if(cleared) {
            zobristHasher.updatePiece(p, location);  // xor the piece off the hash
            pieceCache[location] = Piece.EMPTY;
        }
    }

    public int set(char element, int location) {
        for (Piece piece : Piece.values()) {
            if (element == piece.getPieceChar()) {
                if (piece == Piece.EMPTY)
                    throw new IllegalArgumentException("Cannot place empty piece");

                setByBoard(piece, location);
                location++;
                break;
            }
        }
        return location;
    }

    /*
     * return the character representing a piece
     */

    public Piece get(int location) {
        return pieceCache[location];
    }

    protected int getBoardIndex(int location) {
        for (int index = 0; index < this.boards.length; index++) {
            if ((this.boards[index] & (1L << location)) != 0)
                return index;
        }

        throw new AssertionError("Location not found: " + location);
    }

    protected int getBoardIndex(int location, PlayerColor pc) {
        int[] indices = pc.isWhite() ? Piece.WHITE_INDEX : Piece.BLACK_INDEX;

        for (int index = 0; index < indices.length; index++) {
            if ((this.boards[indices[index]] & (1L << location)) != 0)
                return indices[index];
        }

        throw new AssertionError("Location not found: " + location);
    }

    public long getBlackKingBoard()   { return boards[Piece.BLACK_KING.getIndex()]; }
    public long getBlackQueenBoard()  { return boards[Piece.BLACK_QUEEN.getIndex()]; }
    public long getBlackBishopBoard() { return boards[Piece.BLACK_BISHOP.getIndex()]; }
    public long getBlackKnightBoard() { return boards[Piece.BLACK_KNIGHT.getIndex()]; }
    public long getBlackRookBoard()   { return boards[Piece.BLACK_ROOK.getIndex()]; }
    public long getBlackPawnBoard()   { return boards[Piece.BLACK_PAWN.getIndex()]; }

    public long getWhiteKingBoard()   { return boards[Piece.WHITE_KING.getIndex()]; }
    public long getWhiteQueenBoard()  { return boards[Piece.WHITE_QUEEN.getIndex()]; }
    public long getWhiteBishopBoard() { return boards[Piece.WHITE_BISHOP.getIndex()]; }
    public long getWhiteKnightBoard() { return boards[Piece.WHITE_KNIGHT.getIndex()]; }
    public long getWhiteRookBoard()   { return boards[Piece.WHITE_ROOK.getIndex()]; }
    public long getWhitePawnBoard()   { return boards[Piece.WHITE_PAWN.getIndex()]; }

    /*
     * Move a piece on the board, but do not perform validation.
     * return the removed location
     */
    public int update(Move m) {
        boolean standardMove = true;
        int removed;
        Piece removedPiece;

        // remove the piece making the move from the board
        int fromBoardIndex = this.getBoardIndex(m.getFrom(), m.getPiece().getColor());
        clearByBoard(m.getPiece(), fromBoardIndex, m.getFrom()); // clear

        // clear the destination location
        removed = m.getTo();
        removedPiece = get(m.getTo());
        if(removedPiece != Piece.EMPTY) {
            clearByBoard(removedPiece, this.getBoardIndex(m.getTo(), removedPiece.getColor()), removed);
            // this.clearLocation(m.getPiece(), m.getTo());  // take the destination piece off the board if it exists.  It may be on any bitboard
        }

        // if promotion
        if(m.isPromoting()) {
            setByBoard(m.getPromotionPiece(), m.getTo()); // set promoted piece
            standardMove = false;
        }

        if(m.isEnPassant()) {
            int target = m.getEnPassantTarget();
            // TODO: I don't think this logic is right.  removed, removedPiece, and clearbyboard seem not needed in the use case I'm looking at.
            removed = target;
            removedPiece = get(target);
            clearByBoard(removedPiece, removedPiece.getIndex(), removed);// clear en passant target
            setByBoard(m.getPiece(), m.getTo()); // set new pawn location
            standardMove = false;
        }

        // remove the piece that created the en passant scenario.
        if(m.isEnPassantCapture(getEnPassantTarget())) {
            int target = m.getTo();

            int sourceFile, destFile;
            sourceFile = Board.file(m.getFrom());
            destFile = Board.file(target);

            // assert(sourceFile != destFile);
            if(sourceFile < destFile)
                removed = m.getFrom() + 1;
            else if(sourceFile > destFile)
                removed = m.getFrom() - 1;

            removedPiece = get(removed);
            this.clearLocation(removedPiece, removed);  // clear en passant target

            // boardIndex doesn't change (pawn to pawn)
            setByBoard(m.getPiece(), m.getTo()); // set new pawn location
            standardMove = false;
        }

        // if castling - king already removed
        if(m.isCastling()) {
            setByBoard(m.getPiece(), m.getTo()); // set king location

            Piece rook;

            if(m.getSecondaryFrom() == CastlingHelper.WHITE_QUEEN_SIDE_INITIAL_ROOK_LOCATION ||
                m.getSecondaryFrom() == CastlingHelper.WHITE_KING_SIDE_INITIAL_ROOK_LOCATION)
                rook = Piece.WHITE_ROOK;
            else
                rook = Piece.BLACK_ROOK;

            clearByBoard(rook, rook.getIndex(), m.getSecondaryFrom()); // clear rook location
            setByBoard(rook, m.getSecondaryTo()); // set rook location

            standardMove = false;
        }

        if(standardMove) {
            setByBoard(m.getPiece(), m.getTo()); // set
        }

        if(removedPiece != Piece.EMPTY)
            m.setCapturePiece(removedPiece);

        return removed;
    }

    public long getOccupied() {
        return this.occupiedBoard;
    }

    public void calculateOccupied() {
        long usedBoard = 0L;

        for (long board : boards) {
            usedBoard |= board;
        }

        this.occupiedBoard = usedBoard;
    }

    public boolean hasBlackKingOnly() {
        return getBlackWithoutKing() == 0;
    }

    private boolean blackHasOnlyOneMinorPiece() {
        int knights = Long.bitCount(getKnights(PlayerColor.BLACK));
        int bishops = Long.bitCount(getBishops(PlayerColor.BLACK));

        return
            (this.boards[Piece.BLACK_PAWN.getIndex()] == 0) &&
                (this.boards[Piece.BLACK_ROOK.getIndex()] == 0) &&
                (this.boards[Piece.BLACK_QUEEN.getIndex()] == 0) &&
                (knights + bishops == 1);
    }

    public boolean blackHasOnlyTwoKnights() {
        int knights = Long.bitCount(getKnights(PlayerColor.BLACK));

        return
            (this.boards[Piece.BLACK_PAWN.getIndex()] == 0) &&
            (this.boards[Piece.BLACK_BISHOP.getIndex()] == 0) &&
                (this.boards[Piece.BLACK_ROOK.getIndex()] == 0) &&
                (this.boards[Piece.BLACK_QUEEN.getIndex()] == 0) &&
                (knights == 2);
    }

    public boolean blackHasAllOriginalPieces() {
        return Long.bitCount(getPawns(PlayerColor.BLACK)) == INITIAL_PAWN_COUNT &&
            Long.bitCount(getRooks(PlayerColor.BLACK)) == 2 &&
            Long.bitCount(getKnights(PlayerColor.BLACK)) == 2 &&
            Long.bitCount(getBishops(PlayerColor.BLACK)) == 2 &&
            Long.bitCount(getQueens(PlayerColor.BLACK)) == 1;
    }

    public boolean hasWhiteKingOnly() {
        return getWhiteWithoutKing() == 0;
    }

    public boolean whiteHasOnlyOneMinorPiece() {
        int knights = Long.bitCount(getKnights(PlayerColor.WHITE));
        int bishops = Long.bitCount(getBishops(PlayerColor.WHITE));

        return
            (this.boards[Piece.WHITE_PAWN.getIndex()] == 0) &&
            (this.boards[Piece.WHITE_ROOK.getIndex()] == 0) &&
            (this.boards[Piece.WHITE_QUEEN.getIndex()] == 0) &&
            (knights + bishops == 1);
    }

    public boolean whiteHasAllOriginalPieces() {
        return Long.bitCount(getPawns(PlayerColor.WHITE)) == INITIAL_PAWN_COUNT &&
            Long.bitCount(getRooks(PlayerColor.WHITE)) == 2 &&
            Long.bitCount(getKnights(PlayerColor.WHITE)) == 2 &&
            Long.bitCount(getBishops(PlayerColor.WHITE)) == 2 &&
            Long.bitCount(getQueens(PlayerColor.WHITE)) == 1;
    }

    public boolean whiteHasOnlyTwoKnights() {
        int knights = Long.bitCount(getKnights(PlayerColor.WHITE));

        return
            (this.boards[Piece.WHITE_PAWN.getIndex()] == 0) &&
                (this.boards[Piece.WHITE_BISHOP.getIndex()] == 0) &&
                (this.boards[Piece.WHITE_ROOK.getIndex()] == 0) &&
                (this.boards[Piece.WHITE_QUEEN.getIndex()] == 0) &&
                (knights == 2);
    }

    // ------------------------ Get Pieces methods -------------------------------
    public long getPieceLocations(Piece p) {
        return this.boards[p.getIndex()];
    }

    public long getPawns(PlayerColor playerColor) {
        return playerColor == PlayerColor.WHITE ? this.boards[Piece.WHITE_PAWN.getIndex()] : this.boards[Piece.BLACK_PAWN.getIndex()];
    }

    public long getRooks(PlayerColor playerColor) {
        return playerColor == PlayerColor.WHITE ? this.boards[Piece.WHITE_ROOK.getIndex()] : this.boards[Piece.BLACK_ROOK.getIndex()];
    }

    public long getKnights(PlayerColor playerColor) {
        return playerColor == PlayerColor.WHITE ? this.boards[Piece.WHITE_KNIGHT.getIndex()] : this.boards[Piece.BLACK_KNIGHT.getIndex()];
    }

    public long getBishops(PlayerColor playerColor) {
        return playerColor == PlayerColor.WHITE ? this.boards[Piece.WHITE_BISHOP.getIndex()] : this.boards[Piece.BLACK_BISHOP.getIndex()];
    }

    public long getQueens(PlayerColor playerColor) {
        return playerColor == PlayerColor.WHITE ? this.boards[Piece.WHITE_QUEEN.getIndex()] : this.boards[Piece.BLACK_QUEEN.getIndex()];
    }

    public long getKings(PlayerColor playerColor) {
        return playerColor == PlayerColor.WHITE ? this.boards[Piece.WHITE_KING.getIndex()] : this.boards[Piece.BLACK_KING.getIndex()];
    }

    public int[] getPawnLocations(PlayerColor playerColor) {
        return getPieceLocationsAsArray(Piece.WHITE_PAWN, Piece.BLACK_PAWN, playerColor);
    }

    public int[] getRookLocations(PlayerColor playerColor) {
        return getPieceLocationsAsArray(Piece.WHITE_ROOK, Piece.BLACK_ROOK, playerColor);
    }

	public int[] getKnightLocations(PlayerColor playerColor) {
        return getPieceLocationsAsArray(Piece.WHITE_KNIGHT, Piece.BLACK_KNIGHT, playerColor);
	}

	public int[] getBishopLocations(PlayerColor playerColor) {
        return getPieceLocationsAsArray(Piece.WHITE_BISHOP, Piece.BLACK_BISHOP, playerColor);
	}

	public int[] getQueenLocations(PlayerColor playerColor) {
        return getPieceLocationsAsArray(Piece.WHITE_QUEEN, Piece.BLACK_QUEEN, playerColor);
	}

	public int[] getKingLocations(PlayerColor playerColor) {
        return getPieceLocationsAsArray(Piece.WHITE_KING, Piece.BLACK_KING, playerColor);
	}

    public int getKingLocation(PlayerColor color) {
        int index = (color == PlayerColor.WHITE) ? Piece.WHITE_KING.getIndex() : Piece.BLACK_KING.getIndex();
        if(this.boards[index] == 0) // the king has been removed from the board.  This can happen when looking for check
            return -1;
        return PieceMoves.bitscanForward(this.boards[index]);
    }

    public int[] getPieceLocationsAsArray(Piece one, Piece two, PlayerColor activePlayerColor) {
        return Board.bitboardToArray(getPieceLocations(activePlayerColor == PlayerColor.WHITE ? one : two ));
	}

    public boolean hasInsufficientMaterials(boolean isOutOfTime) {
        // logic assumes there is always one black and white king.
        // King vs king
        if(hasBlackKingOnly() && hasWhiteKingOnly())
            return true;

        // King + minor piece (knight of bishop) vs king
        if((hasWhiteKingOnly() && blackHasOnlyOneMinorPiece()) ||
            (hasBlackKingOnly() && whiteHasOnlyOneMinorPiece()))
            return true;

        // King + minor piece vs king + minor piece
        if(blackHasOnlyOneMinorPiece() && whiteHasOnlyOneMinorPiece())
            return true;

        // King + two knights vs king
        if((hasBlackKingOnly() && whiteHasOnlyTwoKnights()) ||
            (hasWhiteKingOnly() && blackHasOnlyTwoKnights()))
            return true;

        // Lone king vs all the pieces & time runs out
        return isOutOfTime &&
            ((hasBlackKingOnly() && whiteHasAllOriginalPieces()) ||
                (hasWhiteKingOnly() && blackHasAllOriginalPieces()));
    }

    // ------------------------ Caching methods -------------------------------
    public void populatePieceCache() {
        clearPieceCache();

        for(int i = 0; i < this.boards.length; i++) {
            int[] locations = Board.bitboardToArray(this.boards[i]);
            Piece p = Piece.getPieceByIndex(i);

            for (int location : locations) {
                pieceCache[location] = p;
            }
        }
    }

    private void clearPieceCache() {
        Arrays.fill(pieceCache, Piece.EMPTY);
    }

    public void calculateAllCacheBoards() {
        calculateWhiteBoardWithoutKing();
        calculateWhiteBoard();
        calculateBlackBoardWithoutKing();
        calculateBlackBoard();
        calculateOccupied();
    }

    public Piece[] getPieceCache() {
        return pieceCache;
    }

    public long getWhite() {
        return this.whiteBoard;
    }

    public long getWhiteWithoutKing() {
        return this.whiteBoardWithoutKing;
    }

    public void calculateWhiteBoard() {
        this.whiteBoard = this.whiteBoardWithoutKing |
            this.boards[Piece.WHITE_KING.getIndex()];
    }

    public void calculateWhiteBoardWithoutKing() {
        this.whiteBoardWithoutKing = this.boards[Piece.WHITE_PAWN.getIndex()] |
            this.boards[Piece.WHITE_KNIGHT.getIndex()] |
            this.boards[Piece.WHITE_BISHOP.getIndex()] |
            this.boards[Piece.WHITE_ROOK.getIndex()] |
            this.boards[Piece.WHITE_QUEEN.getIndex()];
    }

    public long getBlack() {
        return this.blackBoard;
    }

    private void calculateBlackBoard() {
        this.blackBoard = this.blackBoardWithoutKing |
            this.boards[Piece.BLACK_KING.getIndex()];
    }

    public long getBlackWithoutKing() {
        return this.blackBoardWithoutKing;
    }

    private void calculateBlackBoardWithoutKing() {
        this.blackBoardWithoutKing = this.boards[Piece.BLACK_PAWN.getIndex()] |
            this.boards[Piece.BLACK_KNIGHT.getIndex()] |
            this.boards[Piece.BLACK_BISHOP.getIndex()] |
            this.boards[Piece.BLACK_ROOK.getIndex()] |
            this.boards[Piece.BLACK_QUEEN.getIndex()];
    }

    // ------------------------ Castling Rights -------------------------------
    public boolean canCastlingWhiteKingSide()  { return (castlingRights & CastlingHelper.CASTLING_WHITE_KING_SIDE) != 0; }
    public boolean canCastlingBlackKingSide()  { return (castlingRights & CastlingHelper.CASTLING_BLACK_KING_SIDE) != 0; }
    public boolean canCastlingWhiteQueenSide() { return (castlingRights & CastlingHelper.CASTLING_WHITE_QUEEN_SIDE) != 0; }
    public boolean canCastlingBlackQueenSide() { return (castlingRights & CastlingHelper.CASTLING_BLACK_QUEEN_SIDE) != 0; }

    public int getCastlingRights() {
        return this.castlingRights;
    }

    public String getCastlingRightsForFen() {
        if(castlingRights == 0) return CastlingHelper.NO_CASTLING_STRING;

        StringBuilder sb = new StringBuilder();

        if((castlingRights & CastlingHelper.CASTLING_WHITE_KING_SIDE ) != 0) sb.append(CastlingHelper.WHITE_KING_CHAR);
        if((castlingRights & CastlingHelper.CASTLING_WHITE_QUEEN_SIDE) != 0) sb.append(CastlingHelper.WHITE_QUEEN_CHAR);
        if((castlingRights & CastlingHelper.CASTLING_BLACK_KING_SIDE ) != 0) sb.append(CastlingHelper.BLACK_KING_CHAR);
        if((castlingRights & CastlingHelper.CASTLING_BLACK_QUEEN_SIDE) != 0) sb.append(CastlingHelper.BLACK_QUEEN_CHAR);

        return sb.toString();
    }

    public void setDefaultCastlingRights() {
        assert castlingRights == 0; // this method should only be called Board constructor.

        castlingRights =
            CastlingHelper.CASTLING_WHITE_KING_SIDE |
                CastlingHelper.CASTLING_BLACK_KING_SIDE |
                CastlingHelper.CASTLING_WHITE_QUEEN_SIDE |
                CastlingHelper.CASTLING_BLACK_QUEEN_SIDE;
        zobristHasher.updateCastlingRights(castlingRights);
    }

    public void setCastlingRightsFromFen(String fen) {
        assert castlingRights == 0; // this method should only be called from the Board(fen) constructor.

        if(fen.indexOf(CastlingHelper.WHITE_KING_CHAR) >= 0)  { castlingRights |= CastlingHelper.CASTLING_WHITE_KING_SIDE ; }
        if(fen.indexOf(CastlingHelper.WHITE_QUEEN_CHAR) >= 0) { castlingRights |= CastlingHelper.CASTLING_WHITE_QUEEN_SIDE; }
        if(fen.indexOf(CastlingHelper.BLACK_KING_CHAR) >= 0)  { castlingRights |= CastlingHelper.CASTLING_BLACK_KING_SIDE ; }
        if(fen.indexOf(CastlingHelper.BLACK_QUEEN_CHAR) >= 0) { castlingRights |= CastlingHelper.CASTLING_BLACK_QUEEN_SIDE; }

        zobristHasher.updateCastlingRights(castlingRights);
    }

    /** Restore castling rights without Zobrist work; the caller restores the key wholesale. */
    void restoreCastlingRights(int rights) {
        castlingRights = rights;
    }

    /** Restore the en passant target without Zobrist work; the caller restores the key wholesale. */
    void restoreEnPassantTarget(int target) {
        enPassantTarget = target;
    }

    public void setCastlingRights(int rights) {
        zobristHasher.updateCastlingRights(castlingRights);  // remove the current rights
        castlingRights = rights;
        zobristHasher.updateCastlingRights(castlingRights);  // add the new rights
    }

    public void clearCastlingWhiteKingSide()  { clearCastlingRights(CastlingHelper.CASTLING_WHITE_KING_SIDE ); }
    public void clearCastlingBlackKingSide()  { clearCastlingRights(CastlingHelper.CASTLING_BLACK_KING_SIDE ); }
    public void clearCastlingWhiteQueenSide() { clearCastlingRights(CastlingHelper.CASTLING_WHITE_QUEEN_SIDE); }
    public void clearCastlingBlackQueenSide() { clearCastlingRights(CastlingHelper.CASTLING_BLACK_QUEEN_SIDE); }
    public void clearCastlingWhite()          { clearCastlingRights(CastlingHelper.CASTLING_WHITE_KING_SIDE); clearCastlingRights(CastlingHelper.CASTLING_WHITE_QUEEN_SIDE); }
    public void clearCastlingBlack()          { clearCastlingRights(CastlingHelper.CASTLING_BLACK_KING_SIDE); clearCastlingRights(CastlingHelper.CASTLING_BLACK_QUEEN_SIDE); }


    private void clearCastlingRights(int value) {
        zobristHasher.updateCastlingRights(castlingRights);  // remove the current rights
        castlingRights &= ~value;
        zobristHasher.updateCastlingRights(castlingRights);  // add the new rights
    }

    // --------------------------- piece moves and attacks ---------------------------
    public boolean locationUnderAttack(PlayerColor color, int location) {
        // Queens join the rook and bishop checks, so each slider attack set is computed once.
        long occupied = getOccupied();
        long queens = getQueens(color);
        if((StraightLineMoves.getRookAttacks(location, occupied) & (getRooks(color) | queens)) != 0) return true;  // can the opposing player capture the king with their rooks?
        if((StraightLineMoves.getBishopAttacks(location, occupied) & (getBishops(color) | queens)) != 0) return true;

        if((pawnCaptures(color.otherColor(), location) & getPawns(color)) != 0) return true;
        if((knightCaptures(location) & getKnights(color)) != 0) return true;
        return (kingCaptures(location) & getKings(color)) != 0;
    }

    /*
     * Pieces of the given colour that attack a square, with sliders blocked by the given occupancy
     * (which may differ from the board's, e.g. with the moving king lifted off).
     */
    public long attackersTo(int location, PlayerColor color, long occupancy) {
        long queens = getQueens(color);
        return (StraightLineMoves.getRookAttacks(location, occupancy) & (getRooks(color) | queens))
            | (StraightLineMoves.getBishopAttacks(location, occupancy) & (getBishops(color) | queens))
            | (pawnCaptures(color.otherColor(), location) & getPawns(color))
            | (knightCaptures(location) & getKnights(color))
            | (kingCaptures(location) & getKings(color));
    }


    public void pawnMoves(MoveList<Move> playerMoves, PlayerColor activePlayerColor) {
        if(activePlayerColor == PlayerColor.WHITE) {
            whitePawnMoves(playerMoves);
        } else {
            blackPawnMoves(playerMoves);
        }
    }

    private void blackPawnMoves(MoveList<Move> playerMoves) {
        long oneStep;
        oneStep = blackPawnOneStep(playerMoves);
        blackTwoStepsForward(playerMoves, oneStep);
        blackPawnAttacks(playerMoves);
    }

    private void whitePawnMoves(MoveList<Move> playerMoves) {
        long oneStep;
        oneStep = whitePawnOneStep(playerMoves);
        whiteTwoStepsForward(playerMoves, oneStep);
        whitePawnAttacks(playerMoves);
    }

    private void whiteTwoStepsForward(MoveList<Move> playerMoves, long oneStep) {
        long twoStep = ((oneStep & Board.RANK_3) << RANK_STEP) & ~getOccupied();
        int diff = -DOUBLE_RANK_STEP;

        for (long targets = twoStep; targets != 0; targets &= targets - 1) {
            int dest = Long.numberOfTrailingZeros(targets);
            Move m = new Move(Piece.WHITE_PAWN, dest + diff, dest, Move.NON_CAPTURE);
            long enPassantMask = ((1L << (dest + 1)) | (1L << (dest - 1))) & getBlack();

            enPassantMask &= Board.RANK_4;

            if(enPassantMask != 0) {
                m.setEnPassant(dest - RANK_STEP);
            }

            playerMoves.add(m);
        }
    }

    private void blackTwoStepsForward(MoveList<Move> playerMoves, long oneStep) {
        long twoStep = ((oneStep & Board.RANK_6) >> RANK_STEP) & ~getOccupied();
        int diff = DOUBLE_RANK_STEP;

        for (long targets = twoStep; targets != 0; targets &= targets - 1) {
            int dest = Long.numberOfTrailingZeros(targets);
            Move m = new Move(Piece.BLACK_PAWN, dest + diff, dest, Move.NON_CAPTURE);
            long enPassantMask = ((1L << (dest + 1)) | (1L << (dest - 1))) & getWhite();

            enPassantMask &= Board.RANK_5;

            if(enPassantMask != 0) {
                m.setEnPassant(dest + RANK_STEP);
            }

            playerMoves.add(m);
        }
    }

    private long whitePawnOneStep(MoveList<Move> playerMoves) {
        long oneStep = (getWhitePawnBoard() << RANK_STEP) & ~getOccupied();
        int diff = -RANK_STEP;
        Piece piece = Piece.WHITE_PAWN;

        // promotions
        long promotions = oneStep & Board.RANK_8;
        oneStep &= ~Board.RANK_8;

        for (long targets = oneStep; targets != 0; targets &= targets - 1) {
            int dest = Long.numberOfTrailingZeros(targets);
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE));
        }

        for (long targets = promotions; targets != 0; targets &= targets - 1) {
            int dest = Long.numberOfTrailingZeros(targets);
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE, Piece.WHITE_QUEEN));
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE, Piece.WHITE_BISHOP));
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE, Piece.WHITE_KNIGHT));
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE, Piece.WHITE_ROOK));
        }

        return oneStep;
    }

    private long blackPawnOneStep(MoveList<Move> playerMoves) {
        long oneStep = (getBlackPawnBoard() >> RANK_STEP) & ~getOccupied();
        int diff = RANK_STEP;
        Piece piece = Piece.BLACK_PAWN;

        // promotions
        long promotions = oneStep & Board.RANK_1;
        oneStep &= ~Board.RANK_1;

        for (long targets = oneStep; targets != 0; targets &= targets - 1) {
            int dest = Long.numberOfTrailingZeros(targets);
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE));
        }

        for (long targets = promotions; targets != 0; targets &= targets - 1) {
            int dest = Long.numberOfTrailingZeros(targets);
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE, Piece.BLACK_QUEEN));
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE, Piece.BLACK_BISHOP));
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE, Piece.BLACK_KNIGHT));
            playerMoves.add(new Move(piece, dest + diff, dest, Move.NON_CAPTURE, Piece.BLACK_ROOK));
        }
        return oneStep;
    }

    private void blackPawnAttacks(MoveList<Move> playerMoves) {
        int attackCount;
        long attackBoard;
        long pawns = getBlackPawnBoard();
        long opponentBoard = getWhite();
        boolean hasEnPassantTarget = hasEnPassantTargetFor(PlayerColor.BLACK);
        Piece piece = Piece.BLACK_PAWN;

        for (long pieces = pawns; pieces != 0; pieces &= pieces - 1) {
            int i = Long.numberOfTrailingZeros(pieces);
            // capture
            attackBoard = PawnMoves.PAWN_ATTACKS[1][i];

            if(hasEnPassantTarget) {
                attackBoard &= (opponentBoard | (1L << getEnPassantTarget()));
            } else {
                attackBoard &= opponentBoard;
            }

            attackCount = PieceMoves.popCount(attackBoard);

            for(int j = 0; j < attackCount; j++) {
                int bitPos = Long.numberOfTrailingZeros(attackBoard);

                if((attackBoard & Board.RANK_1) != 0) {  // promoting
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE, Piece.BLACK_QUEEN));
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE, Piece.BLACK_BISHOP));
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE, Piece.BLACK_KNIGHT));
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE, Piece.BLACK_ROOK));
                } else {
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE));
                }

                attackBoard &= (attackBoard - 1L);  // remove the bit
            }
        }
    }

    private void whitePawnAttacks(MoveList<Move> playerMoves) {
        int attackCount;
        long attackBoard;
        long pawns = getWhitePawnBoard();
        long opponentBoard = getBlack();
        boolean hasEnPassantTarget = hasEnPassantTargetFor(PlayerColor.WHITE);
        Piece piece = Piece.WHITE_PAWN;
        for (long pieces = pawns; pieces != 0; pieces &= pieces - 1) {
            int i = Long.numberOfTrailingZeros(pieces);
            // capture
            attackBoard = PawnMoves.PAWN_ATTACKS[0][i];

            if(hasEnPassantTarget) {
                attackBoard &= (opponentBoard | (1L << getEnPassantTarget()));
            } else {
                attackBoard &= opponentBoard;
            }

            attackCount = PieceMoves.popCount(attackBoard);

            for(int j = 0; j < attackCount; j++) {
                int bitPos = Long.numberOfTrailingZeros(attackBoard);

                if((attackBoard & Board.RANK_8) != 0) {  // promoting
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE, Piece.WHITE_QUEEN));
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE, Piece.WHITE_BISHOP));
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE, Piece.WHITE_KNIGHT));
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE, Piece.WHITE_ROOK));
                } else {
                    playerMoves.add(new Move(piece, i, bitPos, Move.CAPTURE));
                }

                attackBoard &= (attackBoard - 1L);  // remove the bit
            }
        }
    }

    //   8/K1b5/1k5p/7P/8/8/8/8 b - - 0 1
    //   K7/2b5/1k5p/7P/8/8/8/8 w - -

    public void kingMoves(MoveList<Move> playerMoves, PlayerColor activePlayerColor) {
        int kingLocation = getKingLocation(activePlayerColor);
        KingMoves rawMoves = new KingMoves(this, kingLocation);
        Piece king = get(kingLocation);
        Move m;

        // King: non capture
        for (long targets = rawMoves.getNonCaptureMoves(); targets != 0; targets &= targets - 1) {
            int dest = Long.numberOfTrailingZeros(targets);
            m = new Move(king, kingLocation, dest, Move.NON_CAPTURE);
            addCastling(m);
            playerMoves.add(m);
        }

        // King: capture
        for (long targets = rawMoves.getCaptureMoves(); targets != 0; targets &= targets - 1) {
            int dest = Long.numberOfTrailingZeros(targets);
            playerMoves.add(new Move(king, kingLocation, dest, Move.CAPTURE));
        }
    }
    private void addCastling(Move m) {
        int from = m.getFrom();
        int to = m.getTo();

        // white king side
        if(from == CastlingHelper.WHITE_INITIAL_KING_LOCATION &&
            to == CastlingHelper.WHITE_KING_SIDE_CASTLING_KING_LOCATION &&
            canCastlingWhiteKingSide()) {
            m.setCastling(
                CastlingHelper.WHITE_KING_SIDE_INITIAL_ROOK_LOCATION,
                CastlingHelper.WHITE_KING_SIDE_CASTLING_ROOK_LOCATION);
        } else if(from == CastlingHelper.WHITE_INITIAL_KING_LOCATION &&
            to == CastlingHelper.WHITE_QUEEN_SIDE_CASTLING_KING_LOCATION &&
            canCastlingWhiteQueenSide()) {
            m.setCastling(
                CastlingHelper.WHITE_QUEEN_SIDE_INITIAL_ROOK_LOCATION,
                CastlingHelper.WHITE_QUEEN_SIDE_CASTLING_ROOK_LOCATION);
        } else if(from == CastlingHelper.BLACK_INITIAL_KING_LOCATION &&
            to == CastlingHelper.BLACK_KING_SIDE_CASTLING_KING_LOCATION &&
            canCastlingBlackKingSide()) {
            m.setCastling(
                CastlingHelper.BLACK_KING_SIDE_INITIAL_ROOK_LOCATION,
                CastlingHelper.BLACK_KING_SIDE_CASTLING_ROOK_LOCATION);
        } else if(from == CastlingHelper.BLACK_INITIAL_KING_LOCATION &&
            to == CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_KING_LOCATION &&
            canCastlingBlackQueenSide()) {
            m.setCastling(
                CastlingHelper.BLACK_QUEEN_SIDE_INITIAL_ROOK_LOCATION,
                CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_ROOK_LOCATION);
        }
    }

    public void queenMoves(MoveList<Move> playerMoves, PlayerColor activePlayerColor) {
        for (long pieces = getQueens(activePlayerColor); pieces != 0; pieces &= pieces - 1) {
            int i = Long.numberOfTrailingZeros(pieces);
            QueenMoves rawMoves = new QueenMoves(this, i);
            Piece piece = get(i);

            // Queen: non capture
            for (long targets = rawMoves.getNonCaptureMoves(); targets != 0; targets &= targets - 1) {
                int dest = Long.numberOfTrailingZeros(targets);
                playerMoves.add(new Move(piece, i, dest, Move.NON_CAPTURE));
            }

            // Queen: capture
            for (long targets = rawMoves.getCaptureMoves(); targets != 0; targets &= targets - 1) {
                int dest = Long.numberOfTrailingZeros(targets);
                playerMoves.add(new Move(piece, i, dest, Move.CAPTURE));
            }
        }
    }

    public void bishopMoves(MoveList<Move> playerMoves, PlayerColor activePlayerColor) {
        for (long pieces = getBishops(activePlayerColor); pieces != 0; pieces &= pieces - 1) {
            int i = Long.numberOfTrailingZeros(pieces);
            BishopMoves rawMoves = new BishopMoves(this, i);
            Piece piece = get(i);

            // Bishop: non capture
            for (long targets = rawMoves.getNonCaptureMoves(); targets != 0; targets &= targets - 1) {
                int dest = Long.numberOfTrailingZeros(targets);
                playerMoves.add(new Move(piece, i, dest, Move.NON_CAPTURE));
            }

            // Bishop: capture
            for (long targets = rawMoves.getCaptureMoves(); targets != 0; targets &= targets - 1) {
                int dest = Long.numberOfTrailingZeros(targets);
                playerMoves.add(new Move(piece, i, dest, Move.CAPTURE));
            }
        }
    }

    public void knightMoves(MoveList<Move> playerMoves, PlayerColor activePlayerColor) {
        for (long pieces = getKnights(activePlayerColor); pieces != 0; pieces &= pieces - 1) {
            int i = Long.numberOfTrailingZeros(pieces);
            KnightMoves rawMoves = new KnightMoves(this, i);
            Piece piece = get(i);

            // Knight: non capture
            for (long targets = rawMoves.getNonCaptureMoves(); targets != 0; targets &= targets - 1) {
                int dest = Long.numberOfTrailingZeros(targets);
                playerMoves.add(new Move(piece, i, dest, Move.NON_CAPTURE));
            }

            // Knight: capture
            for (long targets = rawMoves.getCaptureMoves(); targets != 0; targets &= targets - 1) {
                int dest = Long.numberOfTrailingZeros(targets);
                playerMoves.add(new Move(piece, i, dest, Move.CAPTURE));
            }
        }
    }

    public void rookMoves(MoveList<Move> playerMoves, PlayerColor activePlayerColor) {
        for (long pieces = getRooks(activePlayerColor); pieces != 0; pieces &= pieces - 1) {
            int i = Long.numberOfTrailingZeros(pieces);
            RookMoves rawMoves = new RookMoves(this, i);
            Piece piece = get(i);

            // Rook: non capture
            for (long targets = rawMoves.getNonCaptureMoves(); targets != 0; targets &= targets - 1) {
                int dest = Long.numberOfTrailingZeros(targets);
                playerMoves.add(new Move(piece, i, dest, Move.NON_CAPTURE));
            }

            // Rook: capture
            for (long targets = rawMoves.getCaptureMoves(); targets != 0; targets &= targets - 1) {
                int dest = Long.numberOfTrailingZeros(targets);
                playerMoves.add(new Move(piece, i, dest, Move.CAPTURE));
            }
        }
    }

    /**
     * Pseudo-legal captures, en passant captures and promotions for a colour: the subset of the
     * pseudo-legal moves that quiescence searches, in the same relative order the full generators
     * produce them (rook, knight, bishop, queen, king, pawn), so move ordering ties break the same way.
     */
    public void tacticalMoves(MoveList<Move> playerMoves, PlayerColor color) {
        long occupied = getOccupied();
        long opponent = color == PlayerColor.WHITE ? getBlack() : getWhite();
        long queens = getQueens(color);

        long pieces = getRooks(color);
        while (pieces != 0) {
            int from = Long.numberOfTrailingZeros(pieces);
            addCaptures(playerMoves, from, StraightLineMoves.getRookAttacks(from, occupied) & occupied & opponent);
            pieces &= pieces - 1;
        }
        pieces = getKnights(color);
        while (pieces != 0) {
            int from = Long.numberOfTrailingZeros(pieces);
            addCaptures(playerMoves, from, KnightMoves.KNIGHT_MOVES[from] & opponent);
            pieces &= pieces - 1;
        }
        pieces = getBishops(color);
        while (pieces != 0) {
            int from = Long.numberOfTrailingZeros(pieces);
            addCaptures(playerMoves, from, StraightLineMoves.getBishopAttacks(from, occupied) & occupied & opponent);
            pieces &= pieces - 1;
        }
        pieces = queens;
        while (pieces != 0) {
            int from = Long.numberOfTrailingZeros(pieces);
            long attacks = StraightLineMoves.getBishopAttacks(from, occupied) | StraightLineMoves.getRookAttacks(from, occupied);
            addCaptures(playerMoves, from, attacks & occupied & opponent);
            pieces &= pieces - 1;
        }
        int king = getKingLocation(color);
        if (king >= 0)
            addCaptures(playerMoves, king, KingMoves.KING_MOVES[king] & opponent);

        if (color == PlayerColor.WHITE) {
            addPushPromotions(playerMoves, (getWhitePawnBoard() << RANK_STEP) & ~occupied & Board.RANK_8, -RANK_STEP,
                Piece.WHITE_PAWN, Piece.WHITE_QUEEN, Piece.WHITE_BISHOP, Piece.WHITE_KNIGHT, Piece.WHITE_ROOK);
            whitePawnAttacks(playerMoves);
        } else {
            addPushPromotions(playerMoves, (getBlackPawnBoard() >> RANK_STEP) & ~occupied & Board.RANK_1, RANK_STEP,
                Piece.BLACK_PAWN, Piece.BLACK_QUEEN, Piece.BLACK_BISHOP, Piece.BLACK_KNIGHT, Piece.BLACK_ROOK);
            blackPawnAttacks(playerMoves);
        }
    }

    private void addCaptures(MoveList<Move> playerMoves, int from, long targets) {
        Piece piece = get(from);
        while (targets != 0) {
            playerMoves.add(new Move(piece, from, Long.numberOfTrailingZeros(targets), Move.CAPTURE));
            targets &= targets - 1;
        }
    }

    // Same order as white/blackPawnOneStep: queen, bishop, knight, rook.
    private static void addPushPromotions(MoveList<Move> playerMoves, long destinations, int diff, Piece pawn,
                                          Piece queen, Piece bishop, Piece knight, Piece rook) {
        while (destinations != 0) {
            int dest = Long.numberOfTrailingZeros(destinations);
            playerMoves.add(new Move(pawn, dest + diff, dest, Move.NON_CAPTURE, queen));
            playerMoves.add(new Move(pawn, dest + diff, dest, Move.NON_CAPTURE, bishop));
            playerMoves.add(new Move(pawn, dest + diff, dest, Move.NON_CAPTURE, knight));
            playerMoves.add(new Move(pawn, dest + diff, dest, Move.NON_CAPTURE, rook));
            destinations &= destinations - 1;
        }
    }

    /**
     * The number of moves {@link #pseudoLegalMoves}-style generation produces for a colour, without
     * building them: equal to rook+knight+bishop+queen+king+pawn moves added to a list. Promotions
     * count four. Matches the generators exactly, so it can stand in for them in the evaluator.
     */
    public int pseudoLegalMoveCount(PlayerColor color) {
        boolean white = color == PlayerColor.WHITE;
        long occupied = getOccupied();
        long empty = ~occupied;
        long opponent = white ? getBlack() : getWhite();
        int count = 0;

        long pieces = getKnights(color);
        while (pieces != 0) {
            long attacks = KnightMoves.KNIGHT_MOVES[Long.numberOfTrailingZeros(pieces)];
            count += Long.bitCount(attacks & empty) + Long.bitCount(attacks & opponent);
            pieces &= pieces - 1;
        }

        long queens = getQueens(color);
        pieces = getRooks(color) | queens;
        while (pieces != 0) {
            long attacks = StraightLineMoves.getRookAttacks(Long.numberOfTrailingZeros(pieces), occupied);
            count += Long.bitCount(attacks & empty) + Long.bitCount(attacks & occupied & opponent);
            pieces &= pieces - 1;
        }

        pieces = getBishops(color) | queens;
        while (pieces != 0) {
            long attacks = StraightLineMoves.getBishopAttacks(Long.numberOfTrailingZeros(pieces), occupied);
            count += Long.bitCount(attacks & empty) + Long.bitCount(attacks & occupied & opponent);
            pieces &= pieces - 1;
        }

        int king = getKingLocation(color);
        if (king >= 0) {
            long kingMoves = KingMoves.KING_MOVES[king];
            count += Long.bitCount((kingMoves & empty) | KingMoves.castlingTargets(this, white))
                + Long.bitCount(kingMoves & opponent);
        }

        long targets = hasEnPassantTargetFor(color) ? opponent | (1L << getEnPassantTarget()) : opponent;
        long pawns = getPawns(color);
        long oneStep, twoStep, left, right, lastRank;
        if (white) {
            oneStep = (pawns << RANK_STEP) & empty;
            twoStep = ((oneStep & ~Board.RANK_8 & Board.RANK_3) << RANK_STEP) & empty;
            left  = (pawns << ANTI_DIAGONAL_STEP) & ~Board.FILE_H & targets;
            right = (pawns << DIAGONAL_STEP) & ~Board.FILE_A & targets;
            lastRank = Board.RANK_8;
        } else {
            oneStep = (pawns >> RANK_STEP) & empty;      // signed shift, as blackPawnOneStep uses
            twoStep = ((oneStep & ~Board.RANK_1 & Board.RANK_6) >> RANK_STEP) & empty;
            left  = (pawns >>> DIAGONAL_STEP) & ~Board.FILE_H & targets;
            right = (pawns >>> ANTI_DIAGONAL_STEP) & ~Board.FILE_A & targets;
            lastRank = Board.RANK_1;
        }
        // Each diagonal separately: two pawns capturing onto one square are two moves.
        count += pawnMoveCount(oneStep, lastRank) + Long.bitCount(twoStep)
            + pawnMoveCount(left, lastRank) + pawnMoveCount(right, lastRank);

        return count;
    }

    /** A pawn reaching the last rank can promote to a queen, rook, bishop or knight. */
    private static final int PROMOTION_CHOICES = 4;

    private static int pawnMoveCount(long destinations, long lastRank) {
        return Long.bitCount(destinations & ~lastRank) + PROMOTION_CHOICES * Long.bitCount(destinations & lastRank);
    }

    private long pawnCaptures(PlayerColor color, int targetLocation) {
        return PawnMoves.PAWN_ATTACKS[color == PlayerColor.WHITE ? 0 : 1][targetLocation];
    }

    private long knightCaptures(int targetLocation) {
        return KnightMoves.KNIGHT_MOVES[targetLocation];
    }

    private long kingCaptures(int targetLocation) {
        return KingMoves.KING_MOVES[targetLocation];
    }


    // --------------------------- Visualization ---------------------------

    // implement a Forsyth-Edwards toString() method
    public String toFen() {
        StringBuilder f = new StringBuilder(TOFEN_CAPACITY);

        int rank = LAST_RANK;
        int location = LAST_RANK_START;
        int max;
        int n;
        Piece p;

        while (rank >= 0) {
            p = get(location);

            if (p == Piece.EMPTY) {
                max = FILES - file(location);
                n = this.nextPiece(location, max);
                f.append(n - location); // use a number to show how many spaces are left
            } else {
                f.append(p);
                n = location + 1;
            }

            location = n;

            if (file(location) == 0) {
                if (rank > 0) {
                    f.append(RANK_SEPARATOR);
                }
                rank--;
                location = rank * FILES;
            }
        }

        return f.toString();
    }
    // Note: this isn't called very often, so not worth optimizing

    protected int nextPiece(int location, int max) {
        int i = 1;

        while (location + i < SQUARES &&
            i < max &&
            this.get(location + i) == Piece.EMPTY)
            i++;

        return i + location;
    }

    // ------------------------ Zobrist Keys -------------------------------

    /**
     * Returns a Zobrist hash code value for this board. A Zobrist hashing assures the same position returns the same
     * hash value. It is calculated using the position of the pieces, the side to move, the castle rights and the en
     * passant target.
     *
     * @return a Zobrist hash value for this board
     * @see <a href="https://en.wikipedia.org/wiki/Zobrist_hashing">Zobrist hashing in Wikipedia</a>
     */
    public long getZobristKey() {
        return zobristHasher.getZobristKey();
    }

    public void updateZobristKeyFlipPlayer(PlayerColor c) {
        zobristHasher.updatePlayer(c);
    }

    // --------------------------- En Passant ---------------------------

    void setEnPassantTargetFromFen(String target) {
        if(PawnMoves.NO_EN_PASSANT.equals(target))
            clearEnPassantTarget();
        else
            setEnPassantTarget(FenString.squareToLocation(target));
    }

    void clearEnPassantTarget() {
        setEnPassantTarget(PawnMoves.NO_EN_PASSANT_VALUE);
    }

    void setEnPassantTarget(int target) {
        if(target == getEnPassantTarget())
            return;

        if(getEnPassantTarget() != PawnMoves.NO_EN_PASSANT_VALUE)
            zobristHasher.updateEnPassant(getEnPassantTarget());  // clear the current value if set

        enPassantTarget = target;
        if(enPassantTarget != PawnMoves.NO_EN_PASSANT_VALUE)
            zobristHasher.updateEnPassant(enPassantTarget); // add the new value
    }

    public String getEnPassantTargetAsFen() {
        if (enPassantTarget == PawnMoves.NO_EN_PASSANT_VALUE) {
            return "-";
        }

        return FenString.locationToSquare(enPassantTarget);
    }

    public int getEnPassantTarget() {
        return enPassantTarget;
    }

    public boolean hasEnPassantTarget() { return enPassantTarget != PawnMoves.NO_EN_PASSANT_VALUE; }

    /**
     * Whether the en passant square can be captured onto by the given colour: White captures onto the
     * sixth rank, Black onto the third. The other colour has no en passant capture, even if one of its
     * pawns attacks that square.
     */
    public boolean hasEnPassantTargetFor(PlayerColor color) {
        if (!hasEnPassantTarget()) return false;
        long target = 1L << enPassantTarget;
        return (target & (color == PlayerColor.WHITE ? Board.RANK_6 : Board.RANK_3)) != 0;
    }

    public long calculateFullZorbistKey(PlayerColor pc) {
        return zobristHasher.calculateFullZorbistKey(pc,this);
    }

    public void forceZobristKey(long previousZobristKey) {
        zobristHasher.forceKey(previousZobristKey);
    }
}
