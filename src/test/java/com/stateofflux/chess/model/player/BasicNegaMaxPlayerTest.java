package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.Game;
import com.stateofflux.chess.model.Move;
import com.stateofflux.chess.model.PlayerColor;
import com.stateofflux.chess.model.pieces.Piece;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
public class BasicNegaMaxPlayerTest {
    private static final int SEARCH_DEPTH = 3;
    @Test public void evaluatePicksMate() {
        BasicNegaMaxPlayer black = new BasicNegaMaxPlayer(PlayerColor.BLACK, new SimpleEvaluator());
        Game game = new Game("Bn6/2k4p/6q1/p4p1R/P1P2Kn1/4r1n1/5N2/6N1 b - -"); // black is winning.
        Move m = black.getNextMove(game); // next move should be mate.  g3h5.
        assertThat(m.getPiece()).isEqualTo(Piece.BLACK_KNIGHT);  // n : g3g5
        assertThat(m.toLongSan()).isEqualTo("g3h5");
    }

    @Test public void basicNegaMaxVsRandom() {
        Game game = new Game();
        Player one = new BasicNegaMaxPlayer(PlayerColor.WHITE, new SimpleEvaluator());
        Player two = new RandomMovePlayer(PlayerColor.BLACK, new SimpleEvaluator());

        game.play(one, two);
        game.printOccupied();

        Assertions.assertThat(game.isOver()).isTrue();
        // Assertions.assertThat(one.evaluate(game)).isGreaterThan(two.evaluate(game));
    }

    @Test public void RandomVsBasicNegaMax() {
        Game game = new Game();
        Player one = new RandomMovePlayer(PlayerColor.WHITE, new SimpleEvaluator());
        Player two = new BasicNegaMaxPlayer(PlayerColor.BLACK, new SimpleEvaluator());

        game.play(one, two);
        game.printOccupied();

        Assertions.assertThat(game.isOver()).isTrue();
        // Assertions.assertThat(two.evaluate(game)).isGreaterThan(one.evaluate(game));
    }

    @Test public void depth3ShouldBeatDepth2() {
        Game game = new Game();
        Player one = new BasicNegaMaxPlayer(PlayerColor.WHITE, new SimpleEvaluator());
        one.setSearchDepth(2);
        Player two = new BasicNegaMaxPlayer(PlayerColor.BLACK, new SimpleEvaluator());
        two.setSearchDepth(SEARCH_DEPTH);

        game.play(one, two);
        game.printOccupied();

        assertThat(game.isOver()).isTrue();
        assertThat(game.isCheckmated() || game.isStalemate()).isTrue();
        assertThat(game.getActivePlayerColor().otherColor()).isEqualTo(PlayerColor.BLACK);
    }
}
