package com.stateofflux.chess;

import com.beust.jcommander.JCommander;
import com.beust.jcommander.ParameterException;
import com.stateofflux.chess.model.*;
import com.stateofflux.chess.model.player.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Scanner;
import java.util.SortedMap;
import java.util.concurrent.TimeUnit;

public class App
{
    final static Logger logger = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
    public final static Logger uci_logger = LoggerFactory.getLogger("UCI_Logger");

    private static final String PROGRAM_NAME = "Mark's Chess Program";
    private final Player whitePlayer;
    private final Player blackPlayer;
    private int hashSize = TranspositionTable.DEFAULT_HASH_SIZE_IN_MB;
    private long moveOverheadMs = TimeManager.DEFAULT_MOVE_OVERHEAD_MS;
    static final int MIN_HASH_MB = 1;
    static final int MAX_HASH_MB = 256;
    private static final int MAX_MOVE_OVERHEAD_MS = 5000;
    private static final long MILLIS_PER_SECOND = 1000L;
    private static final int PERFT_COMMAND_LENGTH = 3;   // go perft <depth>
    private static final String PERFT_TOKEN = "perft";
    private static final String FEN_TOKEN = "fen";
    private static final String NAME_TOKEN = "name";
    private static final String VALUE_TOKEN = "value";
    private static final String HASH_OPTION = "Hash";
    private static final String MOVE_OVERHEAD_OPTION = "Move Overhead";
    private static final String UCI_NULL_MOVE = "0000";

    /*
     * To run this from the command line:
     * $ cd /Users/markmansour/IdeaProjects/marks-chess
     * $ mvn package assembly:single
     */
    public static void main(String[] args)
    {
        logger.info(PROGRAM_NAME);

        AppArgs aa = new AppArgs();
        JCommander.Builder builder = JCommander.newBuilder().addObject(aa);
        JCommander jc = builder.build();
        jc.setProgramName(PROGRAM_NAME);

        try {
            jc.parse(args);
        } catch (ParameterException e) {
            logger.atError().log("Error parsing command line args: " + String.join(" ", args) );
            e.usage();
            System.exit(1);
        }

        if(aa.askedForHelp) {
            jc.usage();
            System.exit(0);
        }

        logger.atDebug().log("Configuration: ");
        logger.atDebug().log("- white player type: " + aa.whiteStrategy);
        logger.atDebug().log("- white player search depth: " + aa.whiteDepth);
        logger.atDebug().log("- black player type: " + aa.blackStrategy);
        logger.atDebug().log("- black player search depth: " + aa.blackDepth);
        logger.atDebug().log("- evaluator: " + aa.evaluatorStrategy);
        logger.atDebug().log("- help?: " + aa.askedForHelp);
        logger.atDebug().log("");

        try {
            App app = new App(aa);
            app.uciLoop();
        } catch (ClassNotFoundException | NoSuchMethodException | InvocationTargetException | InstantiationException |
                 IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    public App(AppArgs aa) throws ClassNotFoundException, NoSuchMethodException, InvocationTargetException, InstantiationException, IllegalAccessException {
        // Evaluator evaluator = new SimpleEvaluator();
        Class<?> evaluatorClass = Class.forName("com.stateofflux.chess.model.player." + aa.evaluatorStrategy);
        Evaluator evaluator = (Evaluator) evaluatorClass.getConstructor().newInstance();

        // Player whitePlayer = new AlphaBetaPlayer(PlayerColor.WHITE, evaluator);
        Class<?> whitePlayerClass = Class.forName("com.stateofflux.chess.model.player." + aa.whiteStrategy);
        Constructor<?> whitePlayerConstructor = whitePlayerClass.getConstructor(PlayerColor.class, Evaluator.class);
        whitePlayer = (Player) whitePlayerConstructor.newInstance(PlayerColor.WHITE, evaluator);

        // Player blackPlayer = new AlphaBetaPlayer(PlayerColor.BLACK, evaluator);
        Class<?> blackPlayerClass = Class.forName("com.stateofflux.chess.model.player." + aa.blackStrategy);
        Constructor<?> blackPlayerConstructor = blackPlayerClass.getConstructor(PlayerColor.class, Evaluator.class);
        blackPlayer = (Player) blackPlayerConstructor.newInstance(PlayerColor.BLACK, evaluator);

        // One transposition table for the engine: the UCI Hash option bounds total table memory.
        if (whitePlayer instanceof AlphaBetaPlayerWithTT white && blackPlayer instanceof AlphaBetaPlayerWithTT black)
            black.shareTableWith(white);

        // give the players a reasonable chance of winning.
        whitePlayer.setSearchDepth(aa.whiteDepth);
        blackPlayer.setSearchDepth(aa.blackDepth);
    }

    public Player getWhitePlayer() {
        return whitePlayer;
    }

    public Player getBlackPlayer() {
        return blackPlayer;
    }

    public void uciLoop() {
        logger.atInfo().log("log level info? " + logger.isInfoEnabled());
        logger.atDebug().log("log level debug? " + logger.isDebugEnabled());

        @SuppressWarnings("PMD.CloseResource")  // wraps System.in, which must stay open
        final Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8);
        Game game = null;

        for (String line = scanner.nextLine().strip(); !"quit".equals(line); line = scanner.nextLine()) {
            String[] lineParts = line.split("\\s+");
            logger.atDebug().log("command received: {}", line);

            switch(lineParts[0]) {
                case "uci" -> {
                    uci_logger.atInfo().log("id name Mark's Chess Engine");
                    uci_logger.atInfo().log("id author Mark Mansour");

                    uci_logger.atInfo().log("option name Hash type spin default " + TranspositionTable.DEFAULT_HASH_SIZE_IN_MB + " min " + MIN_HASH_MB + " max " + MAX_HASH_MB);
                    uci_logger.atInfo().log("option name Move Overhead type spin default " + TimeManager.DEFAULT_MOVE_OVERHEAD_MS + " min 0 max 5000");
                    uci_logger.atInfo().log("uciok");
                }
                case "isready" -> uci_logger.atInfo().log("readyok");
                case "setoption" -> setOption(lineParts);
                case "register" -> uci_logger.atInfo().log("later");
                case "go" -> {
                    if(game == null) {
                        game = new Game();
                    }

                    if(lineParts.length == PERFT_COMMAND_LENGTH && PERFT_TOKEN.equals(lineParts[1])) {
                        perft(lineParts, game);
                    } else {
                        // Note: `stop` is not supported. The search runs on the input thread, so it
                        // cannot read a stop command until the search returns.  Searches therefore always
                        // end by their own deadline or depth cap; `go infinite` runs to the depth cap and
                        // overrides any clock or movetime sent with it.
                        GoParams go = GoParams.parse(lineParts);
                        boolean white = game.getActivePlayerColor().isWhite();
                        Player p = white ? whitePlayer : blackPlayer;

                        Long remaining = go.timeFor(white);
                        if (!go.infinite() && (go.movetime() != null || remaining != null)) {
                            long ms = TimeManager.allocateMs(
                                remaining == null ? 0 : remaining, go.incrementFor(white),
                                go.movesToGo(), go.movetime(), moveOverheadMs);
                            // 0 ms becomes 1 ns: setIncrement(0) means "use the 5 s default"; 1 ns times out at the first clock check.
                            p.setIncrement(Math.max(1L, TimeUnit.MILLISECONDS.toNanos(ms)));
                            logger.atDebug().log("time allocated for {}: {}ms", game.getActivePlayerColor(), ms);
                        } else {
                            p.setNoDeadline();
                        }

                        int configuredDepth = p.getSearchDepth();
                        if (go.depth() != null && go.depth() > 0)
                            p.setSearchDepth(go.depth());
                        try {
                            Move m = p.getNextMove(game);
                            // null: no legal move (mate or stalemate); UCI's null move is 0000
                            String best = m == null ? UCI_NULL_MOVE : m.toLongSan().toLowerCase(Locale.ROOT);   // UCI promotions are lower case
                            uci_logger.atInfo().log("bestmove " + best);
                        } finally {
                            p.setSearchDepth(configuredDepth);
                        }
                    }
                }
                case "ucinewgame" -> {
                    game = resetGame();
                }
                case "position" -> {
                    // position startpos [moves ...] | position fen <fen fields> [moves ...]
                    int movesAt = java.util.Arrays.asList(lineParts).indexOf("moves");
                    int fenEnd = movesAt < 0 ? lineParts.length : movesAt;
                    String fen = FenString.INITIAL_BOARD;
                    if (lineParts.length > 2 && FEN_TOKEN.equals(lineParts[1]))
                        fen = String.join(" ", java.util.Arrays.copyOfRange(lineParts, 2, fenEnd));

                    // A malformed FEN or move must not kill the UCI loop. A bad FEN falls back to the
                    // start position; moves are applied up to the first illegal one.
                    try {
                        game = resetGame(fen);
                    } catch (RuntimeException e) {  // NOPMD AvoidCatchingGenericException: any FEN parse failure
                        uci_logger.atInfo().log("info string bad fen '{}': {}", fen, e.toString());
                        game = resetGame();
                    }

                    if (movesAt >= 0) {
                        for (int i = movesAt + 1; i < lineParts.length; i++) {
                            if (!applyLegalMove(game, lineParts[i])) {
                                uci_logger.atInfo().log("info string illegal move '{}'; ignoring it and later moves", lineParts[i]);
                                break;
                            }
                        }
                    }
                    logger.atDebug().log("after position: fen \"{}\"", game.asFen());
                }
                case "d" -> {
                    assert game != null;
                    game.printOccupied();
                }
                case "help" -> {
                    uci_logger.atInfo().log("Mark's Chess is a chess engine for playing and analyzing.");
                    uci_logger.atInfo().log("Mark's Chess is normally used with a graphical user interface (GUI) and implements");
                    uci_logger.atInfo().log("the Universal Chess Interface (UCI) protocol to communicate with a GUI, an API, etc.");
                    uci_logger.atInfo().log("For any further information, visit https://github.com/markmansour/marks-chess");
                    uci_logger.atInfo().log("or read the corresponding README.md and Copying.txt files distributed along with this program.");
                }
                default -> uci_logger.atError().log("Unknown command: '{}'. Type help for more information.", line);
            }
        }

        scanner.close();
    }

    private static void perft(String[] lineParts, Game game) {
        int depth = Integer.parseInt(lineParts[2]);
        long startTime = System.nanoTime();
        SortedMap<String, Long> actual = game.perftAtRoot(depth);
        long endTime = System.nanoTime();
        game.printPerft(actual);
        long perftCount = actual.values()
            .stream()
            .reduce(0L, Long::sum);

        long nodesPerSecond;
        if(TimeUnit.NANOSECONDS.toMillis(endTime - startTime) > 0)
            nodesPerSecond = (perftCount * MILLIS_PER_SECOND) / TimeUnit.NANOSECONDS.toMillis(endTime - startTime);
        else
            nodesPerSecond = 0;

        logger.atDebug().log("ran for {} ms and reviewed {} nodes.  {} nodes/second",
            TimeUnit.NANOSECONDS.toMillis(endTime - startTime),
            perftCount, nodesPerSecond
        );
    }

    /**
     * Plays a UCI long-notation move if it is legal in this position. Case-insensitive because GUIs
     * send promotions in lower case ("a7a8q") while toLongSan uses the piece's colour ("a7a8Q").
     */
    private static boolean applyLegalMove(Game game, String uciMove) {
        for (Move m : game.generateMoves()) {
            if (m.toLongSan().equalsIgnoreCase(uciMove)) {
                game.move(m);
                return true;
            }
        }
        return false;
    }

    private Game resetGame() {
        return resetGame(FenString.INITIAL_BOARD);
    }

    Game resetGame(String fen) {
        Game game = new Game(fen);
        logger.atDebug().log("fresh game object");
        whitePlayer.reset();
        whitePlayer.setHashInMb(hashSize);
        blackPlayer.reset();
        blackPlayer.setHashInMb(hashSize);
        return game;
    }

    private void setOption(String[] parts) {
        // setoption name <id, may contain spaces> [value <x>]
        int nameIdx = -1, valueIdx = parts.length;
        for (int i = 1; i < parts.length; i++) {
            if (nameIdx < 0 && NAME_TOKEN.equals(parts[i])) nameIdx = i;
            else if (nameIdx >= 0 && VALUE_TOKEN.equals(parts[i])) { valueIdx = i; break; }
        }
        if (nameIdx < 0 || valueIdx >= parts.length - 1)
            return;
        String name = String.join(" ", java.util.Arrays.copyOfRange(parts, nameIdx + 1, valueIdx));
        String value = parts[valueIdx + 1];

        try {
            if (HASH_OPTION.equalsIgnoreCase(name)) {
                hashSize = normalizeHashMb(Long.parseLong(value));
                whitePlayer.setHashInMb(hashSize);   // apply now: a GUI may send go without another position
                blackPlayer.setHashInMb(hashSize);
                logger.atDebug().log("set hash size to {}", hashSize);
            } else if (MOVE_OVERHEAD_OPTION.equalsIgnoreCase(name)) {
                moveOverheadMs = Math.max(0, Math.min(MAX_MOVE_OVERHEAD_MS, Long.parseLong(value)));
                logger.atDebug().log("set move overhead to {}ms", moveOverheadMs);
            }
        } catch (NumberFormatException e) {
            logger.atWarn().log("ignoring bad value in: {}", String.join(" ", parts));
        }
    }

    /** Round down to a power of two and clamp to [MIN_HASH_MB, MAX_HASH_MB]. */
    static int normalizeHashMb(long mb) {
        long clamped = Math.max(MIN_HASH_MB, Math.min(MAX_HASH_MB, mb));
        return (int) Long.highestOneBit(clamped);
    }
}
