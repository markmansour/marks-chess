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
    private static final String MIDDLEGAME = "r1bq1rk1/pp2bppp/2n1pn2/2pp4/3P1B2/2PBPN2/PP1N1PPP/R2QK2R w KQ - 0 8";

    @Test void timeoutFiresWithinOneCheckIntervalOfTheDeadline() {
        long deadlineNodes = 5_000;
        AtomicReference<AlphaBetaPlayerWithTT> ref = new AtomicReference<>();
        // fake clock: 0 until the search has visited deadlineNodes nodes, then far past the allocation
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator(),
            TimeUnit.MINUTES.toNanos(5),
            () -> ref.get() != null && ref.get().getNodesVisited() >= deadlineNodes ? TimeUnit.HOURS.toNanos(1) : 0L);
        ref.set(player);
        player.setSearchDepth(30);
        player.setIncrement(TimeUnit.SECONDS.toNanos(1));

        Move m = player.getNextMove(new Game(MIDDLEGAME));

        assertThat(m).isNotNull();
        assertThat(player.getNodesVisited())
            .isGreaterThanOrEqualTo((int) deadlineNodes)
            .isLessThanOrEqualTo((int) deadlineNodes + AlphaBetaPlayerWithTT.TIME_CHECK_INTERVAL + 64);
    }

    @Test void noDeadlineNeverTimesOut() {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator(),
            TimeUnit.MINUTES.toNanos(5), () -> Long.MAX_VALUE / 2);
        player.setSearchDepth(3);
        player.setNoDeadline();
        assertThat(player.getIncrement()).isEqualTo(Timer.NO_DEADLINE);
        player.getNextMove(new Game(MIDDLEGAME));
        // depth 3 completes: far more than one check interval of nodes
        assertThat(player.getNodesVisited()).isGreaterThan(1_000);
    }

    @Test void unsetIncrementKeepsFiveSecondDefault() {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        assertThat(player.getIncrement()).isEqualTo(TimeUnit.SECONDS.toNanos(5));
    }

    @Test void hundredMillisecondBudgetReturnsPromptly() {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        player.setSearchDepth(30);
        player.setIncrement(TimeUnit.SECONDS.toNanos(1));
        player.getNextMove(new Game(MIDDLEGAME));   // warm-up (JIT)

        player.setIncrement(TimeUnit.MILLISECONDS.toNanos(100));
        long start = System.nanoTime();
        player.getNextMove(new Game(MIDDLEGAME));
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        // Wall-clock, so the bound is loose to survive GC and CI contention. Without a working
        // deadline a depth-30 search runs for minutes, so 2 s still catches a broken timeout.
        assertThat(elapsedMs).isLessThan(2_000);
    }

    @Test void singleLegalMoveIsReturnedWithoutSearching() {
        String fen = "7k/5K2/8/8/8/8/8/R7 b - - 0 1";   // black to move: only Kh7
        Game game = new Game(fen);
        assertThat(game.generateMoves()).hasSize(1);
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, new PestoEvaluator());
        player.setSearchDepth(6);

        Move m = player.getNextMove(game);

        assertThat(m.toLongSan()).isEqualTo(game.generateMoves().get(0).toLongSan());
        assertThat(player.getPrincipalVariation()).hasSize(1);
        assertThat(player.getNodesVisited()).isZero();
    }

    @Test void settingSameHashSizeKeepsTheTable() {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        player.setHashInMb(16);
        TranspositionTable before = player.getTranspositionTable();
        player.setHashInMb(16);
        assertThat(player.getTranspositionTable()).isSameAs(before);
        player.setHashInMb(8);
        assertThat(player.getTranspositionTable()).isNotSameAs(before);
    }
}
