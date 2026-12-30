package com.stateofflux.chess.model;

import com.stateofflux.chess.model.pieces.CastlingHelper;
import com.stateofflux.chess.model.pieces.PawnMoves;
import com.stateofflux.chess.model.pieces.Piece;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("UnitTest")
public class MoveTest {
    private static final long OPENING_WHITE_PAWNS = 65280L;
    private static final long OPENING_BLACK_PAWNS = 71776119061217280L;
    private static final int EXPECTED_EN_PASSANT_TARGET = 42;


    @Test
    public void moveWithEnPassantMovementAndPawn() {
        Move m = new Move(Piece.BLACK_PAWN, Square.C7, Square.C5, false);
        long whitePawns = OPENING_WHITE_PAWNS | (1L << Square.D5);
        long blackPawns = OPENING_BLACK_PAWNS;
        m.updateForEnPassant(whitePawns, blackPawns );  // place a white pawn to ensure enpassant
        assertThat(m.getEnPassantTarget()).isEqualTo(EXPECTED_EN_PASSANT_TARGET);
    }

    @Test
    public void moveWithEnPassantMovementButNotPawn() {
        Move m = new Move(Piece.BLACK_ROOK, Square.C7, Square.C5, false);
        long whitePawns = OPENING_WHITE_PAWNS | (1L << Square.D5);
        long blackPawns = OPENING_BLACK_PAWNS & ~(1L << Square.C7);
        m.updateForEnPassant(whitePawns, blackPawns );  // place a white pawn to ensure enpassant
        assertThat(m.getEnPassantTarget()).isEqualTo(PawnMoves.NO_EN_PASSANT_VALUE);
    }


    @Nested
    class EncodeDecode {
        @Test
        public void simpleMove() {
            Move m = new Move(Piece.WHITE_PAWN, Square.A2, Square.A4, false);
            Move m2 = Move.buildFrom(m.toLong());
            assertThat(m.equalsFullObject(m2)).isTrue();
            assertThat(m.toLong()).isEqualTo(m2.toLong());
        }

        @Test
        public void moveWithCapture() {
            Move m = new Move(Piece.BLACK_BISHOP, Square.H3, Square.G2, true);
            m.setCapturePiece(Piece.WHITE_PAWN);
            Move m2 = Move.buildFrom(m.toLong());
            assertThat(m.equalsFullObject(m2)).isTrue();
            assertThat(m.toLong()).isEqualTo(m2.toLong());
        }

        @Test
        public void moveWithCastling() {
            Move m = new Move(Piece.BLACK_KING, CastlingHelper.BLACK_INITIAL_KING_LOCATION, CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_KING_LOCATION, false);
            m.setCastling(CastlingHelper.BLACK_QUEEN_SIDE_INITIAL_ROOK_LOCATION, CastlingHelper.BLACK_QUEEN_SIDE_CASTLING_ROOK_LOCATION);
            Move m2 = Move.buildFrom(m.toLong());
            assertThat(m.equalsFullObject(m2)).isTrue();
            assertThat(m.toLong()).isEqualTo(m2.toLong());
        }

        @Test
        public void moveWithEnPassant() {
            Move m = new Move(Piece.BLACK_PAWN, Square.C7, Square.C5, false);
            m.setEnPassant(Square.C6);
            Move m2 = Move.buildFrom(m.toLong());
            assertThat(m.equalsFullObject(m2)).isTrue();
            assertThat(m.toLong()).isEqualTo(m2.toLong());
        }

        @Test
        public void moveWithPromotion() {
            Move m = new Move(Piece.WHITE_PAWN, Square.A7, Square.A8, false);
            m.setPromotion(Piece.WHITE_QUEEN);
            Move m2 = Move.buildFrom(m.toLong());
            assertThat(m.equalsFullObject(m2)).isTrue();
            assertThat(m.toLong()).isEqualTo(m2.toLong());
        }

        @Test
        public void moveWithPromotionAndCapture() {
            Move m = new Move(Piece.WHITE_PAWN, Square.A7, Square.B8, true);
            m.setCapturePiece(Piece.BLACK_KNIGHT);
            m.setPromotion(Piece.WHITE_ROOK);
            Move m2 = Move.buildFrom(m.toLong());
            assertThat(m.equalsFullObject(m2)).isTrue();
            assertThat(m.toLong()).isEqualTo(m2.toLong());
        }

    }
}
