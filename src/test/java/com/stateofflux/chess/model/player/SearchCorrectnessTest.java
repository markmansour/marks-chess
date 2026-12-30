package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.Game;
import com.stateofflux.chess.model.Move;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the TT search against the same search with the table switched off (plain alpha-beta plus
 * quiescence), which gives the exact score. The played-move test fails on the old random root
 * tie-break, which picked among moves whose "equal" scores were only upper bounds. The root-score
 * test guards the table's score handling. The rest check quiescence on hand-made positions.
 */
@Tag("UnitTest")
class SearchCorrectnessTest {
    private static final int ROOT_REPEATS = 5;
    private static final int MATE_SCORE_MARGIN = 1_000;      // "not mate" means well clear of -MATE_VALUE
    private static final int EN_PASSANT_GAIN_MARGIN = 50;    // a pawn capture beats the static score by more than this
    private static final int PROMOTION_GAIN_MARGIN = 500;    // a queen promotion beats the static score by more than this

    /** Indices into FENS, one parameterized case per position. */
    static IntStream fenIndices() {
        return IntStream.range(0, FENS.length);
    }

    /**
     * LMR and null-move pruning are deliberately inexact, so the exact comparisons run at the deepest
     * depth neither applies at. Their effect is measured by node benchmarks and Elo instead.
     */
    private static final int EXACT_DEPTH =
        Math.min(AlphaBetaPlayerWithTT.LMR_MIN_DEPTH, AlphaBetaPlayerWithTT.NULL_MOVE_MIN_DEPTH) - 1;

    private static final String[] FENS = {
        "r1bqkbnr/1ppp1ppp/p1n5/1B2p3/4P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 0 4",
        "r1bq1rk1/pp2bppp/2n1pn2/2pp4/3P1B2/2PBPN2/PP1N1PPP/R2QK2R w KQ - 0 8",
        "rnbqkb1r/pp2pppp/3p1n2/8/3NP3/8/PPP2PPP/RNBQKB1R w KQkq - 1 5",
        "rnbqk2r/ppp1bppp/4pn2/3p4/2PP4/2N2N2/PP2PPPP/R1BQKB1R w KQkq - 2 5",
        "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/3P1N2/PPP2PPP/RNBQK2R w KQkq - 1 5",
        "2r2rk1/pp1bqppp/2n1pn2/3p4/3P4/2PBPN2/PQ1N1PPP/R4RK1 b - - 5 13",
        "r3k2r/pb1nqppp/1p2pn2/2pp4/3P4/2PBPN2/PP1NQPPP/R3K2R w KQkq - 2 10",
    };

    /** The move played scores as well as the best move found by plain alpha-beta. */
    @ParameterizedTest @MethodSource("fenIndices")
    void playedMoveIsAsGoodAsPlainAlphaBetaBest(int i) {
        int depth = EXACT_DEPTH;
        Game g = new Game(FENS[i]);
        int best = plainScore(g, depth);
        // Repeated so a random root tie-break (the old bug) is caught, not just sometimes caught.
        for (int run = 0; run < ROOT_REPEATS; run++) {
            Move played = player(g, depth).getNextMove(g);
            assertThat(scoreOf(FENS[i], played, depth)).as("run %d", run).isEqualTo(best);
        }
    }

    /** With iterative deepening and the TT, the root score equals the exact minimax score. */
    @ParameterizedTest @MethodSource("fenIndices")
    void ttRootScoreEqualsPlainAlphaBeta(int i) {
        int depth = EXACT_DEPTH;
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

    /** Queen takes a pawn defended by a pawn: quiescence sees the recapture. */
    @org.junit.jupiter.api.Test
    void poisonedCaptureIsAvoided() {
        Game g = new Game("4k3/8/4p3/3p4/8/8/8/3QK3 w - - 0 1");
        assertThat(player(g, 1).getNextMove(g).toLongSan()).isNotEqualTo("d1d5");
    }

    /** In check with only quiet escapes (Kg7, Kh7) is not mate. */
    @org.junit.jupiter.api.Test
    void checkWithAQuietEscapeIsNotMate() {
        Game g = new Game("R6k/8/8/8/8/8/8/K7 b - - 0 1");
        int score = player(g, 1).quiesce(g, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 0);
        assertThat(score).isGreaterThan(-Evaluator.MATE_VALUE + MATE_SCORE_MARGIN);
    }

    /** En passant is the only capture; quiescence finds it. */
    @org.junit.jupiter.api.Test
    void enPassantIsSearched() {
        Game g = new Game("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1");
        AlphaBetaPlayerWithTT p = player(g, 1);
        assertThat(p.quiesce(g, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 0)).isGreaterThan(p.evaluate(g, 0) + EN_PASSANT_GAIN_MARGIN);
    }

    /** A quiet promotion is searched. */
    @org.junit.jupiter.api.Test
    void quietPromotionIsSearched() {
        Game g = new Game("4k3/P7/8/8/8/8/8/4K3 w - - 0 1");
        AlphaBetaPlayerWithTT p = player(g, 1);
        assertThat(p.quiesce(g, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 0)).isGreaterThan(p.evaluate(g, 0) + PROMOTION_GAIN_MARGIN);
    }

    /** Exact score: the same search with the TT (and so hash-move ordering) switched off. */
    /** Black is stalemated with no captures available: quiescence must score a draw, not the material. */
    @org.junit.jupiter.api.Test
    void quiescenceScoresStalemateAsADraw() {
        Game g = new Game("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1");
        AlphaBetaPlayerWithTT p = player(g, 1);
        p.reset();
        assertThat(p.quiesce(g, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 1)).isZero();
    }

    /** The same stalemate with a window the static score fails high on: stand pat must not hide the draw. */
    @org.junit.jupiter.api.Test
    void standPatDoesNotHideStalemate() {
        Game g = new Game("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1");
        AlphaBetaPlayerWithTT p = player(g, 1);
        p.reset();
        assertThat(p.quiesce(g, Evaluator.MIN_VALUE, Evaluator.MIN_VALUE + 1, 1)).isZero();
    }

    /**
     * PVS and the alpha-beta cutoffs are exact: the search score equals a plain full-width negamax
     * (no window, no table, no ordering), sharing only quiescence at the leaves.
     */
    @ParameterizedTest @MethodSource("fenIndices")
    void searchScoreEqualsFullWidthNegamax(int i) {
        int depth = EXACT_DEPTH;
        Game g = new Game(FENS[i]);
        AlphaBetaPlayerWithTT p = player(g, depth);
        assertThat(plainScore(g, depth)).isEqualTo(negamax(p, g, depth, 0));
    }

    private static int negamax(AlphaBetaPlayerWithTT p, Game g, int depth, int ply) {
        if (ply > 0 && g.isDrawForSearch()) return 0;
        if (depth == 0) return p.quiesce(g, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, ply);
        var moves = g.generateMoves();
        if (moves.isEmpty()) return g.isChecked() ? -(Evaluator.MATE_VALUE - ply) : 0;
        int best = Evaluator.MIN_VALUE;
        for (Move m : moves) {
            g.move(m);
            best = Math.max(best, -negamax(p, g, depth - 1, ply + 1));
            g.undo();
        }
        return best;
    }

    private static int plainScore(Game g, int depth) {
        AlphaBetaPlayerWithTT plain = player(g, depth);
        plain.setUseTranspositionTable(false);
        plain.reset();
        return plain.alphaBeta(g, depth, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 0, new ArrayList<>());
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
        p.setUseTranspositionTable(false);
        p.reset();
        return -p.alphaBeta(g, depth - 1, Evaluator.MIN_VALUE, Evaluator.MAX_VALUE, 1, new ArrayList<>());
    }
}
