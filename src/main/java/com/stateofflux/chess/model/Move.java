package com.stateofflux.chess.model;

import com.stateofflux.chess.model.pieces.PawnMoves;
import com.stateofflux.chess.model.pieces.Piece;

public class Move {

    // Packed long layout (see toLong): each field's width in bits, and its offset from bit 0.
    private static final int PIECE_BITS = 4;
    private static final int SQUARE_BITS = 6;
    private static final int EN_PASSANT_BITS = 7;  // must hold NO_EN_PASSANT_VALUE (64)
    private static final int CASTLING_BITS = 1;
    private static final int FROM_SHIFT = PIECE_BITS;
    private static final int TO_SHIFT = 12;
    private static final int SECONDARY_FROM_SHIFT = 20;
    private static final int SECONDARY_TO_SHIFT = 28;
    private static final int EN_PASSANT_SHIFT = 36;
    private static final int PROMOTION_SHIFT = 48;
    private static final int CAPTURE_SHIFT = PROMOTION_SHIFT + PIECE_BITS;
    private static final int CASTLING_SHIFT = 56;
    private static final long PIECE_MASK = (1L << PIECE_BITS) - 1;
    private static final long SQUARE_MASK = (1L << SQUARE_BITS) - 1;
    private static final long EN_PASSANT_MASK = (1L << EN_PASSANT_BITS) - 1;
    private static final long CASTLING_MASK = (1L << CASTLING_BITS) - 1;
    public static final boolean CAPTURE = true;
    public static final boolean NON_CAPTURE = false;
    // private static final int PROMOTION_FLAG = 2;

    private final Piece piece;
    private final int from;
    private final int to;
    private final boolean capture;
    private Piece capturePiece;

    private boolean castling;
    private int secondaryFrom;
    private int secondaryTo;
    private Piece promotionPiece;
    private int enPassantTarget;  // at the end of this move, it has the potential to create this en passant target (but not if it exposes check)

    public Move(Piece piece, String from, String to, boolean capture) {
        this(piece, FenString.squareToLocation(from), FenString.squareToLocation(to), capture);
    }

    public Move(Piece piece, int from, int to, boolean capture) {
        this(piece, from, to, capture, Piece.EMPTY);
    }

    public Move(Piece piece, int from, int to, boolean capture, Piece promotionPiece) {
        this.piece = piece;
        this.from = from;
        this.to = to;
        this.capture = capture;
        this.capturePiece = Piece.EMPTY;
        this.castling = false;
        this.secondaryFrom = 0;
        this.secondaryTo = 0;
        this.promotionPiece = promotionPiece;
        this.enPassantTarget = PawnMoves.NO_EN_PASSANT_VALUE;
    }

    /*
     *                                      offset
     * piece            - 0-12  -  4 bits -  0
     * from             - 0-63  -  8 bits -  4
     * to               - 0-63  -  8 bits - 12
     * secondary from   - 0-63  -  8 bits - 20
     * secondary to     - 0-63  -  8 bits - 28
     * enPassant target - 0-64  - 16 bits - 36
     * promotion piece  - 0-12  -  4 bits - 48
     * capture piece    - 0-12  -  4 bits - 52
     * castling         - 0-1   -  1 bit  - 56
     *                            -------
     *                            57 bits
     */
    public long toLong() {
        long hash = 0;

        hash |= this.getPiece().getIndex();
        hash |= ((long) this.getFrom()) << FROM_SHIFT;
        hash |= ((long) this.getTo()) << TO_SHIFT;
        hash |= ((long) this.getSecondaryFrom()) << SECONDARY_FROM_SHIFT;
        hash |= ((long) this.getSecondaryTo()) << SECONDARY_TO_SHIFT;
        hash |= ((long) this.getEnPassantTarget()) << EN_PASSANT_SHIFT;

        if(isPromoting())
            hash |= ((long) this.getPromotionPiece().getIndex()) << PROMOTION_SHIFT;
        else
            hash |= ((long) Piece.EMPTY.getIndex()) << PROMOTION_SHIFT;

        if(isCapture())
           hash |= ((long) this.getCapturePiece().getIndex()) << CAPTURE_SHIFT;
        else
            hash |= ((long) Piece.EMPTY.getIndex()) << CAPTURE_SHIFT;

        hash |= ((long) (this.isCastling() ? 1 : 0)) << CASTLING_SHIFT;

        return hash;
    }

    public static Move buildFrom(long hash) {
        Piece piece = Piece.getPieceByIndex((int) (hash & PIECE_MASK));
        int from = (int) ((hash >> FROM_SHIFT) & SQUARE_MASK);
        int to = (int) ((hash >> TO_SHIFT) & SQUARE_MASK);
        int secondaryFrom = (int) ((hash >> SECONDARY_FROM_SHIFT) & SQUARE_MASK);
        int secondaryTo = (int) ((hash >> SECONDARY_TO_SHIFT) & SQUARE_MASK);
        int enPassantTarget = (int) ((hash >> EN_PASSANT_SHIFT) & EN_PASSANT_MASK);
        Piece promotionPiece = Piece.getPieceByIndex((int) ((hash >> PROMOTION_SHIFT) & PIECE_MASK));
        Piece capturePiece = Piece.getPieceByIndex((int) ((hash >> CAPTURE_SHIFT) & PIECE_MASK));
        boolean castling = ((hash >> CASTLING_SHIFT) & CASTLING_MASK) == 1;

        Move m = new Move(piece, from, to, !capturePiece.isEmpty());

        if(castling)
            m.setCastling(secondaryFrom, secondaryTo);

        if(!promotionPiece.isEmpty())
            m.setPromotion(promotionPiece);

        if(castling)
            m.setCastling(secondaryFrom, secondaryTo);

        if(enPassantTarget != PawnMoves.NO_EN_PASSANT_VALUE)
            m.setEnPassant(enPassantTarget);

        if(!capturePiece.isEmpty())
            m.setCapturePiece(capturePiece);

        return m;
    }

    public int getFrom() {
        return from;
    }

    public int getTo() {
        return to;
    }

    public Piece getPiece() {
        return piece;
    }

    public boolean isCapture() {
        return capture;
    }

    public Piece getCapturePiece() {
        return capturePiece;
    }

    public void setCapturePiece(Piece capturePiece) {
        this.capturePiece = capturePiece;
    }

    public void updateForEnPassant(long whitePawns, long blackPawns) {
        int location = getFrom();

        if(((whitePawns | blackPawns) & (1L << location)) == 0) {
            clearEnPassant();
            return;
        }

        int destination = getTo();

        // if the pawn is on their home position && if the destination is two moves away
        if (location >= Square.A2 && location <= Square.H2 && destination - location == Board.DOUBLE_RANK_STEP) { // two moves away

            if (destination < Square.H4 &&
                (((1L << (destination + 1)) & blackPawns) != 0))  // black pawn on the east
                setEnPassant(location + Board.RANK_STEP);

            if (destination > Square.A4 &&
                (((1L << (destination - 1)) & blackPawns) != 0))  // black pawn on the west
                setEnPassant(location + Board.RANK_STEP);

        } else if (location >= Square.A7 && location <= Square.H7 && destination - location == -Board.DOUBLE_RANK_STEP) {

            // set the en passant target
            if (destination < Square.H5 &&
                (((1L << (destination + 1)) & whitePawns) != 0))
                setEnPassant(location - Board.RANK_STEP);

            if (destination > Square.A5 &&
                (((1L << (destination - 1)) & whitePawns) != 0))
                setEnPassant(location - Board.RANK_STEP);

        } else {
            // reset the en passant target
            clearEnPassant();
        }
    }

    // updateForEnPassant is the public method to set en passant
    public void setEnPassant(int i) {
        enPassantTarget = i;
    }

    public int getEnPassantTarget() {
        return enPassantTarget;
    }

    public boolean isEnPassant() {
        return enPassantTarget != PawnMoves.NO_EN_PASSANT_VALUE;
    }

    public boolean isCastling() {
        return castling;
    }

    public void setCastling(int secondarySourceLocation, int secondaryDestinationLocation) {
        this.secondaryFrom = secondarySourceLocation;
        this.secondaryTo = secondaryDestinationLocation;
        this.castling = true;
    }

    public boolean isPromoting() {
        return promotionPiece != Piece.EMPTY;
    }

    public void setPromotion(Piece promotionPiece) {
        if(promotionPiece == Piece.EMPTY) {
            this.promotionPiece = Piece.EMPTY;
            return;
        }

        if((piece.isWhite() && promotionPiece.isWhite()) ||
            piece.isBlack() && promotionPiece.isBlack())
            this.promotionPiece = promotionPiece;
        else
            this.promotionPiece = promotionPiece.inOpponentsColor();  // the case used for promotion is unexpected.
    }

    public int getSecondaryFrom() { return secondaryFrom; }
    public int getSecondaryTo() { return secondaryTo; }
    public Piece getPromotionPiece() { return promotionPiece; }

    public String toLongSan() {
        return FenString.locationToSquare(from) +
            FenString.locationToSquare(to) +
            (promotionPiece != Piece.EMPTY ? promotionPiece.getPieceChar() : "");
    }

    @Override
    public String toString() {
        return piece.getPieceChar() +
            " : " +
            toLongSan();
    }

    public void clearEnPassant() {
        setEnPassant(PawnMoves.NO_EN_PASSANT_VALUE);
    }

    public boolean isEnPassantCapture(int gameEnPassantState) {
        return
            gameEnPassantState != PawnMoves.NO_EN_PASSANT_VALUE &&
            piece.isPawn() &&
            (Board.file(getFrom()) != Board.file(getTo())) &&
            getTo() == gameEnPassantState;
    }

    // Capture > NonCapture
    public int getComparisonValue() {
        return isCapture() ? 1 : 0;
    }

    // I don't want to override the Object#equals method as I don't want an expensive function to be called most
    // of the time but not during storage in a Collection.  But on occasion in my test suite I do want to check
    // that two objects have the same values.  I know this is very unusual.  This situation is due to me optimizing
    // the speed of the program over general purpose usage.
    @SuppressWarnings("PMD.CompareObjectsWithEquals")  // identity shortcut, as in equals()
    public boolean equalsFullObject(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        Move move = (Move) o;

        if (from != move.from) return false;
        if (to != move.to) return false;
        if (capture != move.capture) return false;
        if (castling != move.castling) return false;
        if (secondaryFrom != move.secondaryFrom) return false;
        if (secondaryTo != move.secondaryTo) return false;
        if (enPassantTarget != move.enPassantTarget) return false;
        if (piece != move.piece) return false;
        if (capturePiece != move.capturePiece) return false;
        return promotionPiece == move.promotionPiece;
    }

/*
    @Override
    public int hashCode() {
        int result = piece.hashCode();
        result = 31 * result + from;
        result = 31 * result + to;
        result = 31 * result + (capture ? 1 : 0);
        result = 31 * result + (capturePiece != null ? capturePiece.hashCode() : 0);
        result = 31 * result + (castling ? 1 : 0);
        result = 31 * result + secondaryFrom;
        result = 31 * result + secondaryTo;
        result = 31 * result + (promotionPiece != null ? promotionPiece.hashCode() : 0);
        result = 31 * result + enPassantTarget;
        return result;
    }
*/
}
