package com.stateofflux.chess.model.player;

/** Decides how many milliseconds to spend on one move. Pure arithmetic, no clock. */
public final class TimeManager {
    public static final int DEFAULT_MOVE_OVERHEAD_MS = 30;
    static final int DEFAULT_MOVES_TO_GO = 30;
    private static final int OVERHEAD_REMAINING_DIVISOR = 10;   // overhead never exceeds 1/10 of the time left
    private static final int INCREMENT_NUMERATOR = 3;            // spend 3/4 of the increment
    private static final int INCREMENT_DENOMINATOR = 4;

    private TimeManager() {}

    public static long allocateMs(long remainingMs, long incMs, Integer movesToGo, Long movetimeMs, long overheadMs) {
        final long cap = 1_000_000_000L;   // clamp inputs so the arithmetic below cannot overflow
        overheadMs = Math.max(0, Math.min(cap, overheadMs));
        incMs = Math.max(0, Math.min(cap, incMs));
        if (movetimeMs != null)
            return Math.max(0, Math.max(0, Math.min(cap, movetimeMs)) - overheadMs);

        long remaining = Math.max(0, Math.min(cap, remainingMs));
        int mtg = (movesToGo != null && movesToGo > 0) ? movesToGo : DEFAULT_MOVES_TO_GO;
        long overhead = Math.min(overheadMs, remaining / OVERHEAD_REMAINING_DIVISOR);

        long budget = remaining / mtg + incMs * INCREMENT_NUMERATOR / INCREMENT_DENOMINATOR;
        budget = Math.min(budget, remaining / 2);
        budget -= overhead;
        budget = Math.max(budget, 1);
        return Math.min(budget, Math.max(0, remaining - overhead));
    }
}
