package com.stateofflux.chess.model;

public enum Direction {
    UP(Board.RANK_STEP),
    DOWN(-Board.RANK_STEP),
    LEFT(-Board.FILE_STEP),
    RIGHT(Board.FILE_STEP),

    UP_LEFT(Board.ANTI_DIAGONAL_STEP),
    UP_RIGHT(Board.DIAGONAL_STEP),
    DOWN_LEFT(-Board.DIAGONAL_STEP),
    DOWN_RIGHT(-Board.ANTI_DIAGONAL_STEP);

    @SuppressWarnings("PMD.UnusedPrivateField")  // documents each direction's square step
    private final int distance;

    // Ray seed bitboards: the full ray from the origin square, which the loop below shifts into place.
    private static final long FILE_A_UP_RAY = 0x0101010101010100L;          // a1 up the a-file
    private static final long FILE_H_DOWN_RAY = 0x0080808080808080L;        // h8 down the h-file
    private static final long UP_LEFT_DIAGONAL_RAY = 0x102040810204000L;    // h1-a8 diagonal from h1 (up-left)
    private static final long UP_RIGHT_DIAGONAL_RAY = 0x8040201008040200L;  // a1-h8 diagonal from a1 (up-right)
    private static final long DOWN_LEFT_DIAGONAL_RAY = 0x40201008040201L;   // a1-h8 diagonal ending at a1 (down-left)
    private static final long DOWN_RIGHT_DIAGONAL_RAY = 0x2040810204080L;   // h1-a8 diagonal ending at h1 (down-right)
    private static final int RANK_START_MASK = Board.LAST_SQUARE & ~Board.FILE_MASK;  // location & mask = first square of its rank

    static final long[][] RAYS = new long[values().length][Board.SQUARES];

    static {
        for(int location = 0; location < Board.SQUARES; location++) {
            RAYS[UP.ordinal()][location] = FILE_A_UP_RAY << location;
            RAYS[DOWN.ordinal()][location]= FILE_H_DOWN_RAY >> (Board.LAST_SQUARE - location);
            RAYS[RIGHT.ordinal()][location] = 2 * ((1L << (location | Board.LAST_FILE)) - (1L << location));
            RAYS[LEFT.ordinal()][location] = (1L << location) - (1L << (location & RANK_START_MASK));
            RAYS[UP_LEFT.ordinal()][location] = moveBoardWest(UP_LEFT_DIAGONAL_RAY, Board.LAST_FILE - Board.file(location)) << (Board.rank(location) * Board.FILES);
            RAYS[UP_RIGHT.ordinal()][location] = moveBoardEast(UP_RIGHT_DIAGONAL_RAY, Board.file(location)) << (Board.rank(location) * Board.FILES);
            RAYS[DOWN_LEFT.ordinal()][location] = moveBoardWest(DOWN_LEFT_DIAGONAL_RAY, Board.LAST_FILE - Board.file(location)) >> ((Board.LAST_RANK - Board.rank(location)) * Board.FILES);
            RAYS[DOWN_RIGHT.ordinal()][location] = moveBoardEast(DOWN_RIGHT_DIAGONAL_RAY, Board.file(location)) >> ((Board.LAST_RANK - Board.rank(location)) * Board.FILES);
        }
    }

    public static long getRay(Direction d, int location) {
        return RAYS[d.ordinal()][location];
    }

    /**
     * Moves all set bits in the given bitboard n squares west and returns the new
     * bitboard, discarding those that fall off the edge.
     *
     * @param board Board to move bits west on
     * @param n Number of squares to move west
     * @return A bitboard with all set bits moved one square west, bits falling off the edge discarded
     */
    static long moveBoardWest(long board, int n) {
        long newBoard = board;
        for (int i = 0; i < n; i++) {
            newBoard = ((newBoard >> Board.FILE_STEP) & (~Board.FILE_H));
        }

        return newBoard;
    }

    static long moveBoardEast(long board, int n) {
        long newBoard = board;
        for (int i = 0; i < n; i++) {
            newBoard = ((newBoard << Board.FILE_STEP) & (~Board.FILE_A));
        }

        return newBoard;
    }

    Direction(int distance) {
        this.distance = distance;
    }
}
