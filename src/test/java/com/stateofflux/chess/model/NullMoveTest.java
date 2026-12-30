package com.stateofflux.chess.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")  // positions and moves repeat across tests
public class NullMoveTest {
    /** A null move flips the side, clears en passant and keeps the Zobrist key consistent; undo restores all. */
    @Test public void roundTripRestoresEverything() {
        Game g = new Game("rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3");
        String fen = g.asFen();
        long key = g.getZobristKey();
        int halfmove = g.getHalfMoveClock();

        g.makeNullMove();
        assertThat(g.getActivePlayerColor()).isEqualTo(PlayerColor.BLACK);
        assertThat(g.getBoard().hasEnPassantTarget()).isFalse();
        assertThat(g.getZobristKey()).as("incremental key matches a fresh hash")
            .isEqualTo(new Game(g.asFen()).getZobristKey());
        assertThat(g.getHalfMoveClock()).isEqualTo(halfmove);

        g.undoNullMove();
        assertThat(g.asFen()).isEqualTo(fen);
        assertThat(g.getZobristKey()).isEqualTo(key);
        assertThat(g.getBoard().getEnPassantTarget()).isEqualTo(new Game(fen).getBoard().getEnPassantTarget());
    }

    /** Positions before a null move are not repeats of positions after it; real moves after undo still see them. */
    @Test public void repetitionDoesNotLookPastANullMove() {
        Game g = new Game("4k3/8/8/8/8/8/8/4K2R w - - 0 1");
        g.move("Rh2"); g.move("Kd8"); g.move("Rh1"); g.move("Ke8");   // back to the start position
        assertThat(g.isDrawForSearch()).isTrue();

        g.makeNullMove();                                             // black to move, same pieces
        g.move("Kd8"); g.move("Rh2"); g.move("Ke8"); g.move("Rh1");   // black to move again, as after the pass
        assertThat(g.isDrawForSearch()).as("only positions after the pass count").isTrue();
        g.undo(); g.undo(); g.undo(); g.undo();

        // Rook h1-h3-h2 loses a tempo: black to move with Rh2/Ke8, as after 1. Rh2 before the pass.
        g.move("Kd8"); g.move("Rh3"); g.move("Ke8"); g.move("Rh2");
        assertThat(g.isDrawForSearch()).as("a position from before the pass is not a repeat").isFalse();
        g.undo(); g.undo(); g.undo(); g.undo();
        g.undoNullMove();

        assertThat(g.isDrawForSearch()).as("floor restored after undo").isTrue();
    }

    /** undo() on a null move undoes it fully; move history prints it as 0000. */
    @Test public void undoAndHistoryHandleANullMove() {
        Game g = new Game("4k3/8/8/8/8/8/8/4K2R w - - 0 1");
        String fen = g.asFen();
        g.makeNullMove();
        assertThat(g.getMoveHistory()).contains("0000");
        g.undo();
        assertThat(g.asFen()).isEqualTo(fen);
        g.move("Rh2"); g.move("Kd8"); g.move("Rh1"); g.move("Ke8");
        assertThat(g.isDrawForSearch()).as("floor restored by undo()").isTrue();
    }
}
