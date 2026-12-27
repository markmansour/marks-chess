package com.stateofflux.chess.model.player;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
class TimeManagerTest {
    @Test void extremeInputsDoNotOverflow() {
        assertThat(TimeManager.allocateMs(10_000, Long.MAX_VALUE / 2, null, null, 30)).isBetween(1L, 5_000L);
        assertThat(TimeManager.allocateMs(10_000, 0, null, Long.MIN_VALUE, 30)).isZero();
        assertThat(TimeManager.allocateMs(Long.MAX_VALUE, Long.MAX_VALUE, null, null, Long.MAX_VALUE)).isPositive();
        assertThat(TimeManager.allocateMs(-5, -5, null, null, -5)).isBetween(0L, 1L);
    }

    @Test void movesToGoOneNeverExceedsHalfRemaining() {
        long ms = TimeManager.allocateMs(10_000, 0, 1, null, 30);
        assertThat(ms).isLessThanOrEqualTo(5_000).isGreaterThan(0);
        assertThat(TimeManager.allocateMs(10_000, 5_000, 1, null, 30)).isLessThanOrEqualTo(5_000);
    }

    @Test void defaultsToThirtyMovesToGo() {
        assertThat(TimeManager.allocateMs(60_000, 0, null, null, 0)).isEqualTo(2_000);
        assertThat(TimeManager.allocateMs(60_000, 0, 0, null, 0)).isEqualTo(2_000);
    }

    @Test void tinyRemainingStillReturnsAtLeastOneAndStaysWithinRemaining() {
        assertThat(TimeManager.allocateMs(5, 0, null, null, 30)).isBetween(1L, 5L);
        assertThat(TimeManager.allocateMs(0, 0, null, null, 30)).isZero();
        assertThat(TimeManager.allocateMs(-50, 0, null, null, 30)).isZero();
        assertThat(TimeManager.allocateMs(1, 0, null, null, 30)).isEqualTo(1);
    }

    @Test void incrementAddsThreeQuartersButStaysCapped() {
        assertThat(TimeManager.allocateMs(60_000, 2_000, null, null, 0)).isEqualTo(2_000 + 1_500);
        // increment cannot push past half the remaining time
        assertThat(TimeManager.allocateMs(4_000, 10_000, null, null, 0)).isEqualTo(2_000);
    }

    @Test void movetimeSubtractsOverheadAndNeverExceedsMovetime() {
        assertThat(TimeManager.allocateMs(0, 0, null, 1_000L, 30)).isEqualTo(970);
        assertThat(TimeManager.allocateMs(100_000, 5_000, 10, 1_000L, 0)).isEqualTo(1_000);
    }

    @Test void movetimeBelowOverheadReturnsZero() {
        assertThat(TimeManager.allocateMs(0, 0, null, 10L, 30)).isZero();
        assertThat(TimeManager.allocateMs(0, 0, null, 0L, 30)).isZero();
    }

    @Test void overheadIsClampedToTenPercentOfRemaining() {
        // remaining/30 = 33; overhead clamps to 100 (not 5000) so budget = 33 - 100 -> floor of 1
        assertThat(TimeManager.allocateMs(1_000, 0, null, null, 5_000)).isEqualTo(1);
        // remaining 100_000, mtg 2 -> 50_000 capped at 50_000; overhead 5000 clamps to 5000 (<=10_000)
        assertThat(TimeManager.allocateMs(100_000, 0, 2, null, 50_000)).isEqualTo(50_000 - 10_000);
    }
}
