package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.Game;
import com.stateofflux.chess.model.Move;
import com.stateofflux.chess.model.PlayerColor;
import com.stateofflux.chess.model.TranspositionTable;
import org.junit.jupiter.api.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.lang.invoke.MethodHandles;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")  // positions and moves repeat across tests
class AlphaBetaPlayerWithTTTest {
    private static final int UNLIMITED_DEPTH = 100;   // effectively "search until the clock stops it"
    private static final int HIGH_DEBUG_SEARCH_DEPTH = 200;
    private static final long LONG_INCREMENT_SECONDS = 5;
    private static final int SEARCH_DEPTH = 4;
    private static final int DEPTH_3 = 3;
    private static final int DEPTH_4 = 4;
    private static final int DEPTH_5 = 5;
    private static final int BYTES_PER_MB = 1024 * 1024;
    private static final int BYTES_PER_TT_SLOT = 8;

    final static Logger logger = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());

    @BeforeEach
    public void setUp() {
        // change test logging level from DEBUG to INFO (it's too noisy for full game tests).
        // ((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)).setLevel(Level.INFO);
        // ((ch.qos.logback.classic.Logger) LoggerFactory.getLogger("UCI_Logger")).setLevel(Level.WARN);
    }

    // useful for debugging
    // Pesto is likely to win, but not guaranteed, therefore don't make this a mandatory test
    @Tag("DebugTest")  // opt-in: mvn test -Dtest.groups=DebugTest -Dtest.excludedGroups=
    @Test public void simpleVsPesto() {
        Game game = new Game();

        Evaluator simpleEvaluator = new SimpleEvaluator();
        AlphaBetaPlayerWithTT one = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, simpleEvaluator);
        one.setSearchDepth(UNLIMITED_DEPTH);
        one.setIncrement(TimeUnit.SECONDS.toNanos(LONG_INCREMENT_SECONDS));

        Evaluator pestoEvaluator = new PestoEvaluator();
        AlphaBetaPlayerWithTT two = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, pestoEvaluator);
        two.setSearchDepth(UNLIMITED_DEPTH);
        two.setIncrement(TimeUnit.SECONDS.toNanos(1));

        game.play(one, two);
        game.printOccupied();

        assertThat(game.isOver()).isTrue();
        assertThat(game.isCheckmated()).isTrue();

        // assert that SimpleEvaluator will win over PestoEvaluator.
        assertThat(game.getActivePlayerColor().isBlack()).isTrue();  // white moved last and created the mate.
    }

    @Test public void testWinningAndTurnCombinations() {
        String whiteWinningWhiteTurn = "5B1k/8/3B4/3NNBQ1/2BKP3/8/PPP2P1P/R6R w - -";
        String blackWinningBlackTurn = "r6r/p1p2ppp/8/3pkb2/1qbnn3/4b3/8/K1b5 b - -";

        Evaluator evaluator = new SimpleEvaluator();
        AlphaBetaPlayerWithTT white = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, evaluator);
        AlphaBetaPlayerWithTT black = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, evaluator);
        Game game;

        Move nextMove;
        int i;
        int max = SEARCH_DEPTH;

        game = new Game(whiteWinningWhiteTurn);
        for(i = 1; i <= max; i++) {
            MDC.put("ply", String.format("whiteWinningWhiteTurn-%d", i));
            white.setSearchDepth(i);
            nextMove = white.getNextMove(game);
            assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.
        }

        game = new Game(blackWinningBlackTurn);
        for(i = 1; i <= max; i++) {
            MDC.put("ply", String.format("blackWinningBlackTurn-%d", i));
            black.setSearchDepth(i);
            nextMove = black.getNextMove(game);
            assertThat(nextMove.toLongSan()).containsAnyOf("d4c2", "b4b2");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.
        }
    }


    @Test public void botchedMove() {
        Game game = new Game("5B1k/8/3B4/3NNBQ1/2BKP3/8/PPP2P1P/R6R w - -");
        Evaluator evaluator = new SimpleEvaluator();
        AlphaBetaPlayerWithTT white = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, evaluator);
        Move nextMove;
        int i;

        i = 1;
        MDC.put("ply", "debug1");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.
        i = 2;
        MDC.put("ply", "debug2");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.

        i = DEPTH_3;
        MDC.put("ply", "debug3");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.

        i = DEPTH_4;
        MDC.put("ply", "debug4");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.

        i = DEPTH_5;
        MDC.put("ply", "debug5");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.
    }

    @Test void oddNumberedMovesAreBad() {
        Game game = new Game();
        Evaluator evaluator = new SimpleEvaluator();
        AlphaBetaPlayerWithTT white = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, evaluator);
        Move nextMove;
        int i;
/*

        i = 1;
        MDC.put("ply", "debug1");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.
        i = 2;
        MDC.put("ply", "debug2");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.

        i = 3;
        MDC.put("ply", "debug3");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.

        i = 4;
        MDC.put("ply", "debug4");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        assertThat(nextMove.toLongSan()).containsAnyOf("e5f7", "g5g7");  // is coming back as f8g7, but e5f7 wins the game.  This works for standard AlphaBetaPlayer.
*/

        i = DEPTH_5;
        MDC.put("ply", "debug5");
        white.setSearchDepth(i);
        nextMove = white.getNextMove(game);
        // any sound first move: centre pawns or a knight toward the centre
        assertThat(nextMove.toLongSan()).isIn("e2e4", "d2d4", "c2c4", "g1f3", "b1c3");
    }

    // For debugging
    @Tag("DebugTest")  // opt-in: mvn test -Dtest.groups=DebugTest -Dtest.excludedGroups=
    @Test public void forDebugging() {
        Game game = new Game();
        Evaluator evaluator = new SimpleEvaluator();

        AlphaBetaPlayerWithTT white = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, evaluator);
        white.setIncrement(TimeUnit.SECONDS.toNanos(LONG_INCREMENT_SECONDS));  // 1 second
        white.setSearchDepth(UNLIMITED_DEPTH);

        AlphaBetaPlayerWithTT black = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, evaluator);
        black.setIncrement(TimeUnit.SECONDS.toNanos(LONG_INCREMENT_SECONDS));  // 1 second
        black.setSearchDepth(HIGH_DEBUG_SEARCH_DEPTH);

        Move bestMove = white.getNextMove(game);
        logger.info("Best move is: {}", bestMove);  // this should NOT be h1g1 or a1b1
    }

    @Test public void testSettingOfHashSize() {
        Evaluator evaluator = new SimpleEvaluator();
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, evaluator);
        int initialHashSize = player.getTtHashSize();
        int mbToEntries = BYTES_PER_MB / BYTES_PER_TT_SLOT;
        assertThat(initialHashSize).isEqualTo(TranspositionTable.DEFAULT_HASH_SIZE_IN_MB * mbToEntries);
        int resizedMb = TranspositionTable.DEFAULT_HASH_SIZE_IN_MB * HASH_RESIZE_FACTOR;  // differs from the default, so the table is rebuilt
        player.setHashInMb(resizedMb);
        assertThat(player.getTtHashSize()).isEqualTo(resizedMb * mbToEntries);
    }

    @Test public void addressBlunder() {
        Game game = new Game("2kr2nr/pp3ppp/2p5/2P1nb2/4q3/7P/PPP1BPP1/R1BQK1NR b - - 0 16");

        Evaluator evaluator = new SimpleEvaluator();
        AlphaBetaPlayerWithTT white = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, evaluator);
        Player black = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, evaluator);

        white.setIncrement(TimeUnit.SECONDS.toNanos(LONG_INCREMENT_SECONDS));  // 1 second
        white.setSearchDepth(HIGH_DEBUG_SEARCH_DEPTH);

        Move bestMove = black.getNextMove(game);
        logger.info("Best move is: {}", bestMove);
        assertThat(bestMove.toLongSan()).isEqualTo("d8d1");
    }


        @Test public void transpositionTableIsUsed() {
            Game game = new Game();
            Evaluator evaluator = new SimpleEvaluator();
            AlphaBetaPlayerWithTT one = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, evaluator);
            one.setSearchDepth(SEARCH_DEPTH);

            one.getNextMove(game);

            assertThat(one.getTableHits()).isNotZero();
        }

    // Any factor other than 1 makes setHashInMb rebuild the table.
    private static final int HASH_RESIZE_FACTOR = 2;

    // Deep enough that the search sees a8b8 achieves nothing.
    private static final int BLUNDER_CHECK_DEPTH = 8;

    @Nested
    class Blunders {
        // no longer blunder
        @Test public void uselessRookMove() {
            Game game = new Game("r1bqkbnr/pppppppp/8/8/3nP3/2N2N2/PPPP1PPP/R1BQKB1R b KQkq -");

            Evaluator evaluator = new SimpleEvaluator();
            // AlphaBetaPlayerWithTT white = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, evaluator);
            Player black = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, evaluator);

            black.setNoDeadline();
            black.setSearchDepth(BLUNDER_CHECK_DEPTH);  // fixed depth: deterministic and fast, unlike a time limit

            Move bestMove = black.getNextMove(game);
            logger.info("Best move is: {}", bestMove);
            assertThat(bestMove.toLongSan()).isNotEqualTo("a8b8");
        }
    }


    // For debugging
    @Tag("DebugTest")  // opt-in: mvn test -Dtest.groups=DebugTest -Dtest.excludedGroups=
    @SuppressWarnings("PMD.SystemPrintln")  // manual debugging aid
    @Test public void tryItOut() {
        Game game = new Game();
        Evaluator evaluator = new ChessAIEvaluator();

        AlphaBetaPlayerWithTT white = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, evaluator);
        white.setSearchDepth(SEARCH_DEPTH);

        game.moveLongNotation("g1h3");
        game.moveLongNotation("c7c6");
        game.moveLongNotation("h3g1");
        game.moveLongNotation("d8a5");

        System.out.println(evaluator.evaluate(game, 0));
    }
}