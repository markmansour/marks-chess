package com.stateofflux.chess.model.pieces;

import com.stateofflux.chess.model.Square;

public class CastlingHelper {
    public final static int WHITE_INITIAL_KING_LOCATION = Square.E1;
    public final static int WHITE_KING_SIDE_INITIAL_ROOK_LOCATION = Square.H1;
    public final static int WHITE_QUEEN_SIDE_INITIAL_ROOK_LOCATION = Square.A1;
    public final static int WHITE_KING_SIDE_CASTLING_KING_LOCATION = Square.G1;
    public final static int WHITE_QUEEN_SIDE_CASTLING_KING_LOCATION = Square.C1;
    public final static int WHITE_KING_SIDE_CASTLING_ROOK_LOCATION = Square.F1;
    public final static int WHITE_QUEEN_SIDE_CASTLING_ROOK_LOCATION = Square.D1;
    public final static int BLACK_INITIAL_KING_LOCATION = Square.E8;
    public final static int BLACK_KING_SIDE_INITIAL_ROOK_LOCATION = Square.H8;
    public final static int BLACK_QUEEN_SIDE_INITIAL_ROOK_LOCATION = Square.A8;
    public final static int BLACK_KING_SIDE_CASTLING_KING_LOCATION = Square.G8;
    public final static int BLACK_QUEEN_SIDE_CASTLING_KING_LOCATION = Square.C8;
    public final static int BLACK_KING_SIDE_CASTLING_ROOK_LOCATION = Square.F8;
    public final static int BLACK_QUEEN_SIDE_CASTLING_ROOK_LOCATION = Square.D8;
    public final static int CASTLING_WHITE_KING_SIDE = 1;
    public final static int CASTLING_BLACK_KING_SIDE = 2;
    public final static int CASTLING_WHITE_QUEEN_SIDE = 4;
    public final static int CASTLING_BLACK_QUEEN_SIDE = 8;

    public final static char WHITE_KING_CHAR = 'K';
    public final static char WHITE_QUEEN_CHAR = 'Q';
    public final static char BLACK_KING_CHAR = 'k';
    public final static char BLACK_QUEEN_CHAR = 'q';
    public final static char NO_CASTLING_CHAR = '-';
    public final static String NO_CASTLING_STRING = String.valueOf(NO_CASTLING_CHAR);

    private CastlingHelper() { }
}
