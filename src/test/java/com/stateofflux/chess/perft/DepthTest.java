package com.stateofflux.chess.perft;

import com.stateofflux.chess.model.FenString;
import com.stateofflux.chess.model.Game;

import one.profiler.AsyncProfiler;
import one.profiler.Events;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.SortedMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

/*
 * See JMH repo for examples on how to use the profiler:
 * https://github.com/openjdk/jmh/tree/master/jmh-samples/src/main/java/org/openjdk/jmh/samples
 *
 * To execute on the command line: mvn test -D groups='PerformanceTest'
 */
@Tag("PerformanceTest")
public class DepthTest {
    private static final int GROUP_D2 = 3;   // regex group numbers in the perftsuite.epd line pattern
    private static final int GROUP_D3 = 4;
    private static final int GROUP_D4 = 5;
    private static final int GROUP_D5 = 6;
    private static final int GROUP_D6 = 7;
    private static final int EPD_LINE_COUNT = 126;

    private static final int DEPTH_3 = 3;
    private static final int DEPTH_4 = 4;
    private static final int DEPTH_5 = 5;
    private static final int DEPTH_6 = 6;
    private static final int DEPTH_7 = 7;

    // Published perft node counts for the starting position.
    private static final int START_NODES_D1 = 20;
    private static final int START_NODES_D2 = 400;
    private static final int START_NODES_D3 = 8902;
    private static final int START_NODES_D4 = 197281;
    private static final int START_NODES_D5 = 4865609;
    private static final int START_NODES_D6 = 119060324;
    private static final long START_NODES_D7 = 3195901860L;

    // Stockfish node counts for the testContextBetweenGames positions.
    private static final int EP_B6_D1_NODES = 22;
    private static final int EP_B6_D2_NODES = 398;
    private static final int EP_B6_D3_NODES = 9432;
    private static final int B7B5_BRANCH_D1_NODES = 22;
    private static final int B7B5_BRANCH_D3_NODES = 9432;
    private static final int AFTER_A4_A5_D2_NODES = 380;
    private static final int AFTER_A4_A6_D3_NODES = 9312;
    private static final int AFTER_A5_B6_D1_NODES = 19;
    private static final long AFTER_A5_D4_NODES = 186257L;

    // Working notes for the DebugTest harness(): the count expected after each move.
    private static final long HARNESS_NODES_AFTER_A2A3 = 106743106;
    private static final long HARNESS_NODES_AFTER_D7D5 = 7937327;
    private static final long HARNESS_NODES_AFTER_A1A2 = 330672;
    private static final long HARNESS_NODES_AFTER_C8H3 = 10896;
    private static final long HARNESS_NODES_AFTER_G1H3 = 455;
    private static final long HARNESS_NODES_AFTER_D8D6 = 19;

    private static final long PROFILER_INTERVAL_NS = 1_000_000;
    private static final int PROFILE_LINES = 100;
    private static final long MILLIS_PER_SECOND = 1000L;

    private static final Logger LOGGER = LoggerFactory.getLogger(DepthTest.class);
    record PerftRecord(String FenString, int d1, int d2, int d3, int d4, int d5, int d6) {}

    private static ArrayList<PerftRecord> perftRecords;
    private static AsyncProfiler asyncProfiler;

    @BeforeAll
    public static void setUp() {
        // from http://www.rocechess.ch/perft.html
        // see Perft-testsuite - http://www.rocechess.ch/perftsuite.zip
        // 126 test cases
        String resourceName = "perftsuite.epd";

        perftRecords = new ArrayList<>();

        try(InputStream contents = DepthTest.class.getClassLoader().getResourceAsStream(resourceName)) {
            assertThat(contents).isNotNull();
            try(BufferedReader reader = new BufferedReader(new InputStreamReader(contents, UTF_8))) {
                String text = reader.readLine();
                while (text != null) {
                    // D6 is optional: kiwipete (line 2) lists only D1-D5, and a required D6 silently dropped it.
                    Pattern p = Pattern.compile("(.+);D1 (\\d+) ;D2 (\\d+) ;D3 (\\d+) ;D4 (\\d+) ;D5 (\\d+)(?: ;D6 (\\d+))?\\s*");
                    Matcher m = p.matcher(text);
                    if (m.matches()) {
                        perftRecords.add(
                            new PerftRecord(
                                m.group(1).strip(),
                                Integer.parseInt(m.group(2)),
                                Integer.parseInt(m.group(GROUP_D2)),
                                Integer.parseInt(m.group(GROUP_D3)),
                                Integer.parseInt(m.group(GROUP_D4)),
                                Integer.parseInt(m.group(GROUP_D5)),
                                m.group(GROUP_D6) == null ? -1 : Integer.parseInt(m.group(GROUP_D6))
                            )
                        );
                    }

                    text = reader.readLine();
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        assertThat(perftRecords).as("every perftsuite.epd line parsed").hasSize(EPD_LINE_COUNT);

    }

    private ArrayList<PerftRecord> perftRecordsSizeOne() {
        return new ArrayList<>(perftRecords.subList(0, 1));
    }

    private ArrayList<PerftRecord> defaultBoard() {
        ArrayList<PerftRecord> list = new ArrayList<>();
        list.add(new PerftRecord(
            FenString.INITIAL_BOARD,
            START_NODES_D1,
            START_NODES_D2,START_NODES_D3,START_NODES_D4,START_NODES_D5,START_NODES_D6
        ));

        return list;
    }

    // 3 runs from IntelliJ - 793ms, 770ms, 921ms
    // Stopped using constructor Game(String FenString) and instead used Game(Game g)
    // 208ms, 207ms, 20ms
    @Test public void firstRecordDepthOne() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(1, perftRecordsSizeOne());

    }

    // 3 runs from IntelliJ - 627ms, 592ms, 529ms
    // Stopped using constructor Game(String FenString) and instead used Game(Game g)
    // 271ms, 207ms, 203ms
    // with undo: 56 ms (2 invalid moves)
    @Test public void firstRecordDepthTwo() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(2, perftRecordsSizeOne());
    }

    // 3 runs from IntelliJ - 15s 527ms, 14s 179ms, 13s 594ms.
    // Stopped using constructor Game(String FenString) and instead used Game(Game g)
    // 6 sec 311 ms, 5 sec 464 ms, 4 sec 809ms
    // with undo: 336 ms (50 invalid moves)
    @Test public void firstRecordDepthThree() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(DEPTH_3, perftRecordsSizeOne());

    }

    // using undo: 2 seconds
    @Test public void firstRecordDepthFour() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(DEPTH_4, perftRecordsSizeOne());

    }


    // TAKES A LONG TIME TO RUN
    // 33 seconds => 4867157 nodes ~= 146 nodes per ms
    // 2922 ms and reviewed 4865609 nodes.  1665163 nodes/second
    @Test public void firstRecordDepthFive() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(DEPTH_5, perftRecordsSizeOne());
    }

    // 1.4 seconds
    @Test public void allEpdExamplesToDepthOfOne() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(1, perftRecords);
    }

    // 11 seconds
    // 600 ms
    @Test public void allEpdExamplesToDepthOfTwo() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(2, perftRecords);
    }

    // 3 mins 41 seconds
    // 2 seconds
    @Test public void allEpdExamplesToDepthOfThree() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(DEPTH_3, perftRecords);
    }

    // after magic bitboards - 20 seconds.
    // after more optimizations - 6.5 seconds
    // 5.5 seconds (34595 nodes/second) - but why so slow?  35% of execution time spent in JVM setup! (1/7/24)
    // 4 seconds
    @Test public void allEpdExamplesToDepthOfFour() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(DEPTH_4, perftRecords);
    }

    @Test public void allEpdExamplesToDepthOfFiv() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(DEPTH_5, perftRecords);
    }

    // about 2 seconds
    @Test public void startingPositionDepthFour() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(DEPTH_4, defaultBoard());
    }

    /*
     NOTE - this method runs faster when the whole test suite is run.

     6d1e0ec - creating a new game for each depth traversal - 1082 nodes/second
     45941 ms and reviewed 4867157 nodes.  105943 nodes/second - added undo to replace cloning the game object to save state. - 1fd28a9
     about 30 seconds with Board.get caching
     about 16 seconds with Piece Cache
     about 14.5 seconds with new Rook moves.
     about 12.5 seconds with all pieces using more bit friendly calcs.
     about 4.1 seconds with the new generateMovesFor logic that uses bitboards to verify if a piece is in check.
     5739 ms and reviewed 4865609 nodes.  836,446 nodes/second (896,886 nodes/second, 824,539 nodes/second)
     4703 ms and reviewed 4865609 nodes.  1034575 nodes/second (1,019,616 nodes/second, 1,128,911 nodes/second) - use ints to represent castling
     3718 ms and reviewed 4865609 nodes.  1308662 nodes/second (1,437,402 and 1,270,725) - en passant uses ints.
     3269 ms and reviewed 4865609 nodes.  1488408 nodes/second - simplified game clock counter (1,433,169 and 1,315,740)
     2454 ms and reviewed 4865609 nodes.  1982725 nodes/second - incremental zobrist key management.
     2317 ms and reviewed 4865609 nodes.  2099960 nodes/second - use clone instead of Arrays.copyOf for Board.getCopyOfBoards
     1853 ms and reviewed 4865609 nodes.  2625800 nodes/second (2,606,110 and 2,518,431 and 2,679,300) - use inbuild bitcount function and reuse arrays
     */
    @Test public void startingPositionDepthFive() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(DEPTH_5, defaultBoard());
    }

    @Test public void startingPositionDepthFiveSimple() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        simplifiedDepthTest(DEPTH_5, FenString.INITIAL_BOARD, START_NODES_D5);
    }

    @Test public void startingPositionDepthSixSimple() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        simplifiedDepthTest(DEPTH_6, FenString.INITIAL_BOARD, START_NODES_D6);
    }

    // ran for 910498 ms and reviewed 3195901860 nodes.  3510059 nodes/second (within IntelliJ, which is slower than on the command line).
    @Test public void startingPositionDepthSevenSimple() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        simplifiedDepthTest(DEPTH_7, FenString.INITIAL_BOARD, START_NODES_D7);
    }

    // Nodes searched: 119060324
    // 11 mins 41 seconds (about 170 nodes per second)
    // 101805ms => 101 seconds for 119,060,324 nodes => 1,169,493 nodes per second
    // ran for 92295 ms and reviewed 119060324 nodes.  1289997 nodes/second - after en passant and game clock changes
    // ran for 61093 ms and reviewed 119060324 nodes.  1948837 nodes/second - after incremental zobrist hashing update
    // ran for 30357 ms and reviewed 119060324 nodes.  3922005 nodes/second - improved perft to not process depth 1 moves.
    @Test
    public void startingPositionDepthSix() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {
        depthHelper(DEPTH_6, defaultBoard());
    }

    @Test public void testContextBetweenGames() {
        SortedMap<String, Long> actual;

        // uci
        // position startpos
        // go perft 5
        Game depth0 = new Game();
        assertThat(depth0.perftAtRoot(DEPTH_5).values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(START_NODES_D5);

        // ucinewgame
        // position fen "rnbqkbnr/1ppppppp/p7/P7/8/8/1PPPPPPP/RNBQKBNR b KQkq -" moves b7b5
        // go perft 1
        Game depth4 = new Game("rnbqkbnr/2pppppp/p7/Pp6/8/8/1PPPPPPP/RNBQKBNR w KQkq b6");
        assertThat(depth4.perftAtRoot(1).values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(EP_B6_D1_NODES);


        // ucinewgame
        // position fen "rnbqkbnr/1ppppppp/p7/8/P7/8/1PPPPPPP/RNBQKBNR w KQkq -" moves a4a5
        // go perft 2
        Game depth3 = new Game("rnbqkbnr/1ppppppp/p7/P7/8/8/1PPPPPPP/RNBQKBNR b KQkq -");
        actual = depth3.perftAtRoot(2);
        assertThat(actual.get("b7b5")).isEqualTo(B7B5_BRANCH_D1_NODES);  // stockfish reports 22
        assertThat(actual.values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(AFTER_A4_A5_D2_NODES);

        // ucinewgame
        // position fen "rnbqkbnr/pppppppp/8/8/P7/8/1PPPPPPP/RNBQKBNR b KQkq -" moves a7a6
        // go perft 3
        Game depth2 = new Game("rnbqkbnr/1ppppppp/p7/8/P7/8/1PPPPPPP/RNBQKBNR w KQkq -");
        assertThat(depth2.perftAtRoot(DEPTH_3).values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(AFTER_A4_A6_D3_NODES);

        Game temp2 = new Game("rnbqkbnr/2pppppp/pP6/8/8/8/1PPPPPPP/RNBQKBNR b KQkq -");
        assertThat(temp2.perftAtRoot(1).values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(AFTER_A5_B6_D1_NODES);

        // ucinewgame
        // position fen rnbqkbnr/1ppppppp/p7/P7/8/8/1PPPPPPP/RNBQKBNR b KQkq - 0 1 moves b7b5 a5b6
        // go perft 1
        Game temp = new Game("rnbqkbnr/2pppppp/p7/Pp6/8/8/1PPPPPPP/RNBQKBNR w KQkq b6");
        assertThat(temp.perftAtRoot(1).values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(EP_B6_D1_NODES);
        assertThat(temp.perftAtRoot(2).values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(EP_B6_D2_NODES);  // a5b6 for me is 20, for stockfish it is 19
        assertThat(temp.perftAtRoot(DEPTH_3).values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(EP_B6_D3_NODES);

        // ucinewgame
        // position fen "rnbqkbnr/1ppppppp/p7/P7/8/8/1PPPPPPP/RNBQKBNR b KQkq -" moves a2a4
        // go perft 4
        Game depth1 = new Game("rnbqkbnr/1ppppppp/p7/P7/8/8/1PPPPPPP/RNBQKBNR b KQkq - 0 1");
        actual = depth1.perftAtRoot(DEPTH_4);
        assertThat(actual.get("b7b5")).isEqualTo(B7B5_BRANCH_D3_NODES);  // stockfish reports 9432, my engine 9456
        assertThat(actual.values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(AFTER_A5_D4_NODES);
    }

    @Test void returnSameResultsWhenRunTwiceInARow() {
        // ucinewgame
        // position fen rnbqkbnr/1ppppppp/p7/P7/8/8/1PPPPPPP/RNBQKBNR b KQkq - 0 1 moves b7b5 a5b6
        // go perft 1
        Game temp = new Game("rnbqkbnr/2pppppp/p7/Pp6/8/8/1PPPPPPP/RNBQKBNR w KQkq b6");
        assertThat(temp.perftAtRoot(1).values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(EP_B6_D1_NODES);
        assertThat(temp.perftAtRoot(1).values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(EP_B6_D1_NODES);
    }

    // debugging harness: expected counts are working notes
    @Tag("DebugTest")  // opt-in: mvn test -Dtest.groups=DebugTest -Dtest.excludedGroups=
    @SuppressWarnings("PMD.UnusedAssignment")  // each expected value is a note for the next step
    @Test void harness() {
        int depth = DEPTH_7;
        long expected = START_NODES_D7;

        Game game = new Game(FenString.INITIAL_BOARD);
        game.moveLongNotation("a2a3");  // white move - 106743106 - depth 6
        depth--;
        expected = HARNESS_NODES_AFTER_A2A3;  // I think actual will be 106743106;

        game.moveLongNotation("d7d5");  // black move - 106743106 - depth 5
        depth--;
        expected = HARNESS_NODES_AFTER_D7D5;  // I think actual will be 7937386;

        game.moveLongNotation("a1a2");  // white move - 330675 - depth 4
        depth--;
        expected = HARNESS_NODES_AFTER_A1A2;  // I think actual will be 7937386;

        game.moveLongNotation("c8h3");  // black move - 330675 - depth 3
        depth--;
        expected = HARNESS_NODES_AFTER_C8H3;  // I think actual will be 10899;

        game.moveLongNotation("g1h3");  // white move - 330675 - depth 2
        depth--;
        expected = HARNESS_NODES_AFTER_G1H3;  // I think actual will be 456;

        game.moveLongNotation("d8d6");  // black move - 330675 - depth 1
        depth--;
        expected = HARNESS_NODES_AFTER_D8D6;  // I think actual will be 20 - continans e1c8!!! white king to black rook with blockers!

        SortedMap<String, Long> actual = game.perftAtRoot(depth);

        game.printPerft(actual);

        LOGGER.info(
            "\n" +
                "uci\n" +
                "position fen " + game.asFen() + "\n" +
                "go perft " + depth + "\n" +
                "d\n");

        assertThat(actual.values()
            .stream()
            .reduce(0L, Long::sum)).isEqualTo(expected);
    }

    /** Profiling is opt-in: pass -Dprofile=true to write flame graphs to ./profile/. */
    private static final boolean PROFILE = Boolean.getBoolean("profile");

    @SuppressWarnings("PMD.NonThreadSafeSingleton")  // tests run on one thread
    private void startProfiler() throws IOException {
        if (!PROFILE) return;
        java.nio.file.Files.createDirectories(java.nio.file.Path.of("profile"));
        if (asyncProfiler == null) asyncProfiler = AsyncProfiler.getInstance();  // loads the native library only when profiling
        asyncProfiler.start(Events.CPU, PROFILER_INTERVAL_NS);
    }

    private void stopProfiler(String methodName, long startTime) throws IOException {
        if (!PROFILE) return;
        LOGGER.debug(asyncProfiler.dumpFlat(PROFILE_LINES));
        asyncProfiler.execute("stop,file=./profile/profile" + methodName + "-" + startTime + ".html");
    }

    private void logThroughput(String methodName, long startTime, long totalNodes) {
        long millis = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime));
        LOGGER.info("{}: ran for {} ms and reviewed {} nodes.  {} nodes/second",
            methodName, millis, totalNodes, (totalNodes * MILLIS_PER_SECOND) / millis);
    }

    private void depthHelper(int depth, ArrayList<PerftRecord> perftRecords) throws NoSuchMethodException, InvocationTargetException, IllegalAccessException, IOException {
        String methodName = "depthOf" + depth;
        long startTime = System.nanoTime();
        long totalNodes = 0;
        Method expectedDepthMethod = PerftRecord.class.getMethod("d" + depth);

        startProfiler();
        try {
            for(PerftRecord pr : perftRecords) {
                Game game = new Game(pr.FenString());
                SortedMap<String, Long> actual = game.perftAtRoot(depth);
                long perftCount = actual.values().stream().reduce(0L, Long::sum);
                totalNodes += perftCount;

                long expected = Long.valueOf((Integer) expectedDepthMethod.invoke(pr));
                if(perftCount != expected) {
                    game.printPerft(actual);

                    LOGGER.info(
                        "\n" +
                        "uci\n" +
                        "position fen " + game.asFen() + "\n" +
                        "go perft " + depth + "\n" +
                        "d\n");
                }

                assertThat(perftCount).as("FenString '%s' of depth %d", pr.FenString(), depth).isEqualTo(expected);
            }
        } finally {
            stopProfiler(methodName, startTime);
        }

        logThroughput(methodName, startTime, totalNodes);
    }

    private void simplifiedDepthTest(int depth, String fen, long expected) throws IOException {
        String methodName = "depthOf" + depth;
        long startTime = System.nanoTime();
        long perftCount;

        startProfiler();
        try {
            Game game = new Game(fen);
            SortedMap<String, Long> actual = game.perftAtRoot(depth);
            perftCount = actual.values().stream().reduce(0L, Long::sum);

            if(perftCount != expected) {
                game.printPerft(actual);

                LOGGER.info(
                    "\n" +
                        "uci\n" +
                        "position fen " + game.asFen() + "\n" +
                        "go perft " + depth + "\n" +
                        "d\n");
            }

            assertThat(perftCount).as("FenString '%s' of depth %d", fen, depth).isEqualTo(expected);
        } finally {
            stopProfiler(methodName, startTime);
        }

        logThroughput(methodName, startTime, perftCount);
    }
}
