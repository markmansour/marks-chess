package com.stateofflux.chess.model;

import java.util.*;

import static com.stateofflux.chess.model.player.Evaluator.MATE_VALUE;

public class TranspositionTable {

    private static final int ARRAYS_PER_ENTRY = 3;  // keys, data, movesData
    private static final int ENTRY_SIZE_IN_BYTES = ARRAYS_PER_ENTRY * Long.BYTES;  // array payload only, excluding object headers
    public static final int MIN_SIZE_IN_MB = 1;
    public static final int MAX_SIZE_IN_MB = 4096;   // keeps the entry count (and each array) well inside int range
    private static final int BYTES_PER_KB = 1024;
    private static final int KB_PER_MB = 1024;
    private static final int HASHFULL_MAX = 1000;  // permille
    // data long layout: score (32 bits) | depth (16 bits) | node type (16 bits)
    private static final int NODE_TYPE_BITS = 16;
    private static final int DEPTH_BITS = 16;
    private static final int SCORE_BITS = 32;
    private static final int DEPTH_SHIFT = NODE_TYPE_BITS;
    private static final int SCORE_SHIFT = DEPTH_SHIFT + DEPTH_BITS;
    private static final long NODE_TYPE_MASK = (1L << NODE_TYPE_BITS) - 1;
    private static final long DEPTH_MASK = (1L << DEPTH_BITS) - 1;
    private static final long SCORE_MASK = (1L << SCORE_BITS) - 1;

    /*
     * From https://www.chessprogramming.org/Transposition_Table
     *
     * What Information is Stored
     * Typically, the following information is stored as determined by the search [17] :
     * - Zobrist- or BCH-key, to look whether the position is the right one while probing
     * - Best- or Refutation move
     * - Depth (draft)
     * - Score, either with Integrated Bound and Value or otherwise with
     * - Type of Node [18]
     *   - PV-Node, Score is Exact
     *   - All-Node, Score is Upper Bound
     *   - Cut-Node, Score is Lower Bound
     * - Age is used to determine when to overwrite entries from searching previous positions during the game of chess
     */

    private final long[] keys;
    private final long[] data;
    private final long[] movesData;
    private final int mask;
    private final int maxEntries;  // number of entries
    private int activeEntries;

    public static final int DEFAULT_HASH_SIZE_IN_MB = 16;

    // A score is a mate score if it is within MAX_PLY of MATE_VALUE. Mate scores are encoded as
    // MATE_VALUE - distanceToMate, so the exact value MATE_VALUE is rarely seen and a window is
    // needed to recognise them.
    private static final int MAX_PLY = 1000;
    private static final int IS_MATE_SCORE = MATE_VALUE - MAX_PLY;

    public record Entry(long key, int score, long best, NodeType nt, int depth, int age) {
        public Move getBestMove() {
            return Move.buildFrom(best);
        }
    }

    public enum NodeType {
        EXACT, LOWER_BOUND, UPPER_BOUND
    }

    // values() returns a fresh copy on every call; buildEntry decodes a node type on every table hit.
    private static final NodeType[] NODE_TYPES = NodeType.values();

    public TranspositionTable() {
        this(DEFAULT_HASH_SIZE_IN_MB);
    }

    /**
     * @param memoryUsageInMB total budget for the table's arrays, in [MIN_SIZE_IN_MB, MAX_SIZE_IN_MB]. The entry count is
     *                        the largest power of two whose arrays fit in the budget, so the table never exceeds it.
     */
    public TranspositionTable(int memoryUsageInMB) {
        if (memoryUsageInMB < MIN_SIZE_IN_MB || memoryUsageInMB > MAX_SIZE_IN_MB)
            throw new IllegalArgumentException("hash size must be in [" + MIN_SIZE_IN_MB + ", " + MAX_SIZE_IN_MB + "] MB: " + memoryUsageInMB);
        long budgetInBytes = (long) memoryUsageInMB * BYTES_PER_KB * KB_PER_MB;
        maxEntries = Math.toIntExact(Long.highestOneBit(budgetInBytes / ENTRY_SIZE_IN_BYTES));
        activeEntries = 0;
        mask = maxEntries - 1; // m = n & (d - 1) will compute the modulo (base 2) where n -> numerator, d -> denominator, m is modulo.
        data = new long[maxEntries];
        keys = new long[maxEntries];
        movesData = new long[maxEntries];
    }

    /*
    fun get(key: Long, ply: Int): Entry? {

        val k = keys[key.and(mask).toInt()]
        val d = data[key.and(mask).toInt()]
        val entry = buildEntry(k, d, ply)

        return if ((k xor d) == key) entry else null
    }
    */
    public Entry get(long key, int ply) {
        long k = keys[Math.toIntExact(key & mask)];
        long d = data[Math.toIntExact(key & mask)];
        long md = movesData[Math.toIntExact(key & mask)];
        Entry e = buildEntry(key, d, md, ply);

        if ((k ^ d) == key) {
            return e;
        }

        return null;
    }

    /*
    fun put(key: Long, value: Long, depth: Int, nodeType: NodeType, ply: Int): Boolean {

        val entry = get(key, ply)
        if (entry == null || depth > entry.depth || nodeType == NodeType.EXACT) {
            val newValue = when {
                value >= MATE_VALUE -> value + ply
                value <= -MATE_VALUE -> value - ply
                else -> value
            }
            val d = buildData(newValue, depth, nodeType)
            keys[key.and(mask).toInt()] = key xor d
            data[key.and(mask).toInt()] = d
            return true
        }
        return false
    }
    */
    public boolean put(long key, int score, Move best, NodeType nodeType, int depth, int ply) {
        Entry entry = get(key, ply);
        if(entry == null || depth > entry.depth || nodeType == NodeType.EXACT) {
            int newScore;
            if(score >= IS_MATE_SCORE)
                newScore = score + ply;
            else if(score <= -IS_MATE_SCORE)
                newScore = score - ply;
            else
                newScore = score;

            long d = buildData(newScore, depth, nodeType);
            int index = Math.toIntExact(key & mask); // key & mask will take the modulo of the key
            if ((keys[index] | data[index] | movesData[index]) == 0L)
                activeEntries++;   // first fill of an empty slot; replacing an entry doesn't change occupancy

            // key ^ d acts as a checksum.  It is possible to generate the same key twice, so xor it with d.  If
            // reversing the xor is the original key, then it was the value inserted into the array.
            keys[index] = key ^ d;
            data[index] = d;
            movesData[index] = best.toLong();

            return true;
        }

        return false;
    }

    public void clear() {
        activeEntries = 0;
        Arrays.fill(data, 0L);
        Arrays.fill(keys, 0L);
        Arrays.fill(movesData, 0L);
    }

    private long buildData(int score, int depth, NodeType nodeType) {
        // pack score, depth, and node type into a long.  There is quite a lot of spare room in the long to encode
        // other attributes.
        return (((long) score & SCORE_MASK) << SCORE_SHIFT) |
            (((long) depth & DEPTH_MASK) << DEPTH_SHIFT) |
            ((long) nodeType.ordinal()) & NODE_TYPE_MASK;
    }


    /*
        private val nodeValues = NodeType.values()

        private fun buildEntry(key: Long, data: Long, ply: Int): Entry {

            val value = data.ushr(32).and(0xFFFFFFFFL).toInt().toLong()
            val depth = data.ushr(16).and(0xFFFFL).toShort().toInt()
            val nodeType = nodeValues[data.and(0xFFFFL).toInt()]
            val newValue = when {
                value > MATE_VALUE -> value - ply
                value < -MATE_VALUE -> value + ply
                else -> value
            }
            return Entry(key, newValue, depth, nodeType)
        }
    */
    private Entry buildEntry(long key, long data, long moveData, int ply){
        int score = ((int) ((data >> SCORE_SHIFT) & SCORE_MASK));
        int depth = ((int) ((data >> DEPTH_SHIFT) & DEPTH_MASK));
        NodeType nodeType = NODE_TYPES[(int) (data & NODE_TYPE_MASK)];

        int newScore;
        if(score >= IS_MATE_SCORE)
            newScore = score - ply;
        else if(score <= -IS_MATE_SCORE)
            newScore = score + ply;
        else
            newScore = score;

        return new Entry(key, newScore, moveData, nodeType, depth, 0);
    }

    public int getActiveEntries() {
        return activeEntries;
    }

    public int getMaxEntries() {
        return maxEntries;
    }

    // 0 is empty, 1000 is full
    public int getHashfull() {
        return (int) ((long) HASHFULL_MAX * activeEntries / maxEntries);
    }
}
