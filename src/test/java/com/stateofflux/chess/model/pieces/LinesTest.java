package com.stateofflux.chess.model.pieces;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/*
 * Checks Lines.BETWEEN and Lines.LINE for every square pair against a step-by-step geometric reference.
 */
@Tag("UnitTest")
public class LinesTest {
    private static final int SQUARE_COUNT = 64;
    private static final int BOARD_WIDTH = 8;
    private static final int FILE_MASK = 7;
    private static final int RANK_SHIFT = 3;

    @Test public void tablesMatchStepwiseGeometry() {
        for (int a = 0; a < SQUARE_COUNT; a++) {
            for (int b = 0; b < SQUARE_COUNT; b++) {
                assertThat(Lines.BETWEEN[a][b]).as("BETWEEN[%d][%d]", a, b).isEqualTo(between(a, b));
                assertThat(Lines.LINE[a][b]).as("LINE[%d][%d]", a, b).isEqualTo(line(a, b));
            }
        }
    }

    // Unit step (file, rank) from a towards b if they share a rank, file or diagonal; null otherwise.
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")  // null means "no shared line"
    private static int[] step(int a, int b) {
        if (a == b) return null;
        int df = (b & FILE_MASK) - (a & FILE_MASK), dr = (b >> RANK_SHIFT) - (a >> RANK_SHIFT);
        if (df != 0 && dr != 0 && Math.abs(df) != Math.abs(dr)) return null;
        return new int[] { Integer.signum(df), Integer.signum(dr) };
    }

    private static long between(int a, int b) {
        int[] s = step(a, b);
        if (s == null) return 0L;
        long bits = 0L;
        int f = (a & FILE_MASK) + s[0], r = (a >> RANK_SHIFT) + s[1];
        while (f + r * BOARD_WIDTH != b) {
            bits |= 1L << (f + r * BOARD_WIDTH);
            f += s[0];
            r += s[1];
        }
        return bits;
    }

    private static long line(int a, int b) {
        int[] s = step(a, b);
        if (s == null) return 0L;
        long bits = 1L << a;
        for (int dir = -1; dir <= 1; dir += 2) {
            int f = (a & FILE_MASK) + dir * s[0], r = (a >> RANK_SHIFT) + dir * s[1];
            while (f >= 0 && f < BOARD_WIDTH && r >= 0 && r < BOARD_WIDTH) {
                bits |= 1L << (f + r * BOARD_WIDTH);
                f += dir * s[0];
                r += dir * s[1];
            }
        }
        return bits;
    }
}
