package com.stateofflux.chess.model;


import com.stateofflux.chess.model.pieces.Piece;
import com.stateofflux.chess.model.player.Evaluator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
public class TranspositionTableTest {

    private static final long KEY_WINNING = 123456789L;
    private static final long KEY_LOSING = 987654321L;
    private static final long KEY_NON_MATE = 555L;
    private static final long KEY_BASIC = Integer.MAX_VALUE - 5;
    private static final int MATE_DISTANCE = 10;
    private static final int STORE_PLY = 5;
    private static final int PROBE_PLY = 8;
    private static final int NON_MATE_PLY = 9;
    private static final int STORE_DEPTH = 4;
    private static final int NON_MATE_SCORE = 250;
    private static final int BASIC_SCORE = 10000000;
    private static final int BASIC_DEPTH = 3;
    private static final int SCORE_MODULUS = 10000;
    private static final int DEPTH_MODULUS = 5;
    private static final long BYTES_PER_MB = 1024L * 1024L;
    private static final int ENTRY_BYTES = 24;   // three longs per entry: key, data, move
    // {requested MB, expected entries}: the largest power of two whose arrays fit in the request.
    private static final int[][] SIZE_CASES = { {1, 32_768}, {3, 131_072}, {16, 524_288}, {64, 2_097_152} };
    private static final int MAX_MB = 4096;
    private static final int HASHFULL_FULL = 1000;
    private static final int REWRITES = 100;
    private static final int STORED_SCORE = 7;
    private static final long[] TEST_DATA = { -702565069, -651716404, -90772002, 139827217, -818005229, 1941803680, -1748144377, 596276289,
            1921378528, 1368035031, -1425636917, -575780564, 1409290471, 845303300, 1136883922, -1430851484,
            924912986, 92095816, -1065598504, -748528041, 1089599880, -723160118, 598513820, -1833342420,
            -906682537, -1353481056, 1170562732, 879692537, -1717334298, -2107126715, -1800285465, -2019153999,
            -312376001, -1972445292, -1934743398, -1607487485, 923393733, 1080390386, 36105524, 93848421,
            356787436, -660305748, 1469707869, 640989862, 2057833544, -1142459402, 853007415, 1784621122,
            781779923, -1144725482, 273392100, -682150231, -256820337, 1136592960, -942170213, -1018707522,
            1847610686, -1601831344, -1276646715, -346590898, 488806964, 1313067790, -1682129807, -341730302,
            612847047, 1095071911, -445450136, 1920139068, 145389739, -643893363, 1241636357, -1100133313,
            -184365430, 1319278410, 337755483, 1168851636, -2018124883, 1987138910, -130098383, -465363916,
            1261447690, 525217523, -636830992, 1346028279, -956871218, 538206404, 649095846, 1324071018,
            1081035944, -613597020, 1165899758, -1992686127, 775621122, 1788875486, -1115851423, 1026827060,
            -1049617314, -1819399049, 44482663, 1565463311, 967598703, -1176084252, 532537143, -1736176902,
            1968791497, 1942159074, 1553299834, 1540848062, -1077798375, -1957540514, -748422607, -1835034361,
            -781018150, -1237809038, 621622304, -1852382785, -44645642, 1394279158, 1641190693, 1031255177,
            1970948249, -874529702, 363532650, 149151584, -2019253001, 1233445122, -1942132566, -1605421159,
            -1510841015, -1047551057, 1756701190, -1429453207, -391100556, 1575039684, -597592416, -427242900,
            1458115053, -1658987226, -1870818275, 1265802426, 784056402, 398561731, -137806895, -325193710 };


    // Mate scores are stored relative to the node (so they are reusable from any path) by adjusting
    // for the ply at store time, and converted back to root-relative at retrieval time.
    @Test public void winningMateScoreIsAdjustedByPly() {
        TranspositionTable tt = new TranspositionTable();
        long key = KEY_WINNING;
        Move m = new Move(Piece.EMPTY, 0, 0, false);
        int mateScore = Evaluator.MATE_VALUE - MATE_DISTANCE;   // winning mate, root-relative at store

        tt.put(key, mateScore, m, TranspositionTable.NodeType.EXACT, STORE_DEPTH, STORE_PLY);   // stored at ply 5
        TranspositionTable.Entry entry = tt.get(key, PROBE_PLY);                      // retrieved at ply 8

        assertThat(entry.score()).isEqualTo(mateScore + STORE_PLY - PROBE_PLY);
    }

    @Test public void losingMateScoreIsAdjustedByPly() {
        TranspositionTable tt = new TranspositionTable();
        long key = KEY_LOSING;
        Move m = new Move(Piece.EMPTY, 0, 0, false);
        int mateScore = -(Evaluator.MATE_VALUE - MATE_DISTANCE);

        tt.put(key, mateScore, m, TranspositionTable.NodeType.EXACT, STORE_DEPTH, STORE_PLY);
        TranspositionTable.Entry entry = tt.get(key, PROBE_PLY);

        assertThat(entry.score()).isEqualTo(mateScore - STORE_PLY + PROBE_PLY);
    }

    @Test public void nonMateScoreIsNotAdjustedByPly() {
        TranspositionTable tt = new TranspositionTable();
        long key = KEY_NON_MATE;
        Move m = new Move(Piece.EMPTY, 0, 0, false);

        tt.put(key, NON_MATE_SCORE, m, TranspositionTable.NodeType.EXACT, STORE_DEPTH, STORE_PLY);
        assertThat(tt.get(key, NON_MATE_PLY).score()).isEqualTo(NON_MATE_SCORE);
    }
    @Test
    public void basicTT() {
        TranspositionTable tt = new TranspositionTable();
        long key = KEY_BASIC;
        int score = BASIC_SCORE;
        int depth = BASIC_DEPTH;
        int ply = 1;
        Move m = new Move(Piece.EMPTY, 0, 0, false);
        tt.put(key, score, m, TranspositionTable.NodeType.EXACT, depth, ply);

        TranspositionTable.Entry entry = tt.get(key, ply);
        assertThat(entry.key()).isEqualTo(key);
        assertThat(entry.score()).isEqualTo(score);
        assertThat(entry.depth()).isEqualTo(depth);
        assertThat(entry.nt()).isEqualTo(TranspositionTable.NodeType.EXACT);
        // ply test!>
    }

    @Test public void testWithLargeDataSet() {
        Move m = new Move(Piece.EMPTY, 0, 0, false);
        TranspositionTable tt = new TranspositionTable();

        for(var key : TEST_DATA) {
            tt.put(key, ((int) Math.abs(key)) % SCORE_MODULUS, m, TranspositionTable.NodeType.EXACT, ((int) Math.abs(key)) % DEPTH_MODULUS, 1);
        }

        for(var key: TEST_DATA) {
            TranspositionTable.Entry entry = tt.get(key, 1);
            assertThat(entry.key()).isEqualTo(key);
            assertThat(entry.score()).isEqualTo(((int) Math.abs(key)) % SCORE_MODULUS);
            assertThat(entry.depth()).isEqualTo(((int) Math.abs(key)) % DEPTH_MODULUS);
            assertThat(entry.nt()).isEqualTo(TranspositionTable.NodeType.EXACT);
        }

        tt.clear();
        for(var key: TEST_DATA) {
            assertThat(tt.get(key, 1)).isNull();
        }
    }

    @Test public void tableFitsItsMemoryBudget() {
        for (int[] c : SIZE_CASES) {
            int mb = c[0];
            int entries = new TranspositionTable(mb).getMaxEntries();
            assertThat(entries).as("%d MB", mb).isEqualTo(c[1]);
            assertThat(Integer.bitCount(entries)).as("power of two").isEqualTo(1);
            long budget = mb * BYTES_PER_MB;
            assertThat((long) entries * ENTRY_BYTES).isLessThanOrEqualTo(budget);
            assertThat(2L * entries * ENTRY_BYTES).isGreaterThan(budget);
        }
    }

    @Test public void rejectsSizesOutsideTheSupportedRange() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TranspositionTable(0))
            .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TranspositionTable(MAX_MB + 1))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test public void hashfullCountsOccupiedSlotsNotWrites() {
        TranspositionTable tt = new TranspositionTable(1);
        Move m = new Move(Piece.EMPTY, 0, 0, false);
        for (int i = 0; i < REWRITES; i++)   // rewriting one slot fills one slot
            tt.put(KEY_NON_MATE, STORED_SCORE, m, TranspositionTable.NodeType.EXACT, 1, 1);
        assertThat(tt.getActiveEntries()).isEqualTo(1);

        int max = tt.getMaxEntries();
        for (int round = 0; round < 2; round++)   // fill every slot (keys 1..max cover each index), then rewrite them all
            for (long key = 1; key <= max; key++)
                tt.put(key, STORED_SCORE, m, TranspositionTable.NodeType.EXACT, 1, 1);
        assertThat(tt.getActiveEntries()).isEqualTo(max);
        assertThat(tt.getHashfull()).isEqualTo(HASHFULL_FULL);

        tt.clear();
        assertThat(tt.getActiveEntries()).isZero();
        assertThat(tt.getHashfull()).isZero();
    }
}
