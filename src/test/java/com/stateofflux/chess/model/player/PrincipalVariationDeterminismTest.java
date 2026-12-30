package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.FenString;
import com.stateofflux.chess.model.Game;
import com.stateofflux.chess.model.Move;
import com.stateofflux.chess.model.PlayerColor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tie-breaking among equal-scoring moves should happen only at the root (for variety). Inside the
 * tree it must be deterministic, otherwise the principal variation is not reproducible.
 */
@Tag("UnitTest")
public class PrincipalVariationDeterminismTest {
    private static final int SEARCH_DEPTH = 4;
    private static final int PV_REPEATS = 12;
    private static final int NODE_COUNT_REPEATS = 5;
    private static final long NO_TIMEOUT_MINUTES = 5;


    private String pvOf(Game game) {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        player.setSearchDepth(SEARCH_DEPTH);
        player.getNextMove(game);
        return player.getPrincipalVariation().stream().map(Move::toLongSan).collect(Collectors.joining(" "));
    }

    @Test public void principalVariationIsReproducible() {
        // Rxh4 is the single decisive move (K+R vs lone K), so the root choice is fixed. The rest
        // of the line has many equal-scoring replies; with interior randomness the PV tail varies
        // between runs.
        Game game = new Game("4k3/8/8/8/7q/8/8/4K2R w - - 0 1");

        String firstPv = pvOf(game);
        assertThat(firstPv).startsWith("h1h4");   // sanity: the forced winning move

        for (int i = 0; i < PV_REPEATS; i++)
            assertThat(pvOf(game)).isEqualTo(firstPv);
    }

    @Test public void nodeCountIsReproducibleAcrossSearches() {
        // The search (PV, TT, and therefore node count) must be deterministic. Only the move
        // actually returned is randomised among equal root moves, which does not affect the tree.
        long first = nodesSearched(FenString.INITIAL_BOARD);
        for (int i = 0; i < NODE_COUNT_REPEATS; i++)
            assertThat(nodesSearched(FenString.INITIAL_BOARD)).isEqualTo(first);
    }

    private long nodesSearched(String fen) {
        AlphaBetaPlayerWithTT player = new AlphaBetaPlayerWithTT(PlayerColor.WHITE, new PestoEvaluator());
        player.setSearchDepth(SEARCH_DEPTH);
        player.setIncrement(TimeUnit.MINUTES.toNanos(NO_TIMEOUT_MINUTES));   // no timeout: deterministic node count
        player.getNextMove(new Game(fen));
        return player.getNodesVisited();
    }
}
