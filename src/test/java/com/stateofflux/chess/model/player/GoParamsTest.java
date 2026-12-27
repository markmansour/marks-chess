package com.stateofflux.chess.model.player;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
class GoParamsTest {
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
        assertThat(parse("go depth 5").depth()).isEqualTo(5);
    }

    @Test void movetime() {
        assertThat(parse("go movetime 100").movetime()).isEqualTo(100L);
    }

    @Test void clockFields() {
        GoParams g = parse("go wtime 19653 btime 20000 winc 100 binc 200 movestogo 40");
        assertThat(g.wtime()).isEqualTo(19653L);
        assertThat(g.btime()).isEqualTo(20000L);
        assertThat(g.winc()).isEqualTo(100L);
        assertThat(g.binc()).isEqualTo(200L);
        assertThat(g.movesToGo()).isEqualTo(40);
        assertThat(g.timeFor(true)).isEqualTo(19653L);
        assertThat(g.incrementFor(false)).isEqualTo(200L);
        assertThat(g.incrementFor(true)).isEqualTo(100L);
    }

    @Test void flagsWithoutValuesDoNotConsumeNextToken() {
        GoParams g = parse("go ponder wtime 1000 infinite btime 2000");
        assertThat(g.ponder()).isTrue();
        assertThat(g.infinite()).isTrue();
        assertThat(g.wtime()).isEqualTo(1000L);
        assertThat(g.btime()).isEqualTo(2000L);
    }

    @Test void unknownTokensAndDanglingValuesAreIgnored() {
        GoParams g = parse("go searchmoves e2e4 bogus wtime 500 nodes");
        assertThat(g.wtime()).isEqualTo(500L);
        assertThat(g.nodes()).isNull();
        assertThat(parse("go depth").depth()).isNull();
        assertThat(parse("go depth abc").depth()).isNull();
    }

    @Test void nodes() {
        assertThat(parse("go nodes 1000").nodes()).isEqualTo(1000L);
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
