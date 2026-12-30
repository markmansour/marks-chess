package com.stateofflux.chess.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/*
 * Game.generateTacticalMoves() must equal generateMoves() filtered to captures, en passant captures
 * and promotions: same moves, same order, same fields. Quiescence relies on the order for tie-breaks.
 */
@Tag("UnitTest")
public class TacticalMovesTest {
    private static final int WALK_DEPTH = 3;

    private static final List<String> TRICKY_FENS = List.of(
        "4k3/8/8/5p2/4P1P1/8/8/4K3 w - - 0 1",                             // two pawns capture onto one square
        "1n2k3/P1P5/8/8/8/8/8/4K3 w - - 0 1",                              // promotions and promotion-captures
        "4k3/8/8/8/8/8/p1p5/1N2K3 b - - 0 1",                              // black promotion-captures
        "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3",   // en passant
        "8/8/8/KPp4r/8/8/8/7k w - c6 0 1",                                 // e.p. exposes the king along the rank
        "4k3/8/8/8/8/8/8/r2RK3 w - - 0 1",                                 // pinned rook captures the pinner
        "4k3/8/8/b7/8/2B5/8/4K3 w - - 0 1",                                // bishop pinned on a diagonal
        "4r2k/8/8/8/8/8/4n3/4K3 w - - 0 1",                                // Kxe2 illegal: rook behind the knight
        "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1",                            // castling is never tactical
        "7k/5Q2/6K1/8/8/8/8/8 b - - 0 1",                                  // stalemate: no legal move
        "k7/P7/1K6/8/8/8/8/8 b - - 0 1",                                   // stalemate, king boxed in by pawn and king
        "6rk/6pp/8/8/8/8/8/K6R b - - 0 1"                                  // king has no step, other pieces move
    );

    @Test public void matchesFilteredLegalMovesAcrossTheEpdSuite() throws IOException {
        for (String fen : epdFens()) walk(new Game(fen), WALK_DEPTH, fen);
    }

    @Test public void matchesFilteredLegalMovesOnTrickyPositions() {
        for (String fen : TRICKY_FENS) walk(new Game(fen), WALK_DEPTH, fen);
    }

    private void walk(Game game, int depth, String rootFen) {
        String fen = game.asFen();
        MoveList<Move> legal = game.generateMoves();
        int ep = game.getBoard().getEnPassantTarget();
        List<Move> expected = new ArrayList<>();
        for (Move m : legal)
            if (m.isCapture() || m.isPromoting() || m.isEnPassantCapture(ep)) expected.add(m);

        MoveList<Move> actual = game.generateTacticalMoves();
        assertThat(game.asFen()).as("position unchanged (root %s)", rootFen).isEqualTo(fen);
        assertThat(actual.asLongSan()).as("tactical moves at %s (root %s)", fen, rootFen)
            .containsExactlyElementsOf(new MoveList<>(expected).asLongSan());
        for (int i = 0; i < expected.size(); i++)
            assertThat(actual.get(i).equalsFullObject(expected.get(i)))
                .as("fields of %s at %s (root %s)", expected.get(i), fen, rootFen).isTrue();

        assertThat(game.hasLegalMove()).as("hasLegalMove at %s (root %s)", fen, rootFen).isEqualTo(!legal.isEmpty());

        if (depth == 0) return;
        for (Move move : legal) {
            game.move(move);
            walk(game, depth - 1, rootFen);
            game.undo();
        }
    }

    private static List<String> epdFens() throws IOException {
        List<String> fens = new ArrayList<>();
        try (InputStream in = TacticalMovesTest.class.getClassLoader().getResourceAsStream("perftsuite.epd")) {
            assertThat(in).as("perftsuite.epd on the test classpath").isNotNull();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (!line.isBlank()) fens.add(line.split(";")[0].strip());
            }
        }
        return fens;
    }
}
