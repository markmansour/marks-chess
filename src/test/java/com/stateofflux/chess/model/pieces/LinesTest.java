package com.stateofflux.chess.model.pieces;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/*
 * Checks Lines.BETWEEN and Lines.LINE for every square pair against a step-by-step geometric reference.
 */
@Tag("UnitTest")
public class LinesTest {
    @Test public void tablesMatchStepwiseGeometry() {
        for (int a = 0; a < 64; a++) {
            for (int b = 0; b < 64; b++) {
                assertThat(Lines.BETWEEN[a][b]).as("BETWEEN[%d][%d]", a, b).isEqualTo(between(a, b));
                assertThat(Lines.LINE[a][b]).as("LINE[%d][%d]", a, b).isEqualTo(line(a, b));
            }
        }
    }

    // Unit step (file, rank) from a towards b if they share a rank, file or diagonal; null otherwise.
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")  // null means "no shared line"
    private static int[] step(int a, int b) {
        if (a == b) return null;
        int df = (b & 7) - (a & 7), dr = (b >> 3) - (a >> 3);
        if (df != 0 && dr != 0 && Math.abs(df) != Math.abs(dr)) return null;
        return new int[] { Integer.signum(df), Integer.signum(dr) };
    }

    private static long between(int a, int b) {
        int[] s = step(a, b);
        if (s == null) return 0L;
        long bits = 0L;
        int f = (a & 7) + s[0], r = (a >> 3) + s[1];
        while (f + r * 8 != b) {
            bits |= 1L << (f + r * 8);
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
            int f = (a & 7) + dir * s[0], r = (a >> 3) + dir * s[1];
            while (f >= 0 && f < 8 && r >= 0 && r < 8) {
                bits |= 1L << (f + r * 8);
                f += dir * s[0];
                r += dir * s[1];
            }
        }
        return bits;
    }
}
