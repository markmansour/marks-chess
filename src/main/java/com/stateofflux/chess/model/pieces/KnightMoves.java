package com.stateofflux.chess.model.pieces;

import com.stateofflux.chess.model.Board;

public class KnightMoves implements PieceMovesInterface {
    public static final long[] KNIGHT_MOVES = new long[Board.SQUARES];

    // knight jump offsets, named by clock direction
    private static final int TEN_OCLOCK = Board.RANK_STEP - 2 * Board.FILE_STEP;
    private static final int ELEVEN_OCLOCK = 2 * Board.RANK_STEP - Board.FILE_STEP;
    private static final int ONE_OCLOCK = 2 * Board.RANK_STEP + Board.FILE_STEP;
    private static final int TWO_OCLOCK = Board.RANK_STEP + 2 * Board.FILE_STEP;
    private static final int FOUR_OCLOCK = -(Board.RANK_STEP - 2 * Board.FILE_STEP);
    private static final int FIVE_OCLOCK = -(2 * Board.RANK_STEP - Board.FILE_STEP);
    private static final int SEVEN_OCLOCK = -(2 * Board.RANK_STEP + Board.FILE_STEP);
    private static final int EIGHT_OCLOCK = -(Board.RANK_STEP + 2 * Board.FILE_STEP);

    // board-edge limits; ranks are 1-based, files are 0-based
    private static final int ONE_RANK_UP_MAX_RANK = Board.RANKS - 1;   // 1-based: rank 7
    private static final int TWO_RANKS_UP_MAX_RANK = Board.RANKS - 2;  // 1-based: rank 6
    private static final int ONE_RANK_DOWN_MIN_RANK = 2;
    private static final int TWO_RANKS_DOWN_MIN_RANK = 3;
    private static final int ONE_FILE_LEFT_MIN_FILE = 1;
    private static final int TWO_FILES_LEFT_MIN_FILE = 2;
    private static final int ONE_FILE_RIGHT_MAX_FILE = Board.LAST_FILE - 1;
    private static final int TWO_FILES_RIGHT_MAX_FILE = Board.LAST_FILE - 2;

    private long nonCaptureMoves;
    private long captureMoves;

    private final Board board;
    private final int location;
    private final boolean isWhite;

    static {
        int rank;
        int file;
        long bb;

        for(int i = 0; i < Board.SQUARES; i++) {
            bb = 0L;
            rank = Board.rank(i) + 1;  // one offset
            file = Board.file(i);      // zero offset

            if (rank <= ONE_RANK_UP_MAX_RANK && file >= TWO_FILES_LEFT_MIN_FILE) { bb |= 1L << (i + TEN_OCLOCK); } // 10 oclock
            if (rank <= TWO_RANKS_UP_MAX_RANK && file >= ONE_FILE_LEFT_MIN_FILE) { bb |= 1L << (i + ELEVEN_OCLOCK); } // 11 oclock
            if (rank <= TWO_RANKS_UP_MAX_RANK && file <= ONE_FILE_RIGHT_MAX_FILE) { bb |= 1L << (i + ONE_OCLOCK); } // 1 oclock
            if (rank <= ONE_RANK_UP_MAX_RANK && file <= TWO_FILES_RIGHT_MAX_FILE) { bb |= 1L << (i + TWO_OCLOCK); } // 2 oclock
            if (rank >= ONE_RANK_DOWN_MIN_RANK && file <= TWO_FILES_RIGHT_MAX_FILE) { bb |= 1L << (i + FOUR_OCLOCK); } // 4 oclock
            if (rank >= TWO_RANKS_DOWN_MIN_RANK && file <= ONE_FILE_RIGHT_MAX_FILE) { bb |= 1L << (i + FIVE_OCLOCK); } // 5 oclock
            if (rank >= TWO_RANKS_DOWN_MIN_RANK && file >= ONE_FILE_LEFT_MIN_FILE) { bb |= 1L << (i + SEVEN_OCLOCK); } // 7 oclock
            if (rank >= ONE_RANK_DOWN_MIN_RANK && file >= TWO_FILES_LEFT_MIN_FILE) { bb |= 1L << (i + EIGHT_OCLOCK); } // 8 oclock

            KNIGHT_MOVES[i] = bb;
        }
    }

    public KnightMoves(Board board, int location) {
        this.board = board;
        this.location = location;
        this.isWhite = (((1L << location) & board.getWhite()) != 0);

        findCaptureAndNonCaptureMoves();
    }

    @Override
    public void findCaptureAndNonCaptureMoves() {
        long occupiedBoard = this.board.getOccupied();
        long opponentBoard = isWhite ? board.getBlack() : board.getWhite();

        this.nonCaptureMoves |= KNIGHT_MOVES[this.location] & ~occupiedBoard;
        this.captureMoves |= KNIGHT_MOVES[this.location] & opponentBoard;
    }

    @Override
    public long getCaptureMoves() {
        return this.captureMoves;
    }

    @Override
    public long getNonCaptureMoves() {
        return this.nonCaptureMoves;
    }
}