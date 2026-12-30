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
 * Board.pseudoLegalMoveCount must equal Game.pseudoLegalMoves(colour).size() for both colours in
 * every position, so it can stand in for move generation in the evaluator's mobility term.
 */
@Tag("UnitTest")
public class PseudoLegalMoveCountTest {
    private static final int SUITE_WALK_DEPTH = 3;
    private static final int START_POSITION_WALK_DEPTH = 4;

    private static final List<String> QUIRK_FENS = List.of(
        "4k3/8/8/5p2/4P1P1/8/8/4K3 w - - 0 1",                             // two pawns capture onto one square
        "1n2k3/P1P5/8/8/8/8/8/4K3 w - - 0 1",                              // promotions and promotion-captures onto one square
        "4k3/8/8/8/8/8/p1p5/1N2K3 b - - 0 1",                              // black promotion-captures onto one square
        "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3",   // en passant: White only
        "4k3/2p1p3/8/3P4/8/8/8/4K3 w - - 0 1",                             // no en passant square: no phantom capture
        "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1",                            // castling both sides, both colours
        "r3k2r/8/8/8/8/8/8/R3K1qR w KQkq - 0 1",                           // castling blocked by attack
        "4k3/8/8/8/8/8/8/4K2Q w - - 0 1"                                   // corner queen
    );

    // Malformed positions the FEN parser accepts. Checked at the root only: playing moves from them
    // can trip assertions in Game.move.
    private static final List<String> MALFORMED_FENS = List.of(
        "r3k2r/8/8/8/8/8/8/R4K1R w KQkq - 0 1",                            // rights without the king on e1
        "4k2p/8/8/8/8/8/8/4K3 w - - 0 1"                                   // black pawn on h8 (signed shift)
    );

    @Test public void matchesTheGeneratorsAcrossTheEpdSuite() throws IOException {
        for (String fen : epdFens()) walk(new Game(fen), SUITE_WALK_DEPTH, fen);
    }

    @Test public void matchesTheGeneratorsOnQuirkyPositions() {
        for (String fen : QUIRK_FENS) walk(new Game(fen), SUITE_WALK_DEPTH, fen);
        for (String fen : MALFORMED_FENS) walk(new Game(fen), 0, fen);
    }

    @Test public void matchesTheGeneratorsFromTheStart() {
        walk(new Game(), START_POSITION_WALK_DEPTH, "startpos");
    }

    /** Black just played f7-f5; the en passant square f6 is White's. Black's e7 and g7 pawns attack it but can't capture there. */
    @Test public void enPassantSquareIsOnlyTheCapturingSidesTarget() {
        Game g = new Game("rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3");
        assertThat(g.pseudoLegalMoves(PlayerColor.BLACK).asLongSan()).doesNotContain("e7f6", "g7f6");
        assertThat(g.pseudoLegalMoves(PlayerColor.WHITE).asLongSan()).contains("e5f6");
    }

    /** White just played d2-d4; d3 is Black's. White's c2 and e2 pawns attack it but can't capture there. */
    @Test public void enPassantSquareIsOnlyTheCapturingSidesTargetForBlack() {
        Game g = new Game("4k3/8/8/8/3Pp3/8/2P1P3/4K3 b - d3 0 1");
        assertThat(g.pseudoLegalMoves(PlayerColor.WHITE).asLongSan()).doesNotContain("c2d3", "e2d3");
        assertThat(g.pseudoLegalMoves(PlayerColor.BLACK).asLongSan()).contains("e4d3");
        assertThat(g.getBoard().pseudoLegalMoveCount(PlayerColor.WHITE)).isEqualTo(g.pseudoLegalMoves(PlayerColor.WHITE).size());
    }

    private void walk(Game game, int depth, String rootFen) {
        for (PlayerColor color : PlayerColor.values()) {
            if (color == PlayerColor.NONE) continue;
            assertThat(game.getBoard().pseudoLegalMoveCount(color))
                .as("%s count at %s (root %s)", color, game.asFen(), rootFen)
                .isEqualTo(game.pseudoLegalMoves(color).size());
        }
        if (depth == 0) return;

        for (Move move : game.generateMoves()) {
            game.move(move);
            walk(game, depth - 1, rootFen);
            game.undo();
        }
    }

    private static List<String> epdFens() throws IOException {
        List<String> fens = new ArrayList<>();
        try (InputStream in = PseudoLegalMoveCountTest.class.getClassLoader().getResourceAsStream("perftsuite.epd")) {
            assertThat(in).as("perftsuite.epd on the test classpath").isNotNull();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (!line.isBlank()) fens.add(line.split(";")[0].strip());
            }
        }
        return fens;
    }
}
