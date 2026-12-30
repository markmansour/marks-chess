package com.stateofflux.chess.model.player;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
class TimeManagerTest {
    private static final long REMAINING_10S_MS = 10_000;
    private static final long HALF_OF_REMAINING_10S_MS = 5_000;
    private static final long OVERHEAD_30_MS = 30;
    private static final long REMAINING_60S_MS = 60_000;
    private static final long REMAINING_100S_MS = 100_000;
    private static final long EXPECTED_DEFAULT_BUDGET_MS = 2_000;   // 60s / 30 moves
    private static final long TINY_REMAINING_MS = 5;
    private static final long NEGATIVE_INPUT = -5;
    private static final long NEGATIVE_REMAINING_MS = -50;
    private static final long INCREMENT_2S_MS = 2_000;
    private static final long EXPECTED_INCREMENT_BUDGET_MS = 3_500;   // 2_000 + 3/4 of 2_000
    private static final long REMAINING_4S_MS = 4_000;
    private static final long INCREMENT_10S_MS = 10_000;
    private static final long EXPECTED_HALF_OF_4S_MS = 2_000;
    private static final long MOVETIME_1S_MS = 1_000;
    private static final long EXPECTED_MOVETIME_MINUS_OVERHEAD_MS = 970;
    private static final long INCREMENT_5S_MS = 5_000;
    private static final int MOVES_TO_GO_10 = 10;
    private static final long MOVETIME_BELOW_OVERHEAD_MS = 10;
    private static final long REMAINING_1S_MS = 1_000;
    private static final long HUGE_OVERHEAD_MS = 5_000;
    private static final long OVERHEAD_50S_MS = 50_000;
    private static final long EXPECTED_OVERHEAD_CLAMPED_BUDGET_MS = 40_000;   // 50_000 - 10_000

    @Test void extremeInputsDoNotOverflow() {
        assertThat(TimeManager.allocateMs(REMAINING_10S_MS, Long.MAX_VALUE / 2, null, null, OVERHEAD_30_MS)).isBetween(1L, HALF_OF_REMAINING_10S_MS);
        assertThat(TimeManager.allocateMs(REMAINING_10S_MS, 0, null, Long.MIN_VALUE, OVERHEAD_30_MS)).isZero();
        assertThat(TimeManager.allocateMs(Long.MAX_VALUE, Long.MAX_VALUE, null, null, Long.MAX_VALUE)).isPositive();
        assertThat(TimeManager.allocateMs(NEGATIVE_INPUT, NEGATIVE_INPUT, null, null, NEGATIVE_INPUT)).isBetween(0L, 1L);
    }

    @Test void movesToGoOneNeverExceedsHalfRemaining() {
        long ms = TimeManager.allocateMs(REMAINING_10S_MS, 0, 1, null, OVERHEAD_30_MS);
        assertThat(ms).isLessThanOrEqualTo(HALF_OF_REMAINING_10S_MS).isGreaterThan(0);
        assertThat(TimeManager.allocateMs(REMAINING_10S_MS, INCREMENT_5S_MS, 1, null, OVERHEAD_30_MS)).isLessThanOrEqualTo(HALF_OF_REMAINING_10S_MS);
    }

    @Test void defaultsToThirtyMovesToGo() {
        assertThat(TimeManager.allocateMs(REMAINING_60S_MS, 0, null, null, 0)).isEqualTo(EXPECTED_DEFAULT_BUDGET_MS);
        assertThat(TimeManager.allocateMs(REMAINING_60S_MS, 0, 0, null, 0)).isEqualTo(EXPECTED_DEFAULT_BUDGET_MS);
    }

    @Test void tinyRemainingStillReturnsAtLeastOneAndStaysWithinRemaining() {
        assertThat(TimeManager.allocateMs(TINY_REMAINING_MS, 0, null, null, OVERHEAD_30_MS)).isBetween(1L, TINY_REMAINING_MS);
        assertThat(TimeManager.allocateMs(0, 0, null, null, OVERHEAD_30_MS)).isZero();
        assertThat(TimeManager.allocateMs(NEGATIVE_REMAINING_MS, 0, null, null, OVERHEAD_30_MS)).isZero();
        assertThat(TimeManager.allocateMs(1, 0, null, null, OVERHEAD_30_MS)).isEqualTo(1);
    }

    @Test void incrementAddsThreeQuartersButStaysCapped() {
        assertThat(TimeManager.allocateMs(REMAINING_60S_MS, INCREMENT_2S_MS, null, null, 0)).isEqualTo(EXPECTED_INCREMENT_BUDGET_MS);
        // increment cannot push past half the remaining time
        assertThat(TimeManager.allocateMs(REMAINING_4S_MS, INCREMENT_10S_MS, null, null, 0)).isEqualTo(EXPECTED_HALF_OF_4S_MS);
    }

    @Test void movetimeSubtractsOverheadAndNeverExceedsMovetime() {
        assertThat(TimeManager.allocateMs(0, 0, null, MOVETIME_1S_MS, OVERHEAD_30_MS)).isEqualTo(EXPECTED_MOVETIME_MINUS_OVERHEAD_MS);
        assertThat(TimeManager.allocateMs(REMAINING_100S_MS, INCREMENT_5S_MS, MOVES_TO_GO_10, MOVETIME_1S_MS, 0)).isEqualTo(MOVETIME_1S_MS);
    }

    @Test void movetimeBelowOverheadReturnsZero() {
        assertThat(TimeManager.allocateMs(0, 0, null, MOVETIME_BELOW_OVERHEAD_MS, OVERHEAD_30_MS)).isZero();
        assertThat(TimeManager.allocateMs(0, 0, null, 0L, OVERHEAD_30_MS)).isZero();
    }

    @Test void overheadIsClampedToTenPercentOfRemaining() {
        // remaining/30 = 33; overhead clamps to 100 (not 5000) so budget = 33 - 100 -> floor of 1
        assertThat(TimeManager.allocateMs(REMAINING_1S_MS, 0, null, null, HUGE_OVERHEAD_MS)).isEqualTo(1);
        // remaining 100_000, mtg 2 -> 50_000 capped at 50_000; overhead 5000 clamps to 5000 (<=10_000)
        assertThat(TimeManager.allocateMs(REMAINING_100S_MS, 0, 2, null, OVERHEAD_50S_MS)).isEqualTo(EXPECTED_OVERHEAD_CLAMPED_BUDGET_MS);
    }
}
