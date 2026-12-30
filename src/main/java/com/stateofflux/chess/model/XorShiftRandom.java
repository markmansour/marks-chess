package com.stateofflux.chess.model;
// Taken from https://github.com/bhlangonijr/chesslib/blob/49599909c02fc652b15d89048ec88f8b707facf6/src/main/java/com/github/bhlangonijr/chesslib/util/XorShiftRandom.java

/**
 * A utility class that is used to generate pseudorandom numbers bases on XOR and bit shifts operations.
 * <a href="https://en.wikipedia.org/wiki/Xorshift">Xorshift random generators</a> are simple and efficient software
 * implementations of number generators.
 */
public class XorShiftRandom {

    private static final int FIRST_SHIFT = 12;
    private static final int SECOND_SHIFT = 25;
    private static final int THIRD_SHIFT = 27;
    private static final long MULTIPLIER = 0x2545F4914F6CDD1DL;

    private long seed;

    /**
     * Constructs a new random number generator using a custom long seed.
     *
     * @param seed the initial seed
     */
    public XorShiftRandom(long seed) {
        this.seed = seed;
    }

    /**
     * Constructs a new random number generator.
     */
    public XorShiftRandom() {
        this(System.nanoTime());
    }

    /**
     * Returns the next pseudorandom long value from this random number generator's sequence.
     *
     * @return the next pseudorandom long value
     */
    public long nextLong() {
        /* initial seed must be nonzero, don't use a static variable for the state if multithreaded */
        seed ^= seed >>> FIRST_SHIFT;
        seed ^= seed << SECOND_SHIFT;
        seed ^= seed >>> THIRD_SHIFT;
        return seed * MULTIPLIER;
    }
}