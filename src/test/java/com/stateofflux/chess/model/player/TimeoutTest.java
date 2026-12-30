package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.Game;
import com.stateofflux.chess.model.Move;
import com.stateofflux.chess.model.PlayerColor;
import com.stateofflux.chess.model.TranspositionTable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
class TimeoutTest {
    private static final long DEADLINE_NODES = 5_000;
    private static final long INITIAL_INCREMENT_MINUTES = 5;
    private static final int UNREACHABLE_DEPTH = 30;      // only a deadline can stop a search this deep
    private static final int SEARCH_DEPTH = 3;
    private static final int NODE_COUNT_FLOOR = 1_000;    // depth 3 completes: far more than one check interval
    private static final long EXPECTED_DEFAULT_INCREMENT_SECONDS = 5;
    private static final long SHORT_BUDGET_MS = 100;
    private static final long PROMPT_RETURN_LIMIT_MS = 2_000;
    private static final int CHECK_INTERVAL_SLACK = 64;
    private static final int SINGLE_MOVE_SEARCH_DEPTH = 6;
    private static final int HASH_MB = 16;
    private static final int SMALLER_HASH_MB = 8;

    private static final String MIDDLEGAME = "r1bq1rk1/pp2bppp/2n1pn2/2pp4/3P1B2/2PBPN2/PP1N1PPP/R2QK2R w KQ - 0 8";

    @Test void timeoutFiresWithinOneCheckIntervalOfTheDeadline() {
        long deadlineNodes = DEADLINE_NODES;
        AtomicReference<AlphaBetaPlayerWithTT> ref = new AtomicReference<>();
        // fake clock: 0 until the search has visited deadlineNodes nodes, then far past the allocation
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator(),
            TimeUnit.MINUTES.toNanos(INITIAL_INCREMENT_MINUTES),
            () -> ref.get() != null && ref.get().getNodesVisited() >= deadlineNodes ? TimeUnit.HOURS.toNanos(1) : 0L);
        ref.set(player);
        player.setSearchDepth(UNREACHABLE_DEPTH);
        player.setIncrement(TimeUnit.SECONDS.toNanos(1));

        Move m = player.getNextMove(new Game(MIDDLEGAME));

        assertThat(m).isNotNull();
        assertThat(player.getNodesVisited())
            .isGreaterThanOrEqualTo((int) deadlineNodes)
            .isLessThanOrEqualTo((int) deadlineNodes + AlphaBetaPlayerWithTT.TIME_CHECK_INTERVAL + CHECK_INTERVAL_SLACK);
    }

    @Test void noDeadlineNeverTimesOut() {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator(),
            TimeUnit.MINUTES.toNanos(INITIAL_INCREMENT_MINUTES), () -> Long.MAX_VALUE / 2);
        player.setSearchDepth(SEARCH_DEPTH);
        player.setNoDeadline();
        assertThat(player.getIncrement()).isEqualTo(Timer.NO_DEADLINE);
        player.getNextMove(new Game(MIDDLEGAME));
        // depth 3 completes: far more than one check interval of nodes
        assertThat(player.getNodesVisited()).isGreaterThan(NODE_COUNT_FLOOR);
    }

    @Test void unsetIncrementKeepsFiveSecondDefault() {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        assertThat(player.getIncrement()).isEqualTo(TimeUnit.SECONDS.toNanos(EXPECTED_DEFAULT_INCREMENT_SECONDS));
    }

    @Test void hundredMillisecondBudgetReturnsPromptly() {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        player.setSearchDepth(UNREACHABLE_DEPTH);
        player.setIncrement(TimeUnit.SECONDS.toNanos(1));
        player.getNextMove(new Game(MIDDLEGAME));   // warm-up (JIT)

        player.setIncrement(TimeUnit.MILLISECONDS.toNanos(SHORT_BUDGET_MS));
        long start = System.nanoTime();
        player.getNextMove(new Game(MIDDLEGAME));
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        // Wall-clock, so the bound is loose to survive GC and CI contention. Without a working
        // deadline a depth-30 search runs for minutes, so 2 s still catches a broken timeout.
        assertThat(elapsedMs).isLessThan(PROMPT_RETURN_LIMIT_MS);
    }

    @Test void singleLegalMoveIsReturnedWithoutSearching() {
        String fen = "7k/5K2/8/8/8/8/8/R7 b - - 0 1";   // black to move: only Kh7
        Game game = new Game(fen);
        assertThat(game.generateMoves()).hasSize(1);
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, new PestoEvaluator());
        player.setSearchDepth(SINGLE_MOVE_SEARCH_DEPTH);

        Move m = player.getNextMove(game);

        assertThat(m.toLongSan()).isEqualTo(game.generateMoves().get(0).toLongSan());
        assertThat(player.getPrincipalVariation()).hasSize(1);
        assertThat(player.getNodesVisited()).isZero();
    }

    @Test void settingSameHashSizeKeepsTheTable() {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        player.setHashInMb(HASH_MB);
        TranspositionTable before = player.getTranspositionTable();
        player.setHashInMb(HASH_MB);
        assertThat(player.getTranspositionTable()).isSameAs(before);
        player.setHashInMb(SMALLER_HASH_MB);
        assertThat(player.getTranspositionTable()).isNotSameAs(before);
    }
}
