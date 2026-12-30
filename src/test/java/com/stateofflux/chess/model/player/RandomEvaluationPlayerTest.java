package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.Game;
import com.stateofflux.chess.model.PlayerColor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
public class RandomEvaluationPlayerTest {
    // Plays a full game.
    @Tag("FullGameTest")  // opt-in: mvn test -Dtest.groups=FullGameTest -Dtest.excludedGroups=DebugTest
    @Test public void randomVsRandom() {
        Game game = new Game();
        Evaluator evaluator = new MaterialEvaluator();
        Player one = new RandomMovePlayer(PlayerColor.WHITE, evaluator);
        Player two = new RandomMovePlayer(PlayerColor.BLACK, evaluator);

        game.play(one, two);
        game.printOccupied();

        assertThat(game.isOver()).isTrue();
    }

    // Cannot get stdin when running unit tests.  Used for debugging.
    // Interactive: HumanPlayer reads moves from stdin, so run it from an IDE, not unattended.
    @Tag("DebugTest")  // opt-in: mvn test -Dtest.groups=DebugTest -Dtest.excludedGroups=
    @Test public void testChessAi() {
        Game game = new Game();
        Evaluator evaluator = new ChessAIEvaluator();
        Player human = new HumanPlayer(PlayerColor.WHITE, evaluator);
        Player chessAI = new AlphaBetaPlayer(PlayerColor.BLACK, evaluator);
        // chessAI.setSearchDepth(3);

        game.play(human, chessAI);
        game.printOccupied();

        assertThat(game.isOver()).isTrue();
    }

    // Takes too long to run
    @Tag("FullGameTest")  // opt-in: mvn test -Dtest.groups=FullGameTest -Dtest.excludedGroups=DebugTest
    @Test public void testChessAiVsBasicNegaMax() {
        Game game = new Game();

        Evaluator chessAiEvaluator = new ChessAIEvaluator();
        Player chessAI = new AlphaBetaPlayer(PlayerColor.WHITE, chessAiEvaluator);

        Evaluator simplaEvaluator = new SimpleEvaluator();
        Player negaMax = new AlphaBetaPlayer(PlayerColor.BLACK, simplaEvaluator);

        game.play(chessAI, negaMax);
        game.printOccupied();

        assertThat(game.isOver()).isTrue();
    }
}
