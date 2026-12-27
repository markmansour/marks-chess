package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.Game;
import com.stateofflux.chess.model.Move;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the TT search against plain alpha-beta (no table), which gives the exact minimax score.
 * The played-move test fails on the old random root tie-break, which picked among moves whose
 * "equal" scores were only upper bounds. The root-score test guards the table's score handling.
 */
@Tag("UnitTest")
class SearchCorrectnessTest {
    private static final String[] FENS = {
        "r1bqkbnr/1ppp1ppp/p1n5/1B2p3/4P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 0 4",
        "r1bq1rk1/pp2bppp/2n1pn2/2pp4/3P1B2/2PBPN2/PP1N1PPP/R2QK2R w KQ - 0 8",
        "rnbqkb1r/pp2pppp/3p1n2/8/3NP3/8/PPP2PPP/RNBQKB1R w KQkq - 1 5",
        "rnbqk2r/ppp1bppp/4pn2/3p4/2PP4/2N2N2/PP2PPPP/R1BQKB1R w KQkq - 2 5",
        "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/3P1N2/PPP2PPP/RNBQK2R w KQkq - 1 5",
        "2r2rk1/pp1bqppp/2n1pn2/3p4/3P4/2PBPN2/PQ1N1PPP/R4RK1 b - - 5 13",
        "r3k2r/pb1nqppp/1p2pn2/2pp4/3P4/2PBPN2/PP1NQPPP/R3K2R w KQkq - 2 10",
    };

    /** The move played at depth 5 scores as well as the best move found by plain alpha-beta. */
    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6})
    void playedMoveIsAsGoodAsPlainAlphaBetaBest(int i) {
        int depth = 5;
        Game g = new Game(FENS[i]);
        int best = plainScore(g, depth);
        // Repeated so a random root tie-break (the old bug) is caught, not just sometimes caught.
        for (int run = 0; run < 5; run++) {
            Move played = player(g, depth).getNextMove(g);
            assertThat(scoreOf(FENS[i], played, depth)).as("run %d", run).isEqualTo(best);
        }
    }

    /** With iterative deepening and the TT, the root score at depth 4 equals the exact minimax score. */
    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6})
    void ttRootScoreEqualsPlainAlphaBeta(int i) {
        int depth = 4;
        Game g = new Game(FENS[i]);
        AlphaBetaPlayerWithTT tt = player(g, depth);
        tt.reset();
        int score = 0;
        for (int d = 1; d <= depth; d++)
            score = tt.alphaBeta(g, d, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 0, new ArrayList<>());
        assertThat(score).isEqualTo(plainScore(g, depth));
    }

    /** Re8 mates; Rxa5 wins the queen. A mate on the last ply must be scored as mate, not by material. */
    @org.junit.jupiter.api.Test
    void mateOnTheLastPlyIsFound() {
        Game g = new Game("6k1/5ppp/8/q7/8/8/5PPP/R3R1K1 w - - 0 1");
        assertThat(player(g, 1).getNextMove(g).toLongSan()).isEqualTo("e1e8");
    }

    private static int plainScore(Game g, int depth) {
        AlphaBetaPlayer plain = new AlphaBetaPlayer(g.getActivePlayerColor(), new PestoEvaluator());
        plain.setSearchDepth(depth);
        return plain.alphaBeta(g, depth, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, g.getActivePlayerColor());
    }

    private static AlphaBetaPlayerWithTT player(Game g, int depth) {
        AlphaBetaPlayerWithTT p = new AlphaBetaPlayerWithTT(g.getActivePlayerColor(), new PestoEvaluator());
        p.setSearchDepth(depth);
        p.setNoDeadline();
        return p;
    }

    /** Exact score of playing m at the root: a full-window search of the reply, one ply shallower. */
    private static int scoreOf(String fen, Move m, int depth) {
        Game g = new Game(fen);
        Move legal = g.generateMoves().stream().filter(x -> x.toLongSan().equals(m.toLongSan())).findFirst().orElseThrow();
        g.move(legal);
        AlphaBetaPlayerWithTT p = player(g, depth - 1);
        p.reset();
        return -p.alphaBeta(g, depth - 1, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 1, new ArrayList<>());
    }
}
