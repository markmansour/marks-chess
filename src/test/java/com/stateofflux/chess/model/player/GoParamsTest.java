package com.stateofflux.chess.model.player;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
class GoParamsTest {
    private static final int DEPTH = 5;
    private static final long MOVETIME_MS = 100;
    private static final long WTIME_MS = 19653;
    private static final long BTIME_MS = 20000;
    private static final long WINC_MS = 100;
    private static final long BINC_MS = 200;
    private static final int MOVES_TO_GO = 40;
    private static final long FLAG_TEST_WTIME_MS = 1000;
    private static final long FLAG_TEST_BTIME_MS = 2000;
    private static final long UNKNOWN_TOKEN_WTIME_MS = 500;
    private static final long NODE_LIMIT = 1000;

    private static GoParams parse(String s) {
        return GoParams.parse(s.split("\\s+"));
    }

    @Test void bareGo() {
        GoParams g = parse("go");
        assertThat(g.infinite()).isFalse();
        assertThat(g.wtime()).isNull();
        assertThat(g.movetime()).isNull();
        assertThat(g.depth()).isNull();
    }

    @Test void infinite() {
        assertThat(parse("go infinite").infinite()).isTrue();
    }

    @Test void depth() {
        assertThat(parse("go depth 5").depth()).isEqualTo(DEPTH);
    }

    @Test void movetime() {
        assertThat(parse("go movetime 100").movetime()).isEqualTo(MOVETIME_MS);
    }

    @Test void clockFields() {
        GoParams g = parse("go wtime 19653 btime 20000 winc 100 binc 200 movestogo 40");
        assertThat(g.wtime()).isEqualTo(WTIME_MS);
        assertThat(g.btime()).isEqualTo(BTIME_MS);
        assertThat(g.winc()).isEqualTo(WINC_MS);
        assertThat(g.binc()).isEqualTo(BINC_MS);
        assertThat(g.movesToGo()).isEqualTo(MOVES_TO_GO);
        assertThat(g.timeFor(true)).isEqualTo(WTIME_MS);
        assertThat(g.incrementFor(false)).isEqualTo(BINC_MS);
        assertThat(g.incrementFor(true)).isEqualTo(WINC_MS);
    }

    @Test void flagsWithoutValuesDoNotConsumeNextToken() {
        GoParams g = parse("go ponder wtime 1000 infinite btime 2000");
        assertThat(g.ponder()).isTrue();
        assertThat(g.infinite()).isTrue();
        assertThat(g.wtime()).isEqualTo(FLAG_TEST_WTIME_MS);
        assertThat(g.btime()).isEqualTo(FLAG_TEST_BTIME_MS);
    }

    @Test void unknownTokensAndDanglingValuesAreIgnored() {
        GoParams g = parse("go searchmoves e2e4 bogus wtime 500 nodes");
        assertThat(g.wtime()).isEqualTo(UNKNOWN_TOKEN_WTIME_MS);
        assertThat(g.nodes()).isNull();
        assertThat(parse("go depth").depth()).isNull();
        assertThat(parse("go depth abc").depth()).isNull();
    }

    @Test void nodes() {
        assertThat(parse("go nodes 1000").nodes()).isEqualTo(NODE_LIMIT);
    }

    @org.junit.jupiter.api.Test void negativeAndHugeValuesAreClamped() {
        GoParams g = GoParams.parse("go wtime -100 winc 99999999999999 movetime -1".split(" "));
        org.assertj.core.api.Assertions.assertThat(g.wtime()).isZero();
        org.assertj.core.api.Assertions.assertThat(g.winc()).isEqualTo(GoParams.MAX_VALUE);
        org.assertj.core.api.Assertions.assertThat(g.movetime()).isZero();
    }

    @org.junit.jupiter.api.Test void valuesBeyondLongRangeAreClampedNotDropped() {
        GoParams g = GoParams.parse("go wtime 999999999999999999999 btime -999999999999999999999 movetime abc".split(" "));
        org.assertj.core.api.Assertions.assertThat(g.wtime()).isEqualTo(GoParams.MAX_VALUE);
        org.assertj.core.api.Assertions.assertThat(g.btime()).isZero();
        org.assertj.core.api.Assertions.assertThat(g.movetime()).isNull();
    }
}
