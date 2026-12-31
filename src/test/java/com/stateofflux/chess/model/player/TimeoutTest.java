package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.Game;
import com.stateofflux.chess.model.Move;
import com.stateofflux.chess.model.PlayerColor;
import com.stateofflux.chess.model.TranspositionTable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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

    private static final int DEPTH_ONE = 1;
    private static final long DEEP_ENDING_DEADLINE_NODES = 1_026_488;   // lands inside a depth-90 iteration
    private static final int UNREACHABLE_DEPTH_IN_ENDINGS = 100;
    private static final int UNWIND_NODES_PER_PLY = 2;   // after a timeout: the first move, then the move that sees it and stops
    private static final String KIWIPETE = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1";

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

    @Test void deadlineBeforeDepthOneCompletesStillPlaysALegalMove() {
        // A full depth-1 search here visits more nodes than one check interval, so the first clock check
        // lands inside depth 1.
        AlphaBetaPlayerWithTT full = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        full.setSearchDepth(DEPTH_ONE);
        full.setNoDeadline();
        full.getNextMove(new Game(KIWIPETE));
        assertThat(full.getNodesVisited()).isGreaterThan(AlphaBetaPlayerWithTT.TIME_CHECK_INTERVAL);

        // fake clock: 0 when the countdown starts, an hour later at every check after that
        AtomicBoolean started = new AtomicBoolean();
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator(),
            TimeUnit.MINUTES.toNanos(INITIAL_INCREMENT_MINUTES),
            () -> started.getAndSet(true) ? TimeUnit.HOURS.toNanos(1) : 0L);
        player.setSearchDepth(DEPTH_ONE);
        player.setIncrement(TimeUnit.SECONDS.toNanos(1));
        Game game = new Game(KIWIPETE);

        Move m = player.getNextMove(game);

        assertThat(player.getNodesVisited()).isLessThan(full.getNodesVisited());   // depth 1 did not finish
        assertThat(m).isNotNull();
        assertThat(game.generateMoves().stream().map(Move::toLongSan)).contains(m.toLongSan());
        assertThat(player.getPrincipalVariation()).containsExactly(m);
        assertThat(game.asFen()).isEqualTo(new Game(KIWIPETE).asFen());   // the interrupted search unwound
    }

    @Test void deadlinePassingBetweenIterationsStartsNoNewIteration() {
        AlphaBetaPlayerWithTT full = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        full.setSearchDepth(DEPTH_ONE);
        full.setNoDeadline();
        full.getNextMove(new Game(KIWIPETE));
        int depthOneNodes = full.getNodesVisited();
        // Depth 1's last node must not land on a clock check, or the check inside depth 1 would fire first.
        assertThat(depthOneNodes % AlphaBetaPlayerWithTT.TIME_CHECK_INTERVAL).isNotZero();

        // fake clock: the deadline passes exactly when depth 1 completes
        AtomicReference<AlphaBetaPlayerWithTT> ref = new AtomicReference<>();
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator(),
            TimeUnit.MINUTES.toNanos(INITIAL_INCREMENT_MINUTES),
            () -> ref.get() != null && ref.get().getNodesVisited() >= depthOneNodes ? TimeUnit.HOURS.toNanos(1) : 0L);
        ref.set(player);
        player.setSearchDepth(UNREACHABLE_DEPTH);
        player.setIncrement(TimeUnit.SECONDS.toNanos(1));
        Game game = new Game(KIWIPETE);
        String before = game.asFen();

        Move m = player.getNextMove(game);

        assertThat(player.getNodesVisited()).isEqualTo(depthOneNodes);   // no depth-2 node was searched
        assertThat(m.toLongSan()).isEqualTo(full.getPrincipalVariation().get(0).toLongSan());
        assertThat(game.asFen()).isEqualTo(before);
    }

    @Test void searchStopsPromptlyOnceTheDeadlinePasses() {
        // A pawn ending searched to depth ~90, with a game history behind it. Before the search stopped at the
        // deadline, each node kept searching its first move and null move in full; here that ran 798 nodes past
        // the deadline (in tournament games, up to 2.3 s). Now each level of the unwind visits at most two nodes.
        Game game = new Game("8/8/8/8/6k1/5p2/8/6K1 b - - 7 88");
        for (String uci : new String[] {"g4h3", "g1f2", "h3h4", "f2g1", "h4g4", "g1f2", "g4h3", "f2g1", "h3g4"})
            game.move(game.generateMoves().stream().filter(m -> m.toLongSan().equals(uci)).findFirst().orElseThrow());
        AtomicReference<AlphaBetaPlayerWithTT> ref = new AtomicReference<>();
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(game.getActivePlayerColor(), new PestoEvaluator(),
            TimeUnit.MINUTES.toNanos(INITIAL_INCREMENT_MINUTES),
            () -> ref.get() != null && ref.get().getNodesVisited() >= DEEP_ENDING_DEADLINE_NODES ? TimeUnit.HOURS.toNanos(1) : 0L);
        ref.set(player);
        player.setSearchDepth(UNREACHABLE_DEPTH_IN_ENDINGS);
        player.setIncrement(TimeUnit.SECONDS.toNanos(1));

        player.getNextMove(game);

        assertThat((long) player.getNodesVisited()).isGreaterThanOrEqualTo(DEEP_ENDING_DEADLINE_NODES);   // the deadline was reached
        assertThat(player.getNodesVisited() - DEEP_ENDING_DEADLINE_NODES)
            .isLessThanOrEqualTo(AlphaBetaPlayerWithTT.TIME_CHECK_INTERVAL + UNWIND_NODES_PER_PLY * AlphaBetaPlayerWithTT.MAX_PLY);
    }

    @Test void noLegalMoveReturnsNull() {
        Game mated = new Game("7k/7Q/6K1/8/8/8/8/8 b - - 0 1");   // black is checkmated
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, new PestoEvaluator());
        player.setSearchDepth(SEARCH_DEPTH);

        assertThat(player.getNextMove(mated)).isNull();
        assertThat(player.getPrincipalVariation()).isEmpty();

        Game stalemate = new Game("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1");   // black to move, not in check, no move
        String before = stalemate.asFen();
        assertThat(player.getNextMove(stalemate)).isNull();
        assertThat(stalemate.asFen()).isEqualTo(before);
    }
}
