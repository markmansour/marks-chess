package com.stateofflux.chess;

import com.stateofflux.chess.model.PlayerColor;
import com.stateofflux.chess.model.player.AlphaBetaPlayerWithTT;
import com.stateofflux.chess.model.FenString;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")  // positions and moves repeat across tests
class AppTest {
    private static final int MIN_BESTMOVES_FOR_GO_FORMS = 6;
    private static final String UCI_LOGGER_NAME = "UCI_Logger";
    private static final String NAME_ATTRIBUTE = "name";
    private static final int MIN_BESTMOVES_AFTER_MALFORMED = 4;
    private static final int HASH_REQUEST_MB = 100;
    private static final int HASH_REQUEST_ROUNDED_MB = 64;
    private static final int HASH_REQUEST_HUGE_MB = 100000;
    private static final int HASH_MAX_MB = 256;
    private static final int HASH_EXACT_MB = 16;
    private static final int HASH_SECOND_MB = 32;
    private static final int ENTRIES_FOR_64_MB = 2_097_152;   // largest power of two with entries * 24 bytes <= 64 MB
    private static final int ENTRIES_FOR_32_MB = 1_048_576;

    InputStream sysInBackup;
    PrintStream sysOutBackup;
    OutputStream baos;

    @BeforeEach
    public void backupSystemsInOut() {
        sysInBackup = System.in;
        sysOutBackup = System.out;

        baos = new ByteArrayOutputStream();
        @SuppressWarnings("PMD.CloseResource")  // becomes System.out; restored in @AfterEach
        PrintStream ps = new PrintStream(baos, false, StandardCharsets.UTF_8);
        System.setOut(ps);
    }

    @AfterEach
    public void restoreDefaultSystemInOut() {
        System.setIn(sysInBackup);
        System.setOut(sysOutBackup);
    }

    @Test public void playersAreConstructedWithMatchingColors() throws ClassNotFoundException, InvocationTargetException, NoSuchMethodException, InstantiationException, IllegalAccessException {
        AppArgs aa = new AppArgs();
        App app = new App(aa);

        assertThat(app.getWhitePlayer().getColor()).isEqualTo(PlayerColor.WHITE);
        assertThat(app.getBlackPlayer().getColor()).isEqualTo(PlayerColor.BLACK);
    }

    @Test public void testUciInterface() throws ClassNotFoundException, InvocationTargetException, NoSuchMethodException, InstantiationException, IllegalAccessException {
        AppArgs aa = new AppArgs();
        App app = new App(aa);

        String data = "uci\n" + "quit\n";
        ByteArrayInputStream testIn = new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8));
        System.setIn(testIn);

        app.uciLoop();
        String output = new String(((ByteArrayOutputStream) baos).toByteArray(), StandardCharsets.UTF_8);
        assertThat(output).contains("uciok");
    }

    @Test public void isReady() throws ClassNotFoundException, InvocationTargetException, NoSuchMethodException, InstantiationException, IllegalAccessException {
        AppArgs aa = new AppArgs();
        App app = new App(aa);

        String data =
            "uci\n" +
                "isready\n" +
                "quit\n";
        ByteArrayInputStream testIn = new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8));
        System.setIn(testIn);

        app.uciLoop();
        String output = new String(((ByteArrayOutputStream) baos).toByteArray(), StandardCharsets.UTF_8);
        assertThat(output).contains("readyok");
    }

    @Test public void goWinc() throws ClassNotFoundException, InvocationTargetException, NoSuchMethodException, InstantiationException, IllegalAccessException {
        AppArgs aa = new AppArgs();
        aa.whiteStrategy = "AlphaBetaPlayerWithTT";
        aa.blackStrategy = "AlphaBetaPlayerWithTT";
        App app = new App(aa);

        String data =
            "uci\n" +
                "isready\n" +
                "go wtime 19636 btime 20000 movestogo 40\n" +
                "quit\n";
        ByteArrayInputStream testIn = new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8));
        System.setIn(testIn);

        app.uciLoop();
        String output = new String(((ByteArrayOutputStream) baos).toByteArray(), StandardCharsets.UTF_8);
        assertThat(output).contains("readyok");
    }



    private App ttApp() throws Exception {
        AppArgs aa = new AppArgs();
        aa.whiteStrategy = "AlphaBetaPlayerWithTT";
        aa.blackStrategy = "AlphaBetaPlayerWithTT";
        return new App(aa);
    }

    private String run(App app, String commands) {
        System.setIn(new ByteArrayInputStream((commands + "quit\n").getBytes(StandardCharsets.UTF_8)));
        app.uciLoop();
        return new String(((ByteArrayOutputStream) baos).toByteArray(), StandardCharsets.UTF_8);
    }

    @Test public void consecutivePositionResetsDoNotReallocateTheTranspositionTable() throws Exception {
        App app = ttApp();
        var white = (AlphaBetaPlayerWithTT) app.getWhitePlayer();
        var black = (AlphaBetaPlayerWithTT) app.getBlackPlayer();
        app.resetGame(FenString.INITIAL_BOARD);
        var w = white.getTranspositionTable();
        var b = black.getTranspositionTable();
        app.resetGame(FenString.INITIAL_BOARD);
        app.resetGame(FenString.INITIAL_BOARD);
        assertThat(white.getTranspositionTable()).isSameAs(w);
        assertThat(black.getTranspositionTable()).isSameAs(b);
    }

    @Test public void goFormsDoNotCrash() throws Exception {
        App app = ttApp();
        String out = run(app, "uci\nposition startpos\ngo\ngo infinite\ngo depth 3\ngo movetime 100\n"
            + "go wtime 1000 btime 1000\ngo wtime 5000 winc 100 movestogo 1\n");
        assertThat(out.split("bestmove", -1).length - 1).isGreaterThanOrEqualTo(MIN_BESTMOVES_FOR_GO_FORMS);
        assertThat(app.getWhitePlayer().getSearchDepth()).isEqualTo(2);   // depth override restored
    }

    @Test public void positionFenIsUsed() throws Exception {
        // black's only move is Kh7
        String out = run(ttApp(), "position fen 7k/5K2/8/8/8/8/8/R7 b - - 0 1\ngo depth 3\n");
        assertThat(out).contains("bestmove h8h7");
    }

    @Test public void positionFenWithMovesIsUsed() throws Exception {
        // after Kh7, Rh1 is mate
        String out = run(ttApp(), "position fen 7k/5K2/8/8/8/8/8/R7 b - - 0 1 moves h8h7\ngo depth 3\n");
        assertThat(out).contains("bestmove a1h1");
    }

    @Test public void malformedPositionCommandsDoNotKillTheLoop() throws Exception {
        String out = run(ttApp(), "position fen moves\ngo depth 1\n"
            + "position startpos moves x\ngo depth 1\n"
            + "position startpos moves e9e5\ngo depth 1\n"
            + "position fen 7k/5K2/8/8/8/8/8/R7 b - - 0 1 moves h8h7 zz a1h1\ngo depth 3\n");
        assertThat(out.split("bestmove", -1).length - 1).isGreaterThanOrEqualTo(MIN_BESTMOVES_AFTER_MALFORMED);
        assertThat(out).contains("bestmove a1h1");   // moves after the bad one are ignored
    }

    @Test public void illegalMoveIsNotPlayed() throws Exception {
        // e2e5 is illegal: the position stays at the start, so white is to move
        String out = run(ttApp(), "position startpos moves e2e5\ngo depth 1\n");
        assertThat(out).contains("illegal move 'e2e5'");
        assertThat(out).containsPattern("bestmove [a-h][12][a-h][34]");
    }

    @Test public void lowerCasePromotionMakesAWhiteQueen() throws Exception {
        // a8a1 is only legal if a7a8q produced a white queen
        String out = run(ttApp(), "position fen 8/P6k/8/8/8/8/7K/8 w - - 0 1 moves a7a8q h7h6 a8a1\ngo depth 1\n");
        assertThat(out).doesNotContain("illegal move");
    }

    @Test public void bestmovePromotionIsLowerCase() throws Exception {
        String out = run(ttApp(), "position fen 8/P6k/8/8/8/8/7K/8 w - - 0 1\ngo depth 1\n");
        assertThat(out).contains("bestmove a7a8q");
    }

    @Test public void uciAdvertisesHashAndMoveOverhead() throws Exception {
        String out = run(ttApp(), "uci\n");
        assertThat(out).contains("option name Hash type spin default 16 min 1 max 256");
        assertThat(out).contains("option name Move Overhead type spin default 30 min 0 max 5000");
    }

    @Test public void hashOptionRoundsDownToPowerOfTwoAndClamps() {
        assertThat(App.normalizeHashMb(HASH_REQUEST_MB)).isEqualTo(HASH_REQUEST_ROUNDED_MB);
        assertThat(App.normalizeHashMb(0)).isEqualTo(1);
        assertThat(App.normalizeHashMb(HASH_REQUEST_HUGE_MB)).isEqualTo(HASH_MAX_MB);
        assertThat(App.normalizeHashMb(HASH_EXACT_MB)).isEqualTo(HASH_EXACT_MB);
    }

    @Test public void setoptionHashResizesOnceAndMoveOverheadParses() throws Exception {
        App app = ttApp();
        var white = (AlphaBetaPlayerWithTT) app.getWhitePlayer();
        run(app, "setoption name Move Overhead value 50\nsetoption name Hash value 100\nposition startpos\n");
        assertThat(white.getTtHashSize()).isEqualTo(ENTRIES_FOR_64_MB);
    }

    @Test public void setoptionHashAppliesWithoutAnotherPosition() throws Exception {
        App app = ttApp();
        var black = (AlphaBetaPlayerWithTT) app.getBlackPlayer();
        run(app, "position startpos\nsetoption name Hash value 32\n");
        assertThat(black.getTtHashSize()).isEqualTo(ENTRIES_FOR_32_MB);
    }

    @Test public void bothPlayersShareOneTranspositionTable() throws Exception {
        App app = ttApp();
        var white = (AlphaBetaPlayerWithTT) app.getWhitePlayer();
        var black = (AlphaBetaPlayerWithTT) app.getBlackPlayer();
        assertThat(black.getTranspositionTable()).isSameAs(white.getTranspositionTable());
        run(app, "setoption name Hash value " + HASH_SECOND_MB + "\nposition startpos\n");
        assertThat(black.getTranspositionTable()).isSameAs(white.getTranspositionTable());
        assertThat(white.getTtHashSize()).isEqualTo(ENTRIES_FOR_32_MB);
    }

    @Test public void goWithNoLegalMoveAnswersTheNullMoveAndKeepsRunning() throws Exception {
        // black is checkmated; the loop must answer and then serve the next search
        String out = run(ttApp(), "position fen 7k/7Q/6K1/8/8/8/8/8 b - - 0 1\ngo depth 3\n"
            + "position startpos\ngo depth 1\n");
        assertThat(out).contains("bestmove 0000");
        assertThat(out).containsPattern("bestmove [a-h][12][a-h][34]");
    }

    @Test public void productionLoggingPrintsEachUciLineOnce() throws Exception {
        // An additive UCI_Logger also writes every line through the root console appender, timestamped.
        var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        try (InputStream in = App.class.getResourceAsStream("/logback.xml")) {
            assertThat(in).isNotNull();
            var loggers = factory.newDocumentBuilder().parse(in).getElementsByTagName("logger");
            String additivity = null;
            for (int i = 0; i < loggers.getLength(); i++) {
                var e = (org.w3c.dom.Element) loggers.item(i);
                if (UCI_LOGGER_NAME.equals(e.getAttribute(NAME_ATTRIBUTE)))
                    additivity = e.getAttribute("additivity");
            }
            assertThat(additivity).isEqualTo("false");
        }
    }
}
