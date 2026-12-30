package com.stateofflux.chess.model.pieces;

import com.stateofflux.chess.model.Board;
import com.stateofflux.chess.model.PlayerColor;

public class KingMoves implements PieceMovesInterface {

    public static final long[] KING_MOVES = new long[Board.SQUARES];
    public static final long WHITE_QUEEN_SIDE_CASTLING_EMPTY_CHECK_BITBOARD = (1L << 1) | (1L << 2) | (1L << 3);
    public static final long WHITE_KING_SIDE_CASTLING_EMPTY_CHECK_BITBOARD = (1L << 5) | (1L << 6);
    public static final long BLACK_KING_SIDE_CASTLING_EMPTY_CHECK_BITBOARD = (1L << 61) | (1L << 62);
    public static final long BLACK_QUEEN_SIDE_CASTLING_EMPTY_CHECK_BITBOARD = (1L << 57) | (1L << 58) | (1L << 59);

    static {
        initializeKingAttacks();
    }

    private static void initializeKingAttacks() {
        for (int i = 0; i < Board.SQUARES; i++) {
            long start = 1L << i;

            long attackBb = (((start << Board.ANTI_DIAGONAL_STEP) | (start >>> Board.DIAGONAL_STEP) | (start >>> Board.FILE_STEP)) & (~Board.FILE_H)) |
                (((start << Board.DIAGONAL_STEP) | (start >>> Board.ANTI_DIAGONAL_STEP) | (start << Board.FILE_STEP)) & (~Board.FILE_A)) |
                ((start >>> Board.RANK_STEP) | (start << Board.RANK_STEP));

            KING_MOVES[i] = attackBb;
        }
    }

/*
    public static long surroundingMoves(int location) {
        return KING_MOVES[location];
    }
*/

    private final Board board;
    private final int location;
    private final boolean isWhite;
    private final long occupiedBoard;

    private long nonCaptureMoves;
    private long captureMoves;

    public KingMoves(Board board, int location) {
        this.board = board;
        this.location = location;
        this.isWhite = (((1L << location) & board.getWhite()) != 0);
        this.occupiedBoard = this.board.getOccupied();

        findCaptureAndNonCaptureMoves();
    }

    @Override
    public long getCaptureMoves() {
        return this.captureMoves;
    }

    @Override
    public long getNonCaptureMoves() {
        return this.nonCaptureMoves;
    }

    @Override
    public void findCaptureAndNonCaptureMoves() {
        long opponentBoard = isWhite ? board.getBlack() : board.getWhite();

        nonCaptureMoves |= KING_MOVES[this.location] & ~occupiedBoard;
        captureMoves |= KING_MOVES[this.location] & opponentBoard;

        addCastlingMoves();
    }


    /*
     * Neither the king nor the rook has previously moved.
     * There are no pieces between the king and the rook.
     * The king is not currently in check.
     * The king does not pass through or finish on a square that is attacked by an enemy piece.
     */
    protected void addCastlingMoves() {
        this.nonCaptureMoves |= castlingTargets(board, isWhite);
    }

    /**
     * Castling destinations for the king of the given colour: rights remain, the squares between are
     * empty, and the king neither starts in, passes through nor lands on an attacked square.
     */
    public static long castlingTargets(Board board, boolean isWhite) {
        int castlingRights = board.getCastlingRights();
        if(castlingRights == 0)
            return 0L;

        long occupiedBoard = board.getOccupied();
        long targets = 0L;

        // king side - white
        if( isWhite &&
            (castlingRights & CastlingHelper.CASTLING_WHITE_KING_SIDE) != 0 &&   // castling rights remain
            (occupiedBoard & WHITE_KING_SIDE_CASTLING_EMPTY_CHECK_BITBOARD) == 0 &&   // no pieces are blocking the castle
            !board.locationUnderAttack(PlayerColor.BLACK, CastlingHelper.WHITE_INITIAL_KING_LOCATION) &&               // the king is not under attack
            !board.locationUnderAttack(PlayerColor.BLACK, CastlingHelper.WHITE_KING_SIDE_CASTLING_ROOK_LOCATION) &&
            !board.locationUnderAttack(PlayerColor.BLACK, CastlingHelper.WHITE_KING_SIDE_CASTLING_KING_LOCATION)                  // the king does not pass through a square that is attacked
        ) {
            targets |= (1L << CastlingHelper.WHITE_KING_SIDE_CASTLING_KING_LOCATION);  // king can castle
        }

        // queen side - white
        if( isWhite &&
            (castlingRights & CastlingHelper.CASTLING_WHITE_QUEEN_SIDE) != 0 &&   // castling rights remain
            (occupiedBoard & WHITE_QUEEN_SIDE_CASTLING_EMPTY_CHECK_BITBOARD) == 0 &&   // no pieces are blocking the castle
            !board.locationUnderAttack(PlayerColor.BLACK, CastlingHelper.WHITE_INITIAL_KING_LOCATION) &&                // the king is not under attack
            !board.locationUnderAttack(PlayerColor.BLACK, CastlingHelper.WHITE_QUEEN_SIDE_CASTLING_ROOK_LOCATION) &&
            !board.locationUnderAttack(PlayerColor.BLACK, CastlingHelper.WHITE_QUEEN_SIDE_CASTLING_KING_LOCATION)                  // the king does not pass through a square that is attacked
        ) {
            targets |= (1L << CastlingHelper.WHITE_QUEEN_SIDE_CASTLING_KING_LOCATION);  // king can castle
        }

        // king side - black
        if( !isWhite &&
            (castlingRights & CastlingHelper.CASTLING_BLACK_KING_SIDE) != 0 &&   // castling rights remain
            (occupiedBoard & BLACK_KING_SIDE_CASTLING_EMPTY_CHECK_BITBOARD) == 0 &&   // no pieces are blocking the castle
            !board.locationUnderAttack(PlayerColor.WHITE, CastlingHelper.BLACK_INITIAL_KING_LOCATION) &&              // the king is not under attack
            !board.locationUnderAttack(PlayerColor.WHITE, CastlingHelper.BLACK_KING_SIDE_CASTLING_ROOK_LOCATION) &&
            !board.locationUnderAttack(PlayerColor.WHITE, CastlingHelper.BLACK_KING_SIDE_CASTLING_KING_LOCATION)                 // the king does not pass through a square that is attacked
        ) {
            targets |= (1L << CastlingHelper.BLACK_KING_SIDE_CASTLING_KING_LOCATION);  // king can castle
        }

        // queen side - black
        if( !isWhite &&
            (castlingRights & CastlingHelper.CASTLING_BLACK_QUEEN_SIDE) != 0 &&   // castling rights remain
            (occupiedBoard & BLACK_QUEEN_SIDE_CASTLING_EMPTY_CHECK_BITBOARD) == 0 &&   // no pieces are blocking the castle
            !board.locationUnderAttack(PlayerColor.WHITE, CastlingHelper.BLACK_INITIAL_KING_LOCATION) &&               // the king is not under attack
            !board.locationUnderAttack(PlayerColor.WHITE, CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_ROOK_LOCATION) &&
            !board.locationUnderAttack(PlayerColor.WHITE, CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_KING_LOCATION)                  // the king does not pass through a square that is attacked
        ) {
            targets |= (1L << CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_KING_LOCATION);  // king can castle
        }

        return targets;
    }

}