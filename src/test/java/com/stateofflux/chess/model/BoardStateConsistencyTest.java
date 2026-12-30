package com.stateofflux.chess.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/*
 * Walks every perftsuite.epd position to a shallow depth and checks, after every move and every
 * undo, that incrementally maintained board state matches a full recomputation and that undo
 * restores the position exactly. The suite covers castling, en passant (including pinned en
 * passant) and promotions.
 */
@Tag("UnitTest")
public class BoardStateConsistencyTest {
    private static final int LONG_LINE_PLIES = 200;
    private static final int MIN_LONG_LINE_PLIES = 64;

    private static final int DEPTH = 3;

    // No perftsuite.epd root has an en passant target, so seed positions that do.
    private static final List<String> EN_PASSANT_FENS = List.of(
        "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3",   // white exf6 e.p.
        "rnbqkbnr/pppp1ppp/8/8/3Pp3/8/PPP1PPPP/RNBQKBNR b KQkq d3 0 2",    // black exd3 e.p.
        "8/8/8/KPp4r/8/8/8/7k w - c6 0 1",                                 // bxc6 e.p. illegal: exposes the king
        "8/8/8/8/R2pP2k/8/8/7K b - e3 0 1"                                  // dxe3 e.p. pinned along the rank
    );

    private int enPassantCaptures;

    @Test public void cachesAndUndoStayConsistentAcrossTheEpdSuite() throws IOException {
        for (String fen : epdFens()) walkFrom(fen);
    }

    @Test public void cachesAndUndoStayConsistentThroughEnPassant() {
        enPassantCaptures = 0;
        for (String fen : EN_PASSANT_FENS) walkFrom(fen);
        assertThat(enPassantCaptures).as("en passant captures exercised").isPositive();
    }

    // A long line (well past the 64-slot initial history capacity) unwinds exactly.
    @Test public void longLineUndoesToTheStartPosition() {
        Game game = new Game();
        List<String> fens = new ArrayList<>();
        List<Long> keys = new ArrayList<>();

        for (int ply = 0; ply < LONG_LINE_PLIES; ply++) {
            MoveList<Move> moves = game.generateMoves();
            if (moves.isEmpty()) break;
            fens.add(game.asFen());
            keys.add(game.getZobristKey());
            game.move(moves.get(ply % moves.size()));  // deterministic but varied
            assertThat(game.getBoard().cachesConsistent()).as("caches at ply %d", ply).isTrue();
        }

        assertThat(fens).as("plies played").hasSizeGreaterThan(MIN_LONG_LINE_PLIES);

        for (int ply = fens.size() - 1; ply >= 0; ply--) {
            game.undo();
            assertThat(game.asFen()).as("FEN after undoing ply %d", ply).isEqualTo(fens.get(ply));
            assertThat(game.getZobristKey()).as("key after undoing ply %d", ply).isEqualTo(keys.get(ply));
        }
    }

    private void walkFrom(String fen) {
        Game game = new Game(fen);
        assertThat(game.getBoard().cachesConsistent()).as("caches after loading %s", fen).isTrue();
        walk(game, DEPTH, fen);
    }

    private void walk(Game game, int depth, String rootFen) {
        if (depth == 0) return;

        for (Move move : game.generateMoves()) {
            String fenBefore = game.asFen();
            long keyBefore = game.getZobristKey();
            long[] boardsBefore = game.getBoard().getBoards().clone();

            if (isEnPassantCapture(game.getBoard(), move)) enPassantCaptures++;

            game.move(move);
            assertThat(game.getBoard().cachesConsistent())
                .as("caches after %s from %s (root %s)", move, fenBefore, rootFen).isTrue();

            walk(game, depth - 1, rootFen);

            game.undo();
            assertThat(game.getBoard().cachesConsistent())
                .as("caches after undoing %s from %s (root %s)", move, fenBefore, rootFen).isTrue();
            assertThat(game.asFen()).as("FEN after undoing %s (root %s)", move, rootFen).isEqualTo(fenBefore);
            assertThat(game.getZobristKey()).as("key after undoing %s from %s", move, fenBefore).isEqualTo(keyBefore);
            assertThat(Arrays.equals(game.getBoard().getBoards(), boardsBefore))
                .as("boards after undoing %s from %s", move, fenBefore).isTrue();
        }
    }

    // A pawn moving diagonally onto an empty square.
    private static boolean isEnPassantCapture(Board board, Move move) {
        boolean pawn = move.getPiece() == com.stateofflux.chess.model.pieces.Piece.WHITE_PAWN
            || move.getPiece() == com.stateofflux.chess.model.pieces.Piece.BLACK_PAWN;
        return pawn && Board.file(move.getFrom()) != Board.file(move.getTo()) && board.get(move.getTo()) == com.stateofflux.chess.model.pieces.Piece.EMPTY;
    }

    private static List<String> epdFens() throws IOException {
        List<String> fens = new ArrayList<>();
        try (InputStream in = BoardStateConsistencyTest.class.getClassLoader().getResourceAsStream("perftsuite.epd")) {
            assertThat(in).as("perftsuite.epd on the test classpath").isNotNull();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (!line.isBlank()) fens.add(line.split(";")[0].strip());
            }
        }
        return fens;
    }
}
