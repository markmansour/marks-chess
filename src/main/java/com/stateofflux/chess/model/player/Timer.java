package com.stateofflux.chess.model.player;

import java.util.function.LongSupplier;

/**
 * Tracks how long a single search has been running against its allocation. The clock is injectable
 * (a monotonic source of nanoseconds) so tests can drive it.
 */
public class Timer {
    /** Allocation meaning "never time out". */
    public static final long NO_DEADLINE = Long.MAX_VALUE;

    // Unused: the deadline comes from incrementAllocation. Removing it changes Timer.create's callers.
    @SuppressWarnings("PMD.UnusedPrivateField")
    private final long totalTimeAllocated;
    private final LongSupplier clock;
    private long incrementAllocation;
    private long incrementStartTime;

    public static Timer create(long totalTimeInNanos) {
        return new Timer(totalTimeInNanos, System::nanoTime);
    }

    public static Timer create(long totalTimeInNanos, LongSupplier clock) {
        return new Timer(totalTimeInNanos, clock);
    }

    private Timer(long totalTimeInNanos, LongSupplier clock) {
        totalTimeAllocated = totalTimeInNanos;
        this.clock = clock;
        incrementAllocation = NO_DEADLINE;
    }

    public void startIncrementCountdown(long timeAllocation) {
        incrementStartTime = clock.getAsLong();
        incrementAllocation = timeAllocation;
    }

    public boolean incrementIsUsed() {
        if (incrementAllocation == NO_DEADLINE)
            return false;
        return (clock.getAsLong() - incrementStartTime) > incrementAllocation;
    }

    public long incrementTimeUsed() {
        return clock.getAsLong() - incrementStartTime;
    }

    public long getIncrementAllocation() {
        return incrementAllocation;
    }
}
