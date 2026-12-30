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
 * Checks Game.generateMoves() against a reference legality filter that makes and undoes every
 * pseudo-legal move (the filter Game used before T3). The lists must match move for move, in
 * order, including the fields that making a move writes back into the Move (capture piece,
 * en passant target), because move ordering and the transposition table read them.
 */
@Tag("UnitTest")
public class LegalMoveFilterTest {
    private static final int DEPTH = 3;

    private static final List<String> TRICKY_FENS = List.of(
        "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3",   // exf6 e.p.
        "8/8/8/KPp4r/8/8/8/7k w - c6 0 1",                                 // e.p. exposes the king along the rank
        "8/8/8/8/R2pP2k/8/8/7K b - e3 0 1",                                // e.p. pinned along the rank
        "8/8/8/2k5/3Pp3/8/8/4K3 b - d3 0 1",                               // e.p. captures the checking pawn
        "4k3/8/8/8/8/2B2n2/R7/4K2r w - - 0 1",                             // double check: only king moves
        "4k3/8/8/8/8/8/8/r2RK3 w - - 0 1",                                 // pinned rook captures the pinner
        "4k3/8/8/b7/8/2B5/8/4K3 w - - 0 1",                                // bishop pinned on a diagonal
        "4k3/8/8/8/8/8/8/r3K3 w - - 0 1",                                  // king may not step along the checking ray
        "3r3k/2P5/8/8/8/8/8/3K4 w - - 0 1",                                // promotion-capture of the checker
        "4k3/8/8/8/1b6/8/3N4/4K3 w - - 0 1",                               // block a diagonal check, pinned knight
        "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1",                            // castling both sides
        "r3k2r/8/8/8/8/8/8/R3K1qR w KQkq - 0 1",                           // castling while in check
        "4r2k/8/8/8/8/8/4n3/4K3 w - - 0 1"                                 // Kxe2 illegal: rook behind the knight
    );

    @Test public void matchesMakeUndoFilterAcrossTheEpdSuite() throws IOException {
        for (String fen : epdFens()) walk(new Game(fen), DEPTH, fen);
    }

    @Test public void matchesMakeUndoFilterOnPinsChecksAndEnPassant() {
        for (String fen : TRICKY_FENS) walk(new Game(fen), DEPTH + 1, fen);
    }

    private void walk(Game game, int depth, String rootFen) {
        if (depth == 0) return;

        MoveList<Move> legal = assertMatchesReference(game, rootFen);

        for (Move move : legal) {
            game.move(move);
            walk(game, depth - 1, rootFen);
            game.undo();
        }
    }

    private static MoveList<Move> assertMatchesReference(Game game, String rootFen) {
        String fen = game.asFen();
        List<Move> expected = referenceLegalMoves(game);
        MoveList<Move> actual = game.generateMoves();

        assertThat(game.asFen()).as("position unchanged by generateMoves (root %s)", rootFen).isEqualTo(fen);
        assertThat(actual.asLongSan()).as("legal moves at %s (root %s)", fen, rootFen)
            .containsExactlyElementsOf(new MoveList<>(expected).asLongSan());

        for (int i = 0; i < expected.size(); i++) {
            assertThat(actual.get(i).equalsFullObject(expected.get(i)))
                .as("fields of %s at %s (root %s): ep %d vs %d, capture %s vs %s", expected.get(i), fen, rootFen,
                    actual.get(i).getEnPassantTarget(), expected.get(i).getEnPassantTarget(),
                    actual.get(i).getCapturePiece(), expected.get(i).getCapturePiece())
                .isTrue();
        }

        return actual;
    }

    // The pre-T3 filter: make every pseudo-legal move and reject it if it leaves the mover's king attacked.
    private static List<Move> referenceLegalMoves(Game game) {
        List<Move> legal = new ArrayList<>();
        boolean inCheck = game.isChecked();

        for (Move move : game.pseudoLegalMoves()) {
            if (inCheck && move.isCastling()) continue;

            PlayerColor mover = game.getActivePlayerColor();
            game.move(move);
            int king = game.getBoard().getKingLocation(mover);
            boolean leavesKingAttacked = king == -1 || game.getBoard().locationUnderAttack(mover.otherColor(), king);
            game.undo();

            if (!leavesKingAttacked) legal.add(move);
        }

        return legal;
    }

    private static List<String> epdFens() throws IOException {
        List<String> fens = new ArrayList<>();
        try (InputStream in = LegalMoveFilterTest.class.getClassLoader().getResourceAsStream("perftsuite.epd")) {
            assertThat(in).as("perftsuite.epd on the test classpath").isNotNull();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (!line.isBlank()) fens.add(line.split(";")[0].strip());
            }
        }
        return fens;
    }
}
