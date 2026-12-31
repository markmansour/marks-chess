package com.stateofflux.chess.model;

import com.stateofflux.chess.model.pieces.Piece;

import java.io.Serializable;

// Most Valuable Victim - Least Valuable Aggressor
// https://www.chessprogramming.org/MVV-LVA
public class MvvLvaMoveComparator implements java.util.Comparator<Move>, Serializable {
    public static final int PAWN_VALUE = 100;
    public static final int KNIGHT_VALUE = 320;
    public static final int BISHOP_VALUE = 330;
    public static final int ROOK_VALUE = 500;
    public static final int QUEEN_VALUE = 900;
    public static final int KING_VALUE = 20_000;
    /** Victim value is scaled by this so the victim always dominates the attacker term. */
    public static final int VICTIM_WEIGHT = 100;

    // Per-piece lookups, indexed by ordinal. The ordering code scores every capture at every node, and
    // the switch below goes through getAlgebraicChar (Character.toUpperCase) and the attacker term
    // divides; the tables hold the same values.
    private static final int[] VALUE_BY_PIECE = new int[Piece.values().length];
    private static final int[] ATTACKER_TERM_BY_PIECE = new int[Piece.values().length];

    static {
        for (Piece piece : Piece.values()) {
            int value = valueOf(piece);
            VALUE_BY_PIECE[piece.ordinal()] = value;
            // EMPTY is never an attacker; 0 keeps the table total rather than dividing by zero.
            ATTACKER_TERM_BY_PIECE[piece.ordinal()] = value == 0 ? 0 : KING_VALUE / value;
        }
    }

    public static int pieceToValue(Piece piece) {
        return piece == null ? 0 : VALUE_BY_PIECE[piece.ordinal()];
    }

    private static int valueOf(Piece piece) {
        return switch(piece.getAlgebraicChar()) {
            case Piece.PAWN_ALGEBRAIC -> PAWN_VALUE;
            case Piece.ROOK_ALGEBRAIC -> ROOK_VALUE;
            case Piece.KNIGHT_ALGEBRAIC -> KNIGHT_VALUE;
            case Piece.BISHOP_ALGEBRAIC -> BISHOP_VALUE;
            case Piece.QUEEN_ALGEBRAIC -> QUEEN_VALUE;
            case Piece.KING_ALGEBRAIC -> KING_VALUE;
            default -> 0;  // EMPTY
        };
    }

    /**
     * Most valuable victim first, then least valuable attacker: victim x VICTIM_WEIGHT plus
     * KING_VALUE / attacker, which runs from 200 (pawn attacker) down to 1 (king attacker).
     */
    public static int mvvLva(int victimValue, Piece attacker) {
        return victimValue * VICTIM_WEIGHT + ATTACKER_TERM_BY_PIECE[attacker.ordinal()];
    }

    @Override
    public int compare(Move m1, Move m2) {
        // no captures
        if(!m1.isCapture() && !m2.isCapture())
            return 0;

        int m1Value = mvvLva(pieceToValue(m1.getCapturePiece()), m1.getPiece());
        int m2Value = mvvLva(pieceToValue(m2.getCapturePiece()), m2.getPiece());

        return m2Value - m1Value;
    }
}
