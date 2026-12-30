package com.stateofflux.chess.model.player;

/**
 * The parsed arguments of a UCI {@code go} command. Absent values are null. Tokens that take a
 * value: wtime btime winc binc movestogo movetime depth nodes. {@code infinite} and {@code ponder}
 * take none. {@code nodes} is parsed but not enforced. Unknown tokens are skipped; a value-taking token with a missing or non-numeric value
 * is ignored.
 */
public record GoParams(Long wtime, Long btime, Long winc, Long binc, Integer movesToGo,
                       Long movetime, Integer depth, Long nodes, boolean infinite, boolean ponder) {

    /** @param tokens the whole command split on whitespace, including the leading "go" */
    @SuppressWarnings("checkstyle:ModifiedControlVariable")  // i++ steps past an option's value
    public static GoParams parse(String[] tokens) {
        Long wtime = null, btime = null, winc = null, binc = null, movetime = null, nodes = null;
        Integer movesToGo = null, depth = null;
        boolean infinite = false, ponder = false;

        for (int i = 1; i < tokens.length; i++) {
            String t = tokens[i];
            switch (t) {
                case "infinite" -> infinite = true;
                case "ponder" -> ponder = true;
                case "wtime", "btime", "winc", "binc", "movestogo", "movetime", "depth", "nodes" -> {
                    Long v = (i + 1 < tokens.length) ? parseLong(tokens[i + 1]) : null;
                    if (v == null)
                        continue;
                    i++;
                    switch (t) {
                        case "wtime" -> wtime = v;
                        case "btime" -> btime = v;
                        case "winc" -> winc = v;
                        case "binc" -> binc = v;
                        case "movetime" -> movetime = v;
                        case "nodes" -> nodes = v;
                        case "movestogo" -> movesToGo = (int) Math.min(v, Integer.MAX_VALUE);
                        default -> depth = (int) Math.min(v, Integer.MAX_VALUE);
                    }
                }
                default -> { /* unknown token: ignore */ }
            }
        }
        return new GoParams(wtime, btime, winc, binc, movesToGo, movetime, depth, nodes, infinite, ponder);
    }

    /** Values are clamped to [0, MAX_VALUE] so later arithmetic cannot overflow or go negative. */
    static final long MAX_VALUE = 1_000_000_000L;

    // Checked only after Long.parseLong fails: an integer too long for a long clamps to 0 or MAX_VALUE.
    private static final String OVERFLOW_LOW_REGEX = "-\\d+";
    private static final String OVERFLOW_HIGH_REGEX = "\\+?\\d+";

    private static Long parseLong(String s) {
        try {
            return Math.max(0, Math.min(MAX_VALUE, Long.parseLong(s)));
        } catch (NumberFormatException e) {
            // An integer too long for a long is still a number: clamp it rather than drop it.
            if (s.matches(OVERFLOW_LOW_REGEX)) return 0L;
            if (s.matches(OVERFLOW_HIGH_REGEX)) return MAX_VALUE;
            return null;
        }
    }

    public Long timeFor(boolean white) {
        return white ? wtime : btime;
    }

    public long incrementFor(boolean white) {
        Long inc = white ? winc : binc;
        return inc == null ? 0 : inc;
    }
}
