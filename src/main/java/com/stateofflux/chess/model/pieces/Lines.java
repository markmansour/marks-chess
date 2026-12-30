package com.stateofflux.chess.model.pieces;

import com.stateofflux.chess.model.Board;

/*
 * Square-to-square line tables for pin and check detection.
 *
 * BETWEEN[a][b]: squares strictly between a and b when they share a rank, file or diagonal; 0 otherwise.
 * LINE[a][b]:    the whole rank, file or diagonal through a and b (edge to edge, both included); 0 otherwise.
 */
public final class Lines {
    public static final long[][] BETWEEN = new long[Board.SQUARES][Board.SQUARES];
    public static final long[][] LINE = new long[Board.SQUARES][Board.SQUARES];

    static {
        for (int a = 0; a < Board.SQUARES; a++) {
            long rookA = StraightLineMoves.getRookAttacks(a, 0L);
            long bishopA = StraightLineMoves.getBishopAttacks(a, 0L);

            for (int b = 0; b < Board.SQUARES; b++) {
                if (a == b) continue;
                long bitA = 1L << a;
                long bitB = 1L << b;

                if ((rookA & bitB) != 0) {
                    BETWEEN[a][b] = StraightLineMoves.getRookAttacks(a, bitB) & StraightLineMoves.getRookAttacks(b, bitA);
                    LINE[a][b] = (rookA & StraightLineMoves.getRookAttacks(b, 0L)) | bitA | bitB;
                } else if ((bishopA & bitB) != 0) {
                    BETWEEN[a][b] = StraightLineMoves.getBishopAttacks(a, bitB) & StraightLineMoves.getBishopAttacks(b, bitA);
                    LINE[a][b] = (bishopA & StraightLineMoves.getBishopAttacks(b, 0L)) | bitA | bitB;
                }
            }
        }
    }

    private Lines() {}
}
