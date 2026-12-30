package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.Game;
import com.stateofflux.chess.model.Move;
import com.stateofflux.chess.model.MoveList;
import com.stateofflux.chess.model.PlayerColor;
import java.util.Random;

public class RandomMovePlayer extends Player {
    // Fixed seed: games against this player replay identically. SecureRandom ignores setSeed on
    // some platforms, so java.util.Random is used.
    static final long SEED = 123456789L;

    protected final Random rand;

    public RandomMovePlayer(PlayerColor pc, Evaluator evaluator) {
        super(pc, evaluator);
        rand = new Random(SEED);  // for reproducible testing
    }

    @Override
    public Move getNextMove(Game game) {
        MoveList<Move> moves = game.generateMoves();
        return moves.get(rand.nextInt(moves.size()));
    }
}
