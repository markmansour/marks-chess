package com.stateofflux.chess.model;

import com.stateofflux.chess.model.player.AlphaBetaPlayerWithTT;
import com.stateofflux.chess.model.player.PestoEvaluator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")  // positions and moves repeat across tests
class SearchDrawTest {
    private static final int DRAW_SEARCH_DEPTH = 3;

    private static Game play(String fen, String... moves) {
        Game g = new Game(fen);
        for (String m : moves)
            for (Move legal : g.generateMoves())
                if (legal.toLongSan().equalsIgnoreCase(m)) { g.move(legal); break; }
        return g;
    }

    @Test void returningToAnEarlierPositionIsADraw() {
        assertThat(play(FenString.INITIAL_BOARD, "g1f3", "g8f6", "f3g1").isDrawForSearch()).isFalse();
        assertThat(play(FenString.INITIAL_BOARD, "g1f3", "g8f6", "f3g1", "f6g8").isDrawForSearch()).isTrue();
    }

    @Test void anIrreversibleMoveResetsRepetition() {
        // the pawn move separates the two knight round trips, so no earlier position can recur
        assertThat(play(FenString.INITIAL_BOARD, "g1f3", "g8f6", "f3g1", "e7e6", "g1f3", "f6g8", "f3g1").isDrawForSearch()).isFalse();
    }

    @Test void fiftyMoveRuleIsADraw() {
        assertThat(new Game("4k3/8/8/8/8/8/8/4K2R w - - 99 80").isDrawForSearch()).isFalse();
        assertThat(new Game("4k3/8/8/8/8/8/8/4K2R w - - 100 80").isDrawForSearch()).isTrue();
    }

    /** Mate on the 100th halfmove beats the 50-move rule. Re8# is a quiet move, so it reaches 100. */
    @Test void mateTakesPrecedenceOverTheFiftyMoveRule() {
        Game g = new Game("6k1/5ppp/8/8/8/8/5PPP/4R1K1 w - - 99 80");
        AlphaBetaPlayerWithTT p = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        p.setSearchDepth(1);
        p.setNoDeadline();
        assertThat(p.getNextMove(g).toLongSan()).isEqualTo("e1e8");
    }

    /** A queen down, black takes the repetition (a draw) instead of a lost position. */
    @Test void losingSideRepeats() {
        Game g = play("1n2k3/8/8/8/8/8/8/3QK1N1 b - - 0 1", "b8c6", "g1f3", "c6b8", "f3g1", "b8c6", "g1f3");
        AlphaBetaPlayerWithTT p = new AlphaBetaPlayerWithTT(PlayerColor.BLACK, new PestoEvaluator());
        p.setSearchDepth(DRAW_SEARCH_DEPTH);
        p.setNoDeadline();
        assertThat(p.getNextMove(g).toLongSan()).isEqualTo("c6b8");
    }

    /** A queen up, white avoids the move that repeats. */
    @Test void winningSideAvoidsRepetition() {
        Game g = play("1n2k3/8/8/8/8/8/8/3QK1N1 w - - 0 1", "g1f3", "b8c6", "f3g1", "c6b8", "g1f3", "b8c6");
        AlphaBetaPlayerWithTT p = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        p.setSearchDepth(DRAW_SEARCH_DEPTH);
        p.setNoDeadline();
        assertThat(p.getNextMove(g).toLongSan()).isNotEqualTo("f3g1");
    }
}
