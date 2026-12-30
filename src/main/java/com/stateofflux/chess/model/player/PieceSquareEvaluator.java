package com.stateofflux.chess.model.player;

import com.stateofflux.chess.model.*;
import com.stateofflux.chess.model.pieces.Piece;

import static java.lang.Long.bitCount;

/**
 * Returns the value of the board from White's perspective.
 */
public abstract class PieceSquareEvaluator implements Evaluator {
    protected static final int PAWN_VALUE = 100;
    protected static final int ROOK_VALUE = 500;
    protected static final int KNIGHT_VALUE = 320;
    protected static final int BISHOP_VALUE = 330;
    protected static final int QUEEN_VALUE = 900;
    protected static final int KING_VALUE = 20_000;
    private static final int END_GAME_PIECE_LIMIT = 4;   // end game once a side has fewer pieces than this
    private static final int LAST_RANK_START = Board.SQUARES - Board.FILES;   // a8: first square of the top rank

    // final static Logger logger = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());

    protected int[][] pieceSquareTables;
    // The king's table changes in the end game. These hold the end-game variant; selection happens
    // per evaluation (see boardScore) rather than by mutating pieceSquareTables, so no state leaks
    // between evaluations or across the players that share an evaluator instance.
    protected int[] whiteKingEndGameTable;
    protected int[] blackKingEndGameTable;

    public PieceSquareEvaluator() {
        pieceSquareTables = new int[Piece.COLORED_PIECE_COUNT][];
    }

    /*
     * Assumes size of 64.
     */
    protected static int[] visualToArrayLayout(int[] visualLayout) {
        assert visualLayout.length == Board.SQUARES;

        int[] arrayLayout = new int[visualLayout.length];
        for (int i = Board.LAST_RANK; i >= 0; i--) {
            System.arraycopy(
                visualLayout, i * Board.FILES,
                arrayLayout, (Board.LAST_RANK - i) * Board.FILES,
                Board.FILES);
        }

        return arrayLayout;
    }

    protected static int[] transposeWhiteToBlack(int[] a) {
        int[] result = new int[a.length];  // 64!

        for (int i = 0; i < Board.RANKS; i++) {
            System.arraycopy(a, i * Board.FILES, result, LAST_RANK_START - (i * Board.FILES), Board.FILES);
        }

        return result;
    }

    /*
     * https://www.chessprogramming.org/Evaluation - symmetric evaluation function
     *
     * While Minimax usually associates the white side with the max-player and black with the min-player and always
     * evaluates from the white point of view, NegaMax requires a symmetric evaluation in relation to
     * the side to move.  Therefore, is white is winning, return a large number.  If black is winning, returning
     * a large number.
     */
    @Override
    public int evaluate(Game game, int depthTraversed) {
        Board b = game.getBoard();
        int bonus = 0;

        if (game.isCheckmated()) {
            return (MATE_VALUE - depthTraversed) * -1;
        }

        // from the perspective of the white player
        int materialScore =
            KING_VALUE * (bitCount(b.getWhiteKingBoard()) - bitCount(b.getBlackKingBoard()))
                + QUEEN_VALUE * (bitCount(b.getWhiteQueenBoard()) - bitCount(b.getBlackQueenBoard()))
                + ROOK_VALUE * (bitCount(b.getWhiteRookBoard()) - bitCount(b.getBlackRookBoard()))
                + BISHOP_VALUE * (bitCount(b.getWhiteBishopBoard()) - bitCount(b.getBlackBishopBoard()))
                + KNIGHT_VALUE * (bitCount(b.getWhiteKnightBoard()) - bitCount(b.getBlackKnightBoard()))
                + PAWN_VALUE * (bitCount(b.getWhitePawnBoard()) - bitCount(b.getBlackPawnBoard()));

        int mobilityWeight = 1;

        // Pseudo-legal move counts, from bitboards: no move list is built. Pseudo-legal rather than legal
        // because it is cheaper, and legality filtering only applies to the side to move.
        int mobilityScore = mobilityWeight *
            (b.pseudoLegalMoveCount(PlayerColor.WHITE) - b.pseudoLegalMoveCount(PlayerColor.BLACK));

/*
        if (game.isChecked()) {
            // LOGGER.info("Game in check ({}): {}", score, game.asFen());
            // LOGGER.info("**************** CHECK: {}", evaluatingMoves);
            bonus += 500 * -currentPlayerAsInt;  // from white's perspective - e.g. if it is whites turn then this is bad, so make it -ve
        }
*/

        // if attacking a space next to the king give a bonus

/*
        long kingAttacks = KingMoves.surroundingMoves(b.getKingLocation(getColor()));
        for (long targets = kingAttacks; targets != 0; targets &= targets - 1) {
            int dest = Long.numberOfTrailingZeros(targets);
            if(b.locationUnderAttack(getColor(), dest)) {
                bonus += (100 * sideToMove);
            }
        }
*/

        /*
         * In order for NegaMax to work, it is important to return the score relative to the side being evaluated.
         * materialScore, mobilityScore and bonus are all calculated from white's perspective, so need to be
         * multiplied by side.  BoardScore already takes into account the side moving.
         */
        int currentPlayerAsInt = game.getActivePlayerColor().isWhite() ? 1 : -1;

        return (materialScore + mobilityScore + bonus + boardScore(game)) * currentPlayerAsInt;
    }

    /*
     * return the board score from the perspective of white.
     */
    protected int boardScore(Game game) {
        int score = 0;
        Board b = game.getBoard();
        boolean endGame = isEndGame(game);

        for (int i = 0; i < Board.SQUARES; i++) {
            Piece p = b.get(i);
            if (p.isEmpty()) continue;

            score += tableFor(p, endGame)[i] * (p.isWhite() ? 1 : -1);
        }

        return score;
    }

    /*
     * End game once either side is down to fewer than four pieces. Computed fresh each evaluation
     * so it reflects the position being scored, not some earlier position the evaluator has seen.
     */
    protected boolean isEndGame(Game game) {
        return bitCount(game.getBoard().getBlack()) < END_GAME_PIECE_LIMIT || bitCount(game.getBoard().getWhite()) < END_GAME_PIECE_LIMIT;
    }

    private int[] tableFor(Piece p, boolean endGame) {
        if (endGame) {
            if (p == Piece.WHITE_KING && whiteKingEndGameTable != null) return whiteKingEndGameTable;
            if (p == Piece.BLACK_KING && blackKingEndGameTable != null) return blackKingEndGameTable;
        }
        return pieceSquareTables[p.getIndex()];
    }

    @Override
    public String toString() {
        return "PieceSquareEvaluator";
    }
}
