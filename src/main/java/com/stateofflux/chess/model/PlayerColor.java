package com.stateofflux.chess.model;

public enum PlayerColor {
    BLACK, WHITE, NONE;

    @Override
    public String toString() {
        return switch (this) {
            case BLACK -> "b";
            case WHITE -> "w";
            case NONE -> "-";
        };
    }

    public PlayerColor otherColor()
    {
        return switch (this) {
            case BLACK -> WHITE;
            case WHITE -> BLACK;
            case NONE -> NONE;
        };
    }

    public boolean isWhite() {
        return this == WHITE;
    }

    public boolean isBlack() {
        return this == BLACK;
    }
}
