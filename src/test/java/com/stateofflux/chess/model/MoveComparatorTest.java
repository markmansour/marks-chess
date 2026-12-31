package com.stateofflux.chess.model;

import com.stateofflux.chess.model.pieces.Piece;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
class MoveComparatorTest {
    private static final int CAPTURE_COUNT_ONE_PER_TYPE = 5;
    private static final int CAPTURE_COUNT_MULTIPLE = 10;
    private static final int ROOK_CAPTURES_END = 3;
    private static final int BISHOP_CAPTURES_START = 3;
    private static final int BISHOP_CAPTURES_END = 5;
    private static final int BISHOP_BY_QUEEN_INDEX = 5;
    private static final int KNIGHT_CAPTURES_START = 6;
    private static final int KNIGHT_CAPTURES_END = 8;
    private static final int PAWN_BY_PAWN_INDEX = 8;
    private static final int PAWN_BY_QUEEN_INDEX = 9;


    @Test void noCaptures() {
        Game game = new Game();  // starting position
        MoveList<Move> moves = game.generateMoves();
        assertThat(moves).filteredOn(x -> x.isCapture()).hasSize(0);
    }

    @Test void oneCaptureOfEachType() {
        Game game = new Game("3k4/1n4q1/P1b2P2/1P2r3/3P3p/6P1/1P2P2P/RNBQKBNR w KQ - 0 1");
        MoveList<Move> moves = game.generateMoves();
        assertThat(moves).filteredOn(x -> x.isCapture()).hasSize(CAPTURE_COUNT_ONE_PER_TYPE);
        moves.sort(new CaptureOnlyMoveComparator());
        moves.subList(CAPTURE_COUNT_ONE_PER_TYPE, moves.size()).clear();
        assertThat(moves.stream().map(x -> x.toLongSan()).toList()).containsOnly(
            "f6g7",  // queen
            "d4e5", // rook
            "b5c6", // bishop
            "a6b7", // knight
            "g3h4" // pawn
        );

        moves.sort(new MvvLvaMoveComparator());
        assertThat(moves.stream().map(x -> x.toLongSan()).toList()).containsExactly(
            "f6g7",  // queen
            "d4e5", // rook
            "b5c6", // bishop
            "a6b7", // knight
            "g3h4" // pawn
        );
    }

    @Test void multipleCapturesOfEachType() {
        Game game = new Game("4kbnr/pp1ppppp/8/1n1b1r1q/P1P1P1P1/1p6/P5PP/RNBQKBNR w KQk - 0 1");
        MoveList<Move> moves = game.generateMoves();
        assertThat(moves).filteredOn(x -> x.isCapture()).hasSize(CAPTURE_COUNT_MULTIPLE);
        moves.sort(new MvvLvaMoveComparator());
        moves.subList(CAPTURE_COUNT_MULTIPLE, moves.size()).clear();

        assertThat(moves.get(0).toLongSan()).isEqualTo("g4h5"); // take queen by pawn
        assertThat(moves.subList(1, ROOK_CAPTURES_END).stream().map(x->x.toLongSan()).toList()).contains(
            "g4f5", // take rook by pawn
            "e4f5"  // take rook by pawn
        );
        assertThat(moves.subList(BISHOP_CAPTURES_START, BISHOP_CAPTURES_END).stream().map(x->x.toLongSan()).toList()).contains(
            "e4d5", // take bishop by pawn
            "c4d5"  // take bishop by pawn
        );
        assertThat(moves.get(BISHOP_BY_QUEEN_INDEX).toLongSan()).isEqualTo("d1d5"); // take bishop by queen
        assertThat(moves.subList(KNIGHT_CAPTURES_START, KNIGHT_CAPTURES_END).stream().map(x->x.toLongSan()).toList()).contains(
            "c4b5", // take knight by pawn
            "a4b5"  // take knight by pawn
        );
        assertThat(moves.get(PAWN_BY_PAWN_INDEX).toLongSan()).isEqualTo("a2b3"); // take pawn by pawn
        assertThat(moves.get(PAWN_BY_QUEEN_INDEX).toLongSan()).isEqualTo("d1b3"); // take pawn by queen
    }

    @Test void twoMostValuableVictimsOrderByLeastValuableAggressor() {
        Game game = new Game("3k4/8/2r2r2/2Q1P3/8/8/1P1PP2P/RNB1KBNR w KQ - 0 1");
        MoveList<Move> moves = game.generateMoves();
        assertThat(moves).filteredOn(x -> x.isCapture()).hasSize(2);
        moves.sort(new MvvLvaMoveComparator());
        moves.subList(2, moves.size()).clear();
        assertThat(moves.stream().map(x -> x.toLongSan()).toList()).containsExactly(
            "e5f6", // pawn to rook - same victim strength, but pawn is least valuable aggressor
            "c5c6"  // queen to rook
        );
    }

    // The lookup tables must hold what the formula gives: each piece's value, and KING_VALUE / value as
    // the attacker term, for both colours.
    @Test void pieceValuesAndAttackerTermsMatchTheFormula() {
        Map<Character, Integer> valueByType = Map.of(
            Piece.PAWN_ALGEBRAIC, MvvLvaMoveComparator.PAWN_VALUE,
            Piece.KNIGHT_ALGEBRAIC, MvvLvaMoveComparator.KNIGHT_VALUE,
            Piece.BISHOP_ALGEBRAIC, MvvLvaMoveComparator.BISHOP_VALUE,
            Piece.ROOK_ALGEBRAIC, MvvLvaMoveComparator.ROOK_VALUE,
            Piece.QUEEN_ALGEBRAIC, MvvLvaMoveComparator.QUEEN_VALUE,
            Piece.KING_ALGEBRAIC, MvvLvaMoveComparator.KING_VALUE);
        int victim = MvvLvaMoveComparator.QUEEN_VALUE;

        for (Piece piece : Piece.values()) {
            if (piece == Piece.EMPTY) {
                assertThat(MvvLvaMoveComparator.pieceToValue(piece)).isZero();
                continue;
            }
            int value = valueByType.get(piece.getAlgebraicChar());
            assertThat(MvvLvaMoveComparator.pieceToValue(piece)).as(piece.name()).isEqualTo(value);
            assertThat(MvvLvaMoveComparator.mvvLva(victim, piece)).as(piece.name())
                .isEqualTo(victim * MvvLvaMoveComparator.VICTIM_WEIGHT + MvvLvaMoveComparator.KING_VALUE / value);
        }
        assertThat(MvvLvaMoveComparator.pieceToValue(null)).isZero();
    }

}
