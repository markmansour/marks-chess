# Changelog


## Unreleased

Search speed
* The search's per-node debug logs are guarded by `isDebugEnabled()`. Their arguments (`toLongSan`,
  the formatted variation) were built at every node even with debug logging off, about 5% of CPU.
  Search time 7.35 s -> 6.68 s (-9.2%) on the `jvm-bench` positions (Ruy Lopez depth 11, kiwipete
  depth 8, midgame depth 10; 14 engines at once on a c8g.4xlarge, mean of 5 rounds); node counts
  unchanged.
* `Board.locationUnderAttack` computes the rook and bishop attack sets once, with queens joining
  both, instead of once for rooks or bishops and again for queens; five helpers are gone. No
  measurable time change (6.68 s -> 6.65 s, measured together with a castling-check rewrite that was
  then dropped for showing no gain); node counts unchanged.
* Move generation walks bitboards bit by bit (`Long.numberOfTrailingZeros`) instead of first
  copying piece and target squares into `int[]` arrays, which were 13% of the search's
  allocation. The same squares come out in the same ascending order, so move order, node counts
  and perft are unchanged. Material checks use `Long.bitCount`. Search time 6.65 s -> 6.23 s
  (-6.3%); -15.2% over all three changes. Elo of the three together: +28 (95% CI +21 to +35) over
  6,000 games against main 80c8498 at 10+0.1, about $1.69 of AWS spot time. search-speed lost 3
  games on time (main none; one main connection stall), all in drawn games of 177-372 plies where
  moves took 0.10-0.12 s against the 0.1 s increment. Locally both builds overrun the time budget
  by up to ~30 ms in such positions, so the time manager's margin is thin in both; a 3-0 split of
  three losses has about a 1 in 8 chance if they are equally likely.
* The search reuses one move list per ply (`Game.generateMovesInto`, `generateTacticalMovesInto`)
  instead of allocating a 220-slot list at every node. List arrays fall from 27% of the search's
  allocation to 4%, and sampled allocation from 47.7k to 27.8k on the same searches; `Move`
  objects are most of the rest. Same moves in the same order: node counts, perft and the baseline
  are unchanged. Search time 6.33 s -> 6.16 s (-2.7%), in a separate run where main took 7.54 s
  (-18.4% against main in that run). Not Elo-tested on its own: a 2.7% speedup is below what 6,000
  games can resolve.
* Move ordering reuses per-ply scratch arrays instead of allocating two arrays per `orderMoves`
  call (it falls back to fresh arrays beyond the scratch limits). Quiescence uses the same stable
  insertion sort instead of `List.sort` with `Comparator.comparingInt`, scoring each move once.
  Both sorts keep generation order for equal scores, as before, so move order and node counts
  are unchanged. `TranspositionTable` decodes node types from a cached `NodeType.values()` array
  instead of a fresh copy on each table hit. Search time 6.39 s -> 5.71 s (-10.5%) on the
  `jvm-bench` positions (14 engines at once on a c8g.4xlarge, mean of 5 rounds); the node-type
  cache alone took 6.32 s (-1.1%). Locally search time fell 3.6%. About $0.01 of AWS spot time.
  Elo: +12 (95% CI +5 to +18) over 6,000 games against main 6b6a5c3 at 10+0.1, about $1.75 of AWS
  spot time. Each build lost one game on time; neither had the deadline fix under UCI robustness.
* MVV-LVA scores come from per-piece tables instead of a `switch` on `getAlgebraicChar()`, which
  called `Character.toUpperCase` on every lookup, plus a division for the attacker term. The tables
  preserve scores for valid attackers, so node counts are unchanged. Search time 5.88 s -> 5.73 s
  (-2.6%) on the `jvm-bench` positions, faster in all 5 rounds; under $0.01 of AWS spot time. Elo:
  not measured.

UCI robustness
* The search stops promptly once the deadline passes. After the timeout, `alphaBeta` could keep
  searching first moves and eligible null moves, and `quiesce` had no entry guard. In deep
  king-and-pawn endings (iterations reach depth 80-96) that ran 0.3-3.3 s past the deadline at
  10+0.1, enough to lose on time; one trace showed 575k nodes searched after the deadline. Both now
  return alpha at entry once timed out, the search skips `recordQuietCutoff` once the timeout is
  detected, and UCI `info` lines come only from completed iterations. Four K+P positions at
  2.3+0.1, 300 games per build, run locally with cutechess: 3 time losses and a maximum
  `go`-to-`bestmove` latency of 3,335 ms before; none and 276 ms after.
* The search checks the clock before starting each iteration after the first. The node counter reads the
  clock only every 256 nodes, so a deadline that passed between iterations went unnoticed until the next
  iteration's first check.
* `go` in a position with no legal moves answers `bestmove 0000` instead of throwing and ending the engine
  (mate or stalemate; GUIs do not normally send it, but the protocol defines the answer). If the deadline
  passes before depth 1 completes, the search plays the first legal move instead of throwing on an empty
  variation, which ended the engine and forfeited the game.
* Every UCI line was printed twice: `UCI_Logger` was additive, so the root console appender repeated each
  line with a timestamp (`13:11:15.211 [main] INFO UCI_Logger - info depth ...`). GUIs ignore the copy but
  still read it; sparse endgames print over 100 `info` lines a move.
* The UCI loop no longer keeps every input line in a `StringBuilder` that nothing read. cutechess keeps one
  engine process for a whole match, so it grew with every `position ... moves` line.
* Elo of these changes together: +4 (95% CI -3 to +11) over 6,000 games against main 6b6a5c3 at
  10+0.1, about $1.76 of AWS spot time. Neutral, as expected: they fix failures, not play. This
  build's slowest move took 410 ms, the first move of a game with 9,814 ms left, and it lost no game
  on time.
  Main's slowest took 2,681 ms; main lost one game on time and one to a connection stall. A first
  run of 5,000 games without the deadline fix scored +3 (-4 to +11); that build's slowest move took
  1,734 ms. About $1.57.

Tooling
* `aws.sh start` returns after each tournament's startup check, instead of holding an ssh session open
  per instance until its tournament ended. The remote start command backgrounded the whole
  "already started? || start" list, so the forked subshell kept the session's stdout open while it
  waited for `tournament.sh`. The `&` now backgrounds `tournament.sh` alone. The start is claimed with
  an atomic `mkdir`, so a retried call cannot launch a second tournament while the first starts up.
* Dependabot auto-merge runs again. GitHub now blocks `pull_request_target` on public repositories
  by default, so the workflow failed at startup on every PR and merged nothing. It triggers on
  `pull_request`, runs only for Dependabot's own PRs on runs Dependabot triggered, and merges with a
  merge commit instead of a squash, since the changelog and commit messages cite SHAs.
* `tournament.sh` (and `aws.sh`) take `TRACE=1`: cutechess's timestamped protocol trace, cut to `go`,
  `bestmove`, `isready` and `readyok`, goes to `trace.log`, and `vmstat` samples the host every 5 s into
  `vmstat.log`. Matching `go` and `bestmove` lines give each move's latency as cutechess measures it.
* `rate.sh` overcounted failures: cutechess's end-of-match summary repeats each reason
  (`"Loss: White loses on time": 1`, `"Win: White loses on time": 1`), so one time loss showed as
  three. It now skips those summary lines, and `aws.sh status` counts only finished games lost on time.
* `tools/elo/jvm-bench.py` compares jars as well as JVM options: a variant's optional third field
  names a jar (`--variant 'label|options|jar'`), and `aws.sh jvm-bench` uploads `BENCH_JARS` for
  it (each as `jars/<parent dir>/e.jar`; names must be distinct and match `[A-Za-z0-9._-]+`). All
  variants must search the same node counts, so it times speed changes on a quiet instance (local
  timings swing about 15% under load).

Transposition table
* Table entries are sized at their real 24 bytes. Each entry uses three 8-byte arrays but was sized
  as one, so a table used 3x its requested memory (`Hash` 16: 2,097,152 entries in 48 MB). The entry
  count is now the largest power of two that fits (16 MB: 524,288 entries in 12 MB), and the table
  rejects sizes outside 1-4096 MB (the UCI `Hash` option still rounds down to a power of two in
  1-256 MB). Node counts on the benchmark positions move by under 0.1% (Ruy Lopez depth 8 103,619 ->
  103,531; kiwipete depth 6 147,046 -> 147,059; midgame depth 7 203,010 -> 203,074), with the same
  best moves and times. `perf-results/baseline.csv` is re-recorded (startpos +3 nodes). Elo of this
  and the next two table changes together: +3 (95% CI -4 to +10, LOS 80%) over 6,000 games against
  main 80c8498: no strength change, as expected. No losses on time; one connection stall (the
  previous 9,000-game run had two). AWS spot cost about $1.71.
* The white and black players share one table, so the UCI `Hash` option bounds the engine's total
  table memory: `Hash` 16 allocated 96 MB before these changes (two 48 MB tables) and 12 MB now.
  Each search clears the table first and only one player searches at a time, so sharing changes no
  result.
* `hashfull` counts occupied slots instead of writes, so it no longer exceeds 1000.

Search
* Killer and history move ordering. The main search orders the hash move, then captures and
  promotions (MVV-LVA; en passant counts as a pawn capture), then the two killer moves for the ply
  (quiet moves that recently caused a cutoff there), then quiet moves by a history score (depth
  squared per cutoff, by side and from/to square). Killers reset each search; history is halved.
  Same scores and PVs on the benchmark positions, with fewer nodes: Ruy Lopez depth 8 11.05M ->
  5.37M nodes (7.9 s -> 3.6 s); midgame depth 7 7.22M -> 3.12M (5.9 s -> 1.7 s); kiwipete depth 6
  unchanged. `perf-results/baseline.csv` is re-recorded.
* Principal variation search. After the first move, moves are searched with a null window around
  alpha to prove they are no better; one that beats alpha (but not beta) is searched again with the
  full window. Exact: scores and PVs are unchanged, and a new test checks the search score against
  a plain full-width negamax. Nodes vs killer/history ordering: Ruy Lopez depth 8 5.37M -> 3.48M
  (3.6 s -> 2.5 s); kiwipete depth 6 911k -> 585k (0.55 s -> 0.36 s); midgame depth 7 3.12M ->
  2.73M (1.7 s -> 1.5 s).
* Null-move pruning. Where the static evaluation is already at or above beta, the side to move
  passes (`Game.makeNullMove`) and a search reduced by 2 plies (3 above depth 6) checks whether the
  opponent can do anything about it; if not, the node cuts off. Skipped in check, at the root, right
  after another null move, near mate scores, and without knights, bishops, rooks or queens
  (zugzwang). A mate found after a pass returns beta, and null-move cutoffs aren't stored in the
  transposition table (entries searched below a null move are, as in most engines: each is still a
  search of its position). Repetition checks (`isDrawForSearch`, `isRepetition`) don't look past a
  null move, and `ChessAIEvaluator` no longer scores the position after one as a draw. Not exact, but same
  scores and PVs on the benchmark positions: Ruy Lopez depth 8 3.48M -> 1.03M nodes (2.5 s -> 0.87 s);
  midgame depth 7 2.73M -> 1.35M (1.45 s -> 0.72 s); kiwipete depth 6 unchanged.
* Late-move reductions. From depth 3, quiet moves after the first three are searched 1 ply
  shallower (2 from the sixth move at depth 6 and up) with a null window, and again at full depth
  only if they beat alpha. Never the hash move, captures, promotions, killers, checking moves, or
  moves out of check. Not exact: the exact-score tests in `SearchCorrectnessTest` now run at the
  deepest depth no reduction or null move applies at (2). Nodes vs null-move pruning: Ruy Lopez
  depth 8 1.03M -> 104k (0.9 s -> 0.2 s; best move a4b3 -> b1c3, score -5 -> -6); kiwipete depth 6
  588k -> 147k (0.36 s -> 0.16 s); midgame depth 7 1.35M -> 203k (0.72 s -> 0.21 s), same scores
  and PVs. `perf-results/baseline.csv` is re-recorded.
* Named constants replace magic numbers in the search, move ordering, repetition checks and
  bitboard code: piece values and `mvvLva()` in `MvvLvaMoveComparator`, reduction depths and
  `DRAW_SCORE` in `AlphaBetaPlayerWithTT`, repetition distances in `Game`, and direction shifts
  (`Board.RANK_STEP`, `FILE_STEP`, `DIAGONAL_STEP`, `ANTI_DIAGONAL_STEP`). No behaviour change:
  node counts are identical.
* Board geometry uses named constants: a new `Square` class names all 64 squares (`Square.E1`),
  `Board` gains `SQUARES`, `FILES`, `RANKS`, their last indices, `RANK_SHIFT`, `FILE_MASK` and
  `DOUBLE_RANK_STEP`, and `Piece` gains `PIECE_TYPES_PER_SIDE` and `COLORED_PIECE_COUNT`. The board
  journal's bit layout, the ray seeds in `Direction`, FEN characters and the castling squares in
  `CastlingHelper` (now aliases of `Square`) are named. No behaviour change: perft and node counts
  are identical.
* Move generation uses named constants: knight jump offsets by clock direction (built from
  `RANK_STEP` and `FILE_STEP`) with named board-edge limits, castling squares from `CastlingHelper`,
  en passant offsets from `DIAGONAL_STEP` and `ANTI_DIAGONAL_STEP`, magic-bitboard table sizes, and
  `Long.SIZE` for the magic shifts. No behaviour change: perft and node counts are identical.
* Game state, move packing and hashing use named constants: `Move`'s packed-long field widths,
  offsets and masks (the en passant field stays 7 bits to hold the sentinel 64), the
  transposition table's entry layout, the XorShift PRNG shifts and multiplier, SAN parsing
  characters and castling strings in `Game`, and the PGN escape character. No behaviour change:
  perft and node counts are identical.
* Evaluation, time management and UCI use named constants: the PeSTO source tables are
  `private static final` (the tables the constructor derives stay per-instance), with
  `VERTICAL_FLIP_MASK` and `MAX_PHASE`; `TimeManager` names its overhead cap and increment share
  (same integer arithmetic order); UCI tokens and option names in `App`, `GoParams`' regexes, the
  check bonus in `ChessAIEvaluator` and `AppArgs` option order are named. No main-code magic numbers
  remain. No behaviour change: perft and node counts are identical.

Tests
* No skipped tests. `BasicNegaMaxPlayerTest` and
  `AlphaBetaPlayerWithTTTest` were tagged only `FullGameTest`, which no group runs; they now run as
  unit tests. Fixed: `testFromWinningPositionForBlack` (checks the full-move counter and checkmate),
  `oddNumberedMovesAreBad` (accepts any sound first move), `testSettingOfHashSize` (actually
  resizes), and `uselessRookMove` (fixed depth, no deadline, instead of 5 s). Perft depths 6 and 7
  run in the `PerformanceTest` group. Debugging and profiling aids (`simpleVsPesto`, `tryItOut`,
  `forDebugging`, `alphaBetaVsChessAi`, the interactive `testChessAi`, `DepthTest.harness`, the
  async-profiler test) are tagged `DebugTest` instead of `@Disabled`: excluded by default rather
  than reported as skipped, and run with `-Dtest.groups=DebugTest -Dtest.excludedGroups=`. The six
  full-game tests likewise run on request with `-Dtest.groups=FullGameTest
  -Dtest.excludedGroups=DebugTest`. The long-commented-out `lessMaterialHasLowerEvaluation` is removed.
  `RandomMovePlayer` and the `BasicNegaMaxPlayer` tie-break use
  a seeded `java.util.Random`, so games between those players replay identically
  (`AlphaBetaPlayer` still breaks ties at random).
  The `allTests` profile now sets `test.groups`.
* Model and move-generation tests use named constants: expected bitboards, counts, indices and
  transposition-table scores, depths and keys are `private static final` constants in each test,
  kept as independent literals rather than derived from the production constants they check; input
  squares use `Square`.
* Search, time-management, perft and UCI tests use named constants likewise: perft node counts
  and depths, time budgets and limits, hash sizes, and `SearchCorrectnessTest` now feeds its seven
  positions through `@MethodSource` over the position array (same cases). No test changed what it
  asserts.

Build and tools
* CI (build, CodeQL, perf) runs on Corretto 27, as the AWS tournament hosts do; the code still
  compiles to `--release 25`. `remote-bootstrap.sh` installs Corretto 27 unless that exact JDK is
  present.
* `tools/elo/aws.sh jvm-bench` runs `jvm-bench.py` on one Amazon Linux 2023 spot instance
  (bootstrapped by `jvm-bench-bootstrap.sh`, self-terminating after 20 minutes): 14 engines at once per JVM
  variant, same node counts checked, reporting search time, GC pauses and memory (RSS after each search). On a
  c8g.4xlarge with Corretto 27, Serial GC beat G1 by 2.7% at 313 MB RSS vs 1,294 MB (about $0.02).
* Engines launch with `-XX:+UseSerialGC` (`build-engines.sh` launchers and `bin/app.sh`), and
  tournaments set cutechess `restart=off` explicitly. Rebuild engines to pick up the flag.
* Fixed what Checkstyle, PMD and SpotBugs found: missing `@Override`, switches without defaults,
  literal-first string comparisons, locale-free `toLowerCase` in UCI output, enum comparison with
  `==`, and default-charset byte conversions in tests.
* `tools/lint.sh` runs Checkstyle, PMD (main and test code) and SpotBugs (medium priority and up)
  through the Maven profile `lint`; any enabled finding fails. A separate CI workflow (`lint.yml`)
  runs it on pushes to `main` and on pull requests targeting `main`. Rules live in `config/lint/`, aimed at bugs rather than
  formatting, with a reason beside each excluded rule. Checkstyle enforces named constants
  (`MagicNumber`, main and test code, no exclusions; -1, 0, 1 and 2 allowed) and bans `@Disabled`
  and assumptions; PMD bans number, string and char literals in `if` conditions (allowing -1,
  0, 1, 2, 0L and 1L by literal text, so `2L` or `0.0` are flagged). PMD runs 7.31 with a newer ASM so it can
  read JDK 27 classes.

Elo
* Search changes: 9,000-game round robin at 10+0.1 on AWS (anchored to Stockfish 19 at UCI_Elo
  1320; Serial GC; about $2.29): main (13a4fc8) 1861; + killers and history (29c58a7) 1937 (+76);
  + PVS (977e61f) 1936 (-1, likelihood of superiority 45%: no measurable gain); + null-move
  pruning (444613f) 2034 (+98); + late-move reductions (ce47b65) 2076 (+42). Each +/- 11; every
  step but PVS has a likelihood of superiority of 100%. +215 in total. No time losses; 2 games
  ended on connection stalls.
* 6,000-game round robin at 10+0.1 on AWS (anchored to Stockfish 19 at UCI_Elo 1320; about $1.50):
  quiescence (fef8385) 1782; + repetition draws + both speed changes (ae325c7) 1928; + en passant
  mobility fix 1929; + stalemate before stand-pat 1926 (each +/- 11). Repetition plus the ~3.5x
  speedup are worth about +146; they were not measured separately. The en passant and stalemate
  fixes are correctness fixes and Elo-neutral (likelihood of superiority 54% and 38%).

Tooling
* `tools/elo/rate.sh` also prints bayeselo's likelihood-of-superiority table: the probability that
  each engine is stronger than each other one, for judging close pairs.

Evaluation
* Mobility no longer counts phantom en passant captures for the side that just moved. The pawn
  generators added the en passant square as a capture target for either colour; only the side to
  move can capture there (`Board.hasEnPassantTargetFor`). The search only generates moves for the
  side to move, so it was unaffected, but the evaluator counts both sides' moves and gave the
  opponent +1 mobility per pawn attacking that square.

Speed
* The evaluator counts mobility from bitboards (`Board.pseudoLegalMoveCount`) instead of generating
  both sides' pseudo-legal move lists at every leaf. The count matches the generators exactly,
  including their quirks (the en passant square counts as a capture target for either colour), so
  evaluations, node counts and PVs are unchanged. Time to depth with SimpleEvaluator, same nodes:
  Ruy Lopez depth 8 26.3 s -> 11.0 s (420k -> 1,003k nps); kiwipete depth 6 1.90 s -> 0.73 s
  (479k -> 1,252k nps); midgame depth 7 14.3 s -> 5.8 s (505k -> 1,250k nps). About 2.5x.
* The 50-move rule's 100 halfmoves is a named constant, `Game.FIFTY_MOVE_RULE_HALFMOVES`.
* Quiescence generates only captures, en passant captures and promotions when not in check
  (`Game.generateTacticalMoves`), instead of every legal move and then filtering. When there are none,
  `Game.hasLegalMove` still tells stalemate from a quiet position, usually from one safe king step.
  Same moves in the same order and the same scores, so search results are unchanged (node counts and
  PVs identical on the benchmark positions). Time to depth vs the bitboard-mobility change: Ruy Lopez
  depth 8 10.1 s -> 6.9 s (1,092k -> 1,608k nps); kiwipete depth 6 0.96 s -> 0.55 s; midgame depth 7
  5.5 s -> 3.8 s (1,318k -> 1,904k nps). About 1.5x; about 3.4-3.8x over the start of the speed work.

Search
* A checkmate on the last ply of the search is scored as mate. The search used to evaluate the
  position by material instead, so at depth 1 it preferred winning a queen to mating. On its own
  this fix generated moves only for leaves in check; quiescence (below) now handles it.
* Quiescence search. At depth 0 the search keeps playing captures, en passant and promotions until
  the position is quiet, instead of evaluating mid-exchange (e.g. counting QxP as a pawn won when
  the pawn is defended). The side to move may stand pat on the static evaluation. In check every
  legal evasion is searched and no evasions is mate (this subsumes the horizon-mate fix above).
  Stalemate is detected when moves are generated, but not after a stand-pat cutoff. Quiescence
  does not use the transposition table and its moves are not part of the PV. Capped at 128 plies.
* The search scores repetitions and the 50-move rule as draws (`Game.isDrawForSearch`). A position
  that already occurred with the same side to move, since the last capture or pawn move, scores 0
  at any main-search node below the root (quiescence plays only captures and promotions, which
  can't repeat a position). Checkmate on the 100th halfmove still scores as mate. The search used
  to ignore both rules, so it could shuffle a won position into a repetition, and never steered a
  lost one toward a draw. Draw nodes aren't stored in the transposition table, but their ancestors
  are, so a stored score can depend on the path; most engines accept this.
* Quiescence detects stalemate before standing pat. A stand-pat cutoff (or the ply cap, or a timeout)
  used to return the static score for a stalemated side; it now scores a draw. `Game.hasLegalMove`
  makes this cheap: a safe king step, or any move by an unpinned piece when not in check, proves a
  legal move exists; full generation runs only when neither does. No measurable cost on the
  benchmark positions (Ruy Lopez depth 8 7.5 s -> 7.3 s, midgame depth 7 4.2 s -> 4.3 s, same nodes).
* Elo at 10+0.1 (3,600-game round robin on AWS, anchored to Stockfish 19 at UCI_Elo 1320):
  search-quality 1554, + horizon-mate fix 1536, + quiescence 1781 (each +/- 12). Quiescence is worth
  about +227 over search-quality; the horizon-mate fix alone is within noise (-18 +/- 16).
  Repetition and 50-move draws: see the Elo section above.
* After a timeout, partial scores are no longer written to the transposition table.
* Node counts now include quiescence nodes; `perf-results/baseline.csv` is re-recorded (kiwipete
  depth 5: 72,596 -> 693,682 nodes; startpos: 33,930 -> 15,666).

Search correctness
* The engine plays the principal-variation move. It used to pick at random among root moves that
  scored equal to the best, but later root moves are searched with a narrower window, so an equal
  score is usually only an upper bound. In a probe of 8 middlegame positions (7 are kept in the test) the extra "tied" moves were worse in
  44 of 45 cases, by up to 280 centipawns, and their number grew with depth (0 at depth 3, 30 at
  depth 6). This is why deeper searches played worse. In fixed-depth round robins (no clock,
  anchored to the field average), the old build ranked depth 5 +183, 4 +106, 6 -55, 7 -233
  (1,200 games, about +/-22); the fixed build ranks 7 +241, 6 +26, 5 -58, 4 -209 (600 games,
  about +/-30).
  At 10+0.1 (1,824-game round robin on AWS, anchored to Stockfish 19 at UCI_Elo 1320) the fixed
  build rates 1528 +/- 19 against 1204 for T3 and 1201 for the time-management build: about +324
  Elo, with no time losses, disconnects or stalls.
* A transposition-table bound now ends the node only when it settles it (exact, lower bound ≥ beta,
  upper bound ≤ alpha). It no longer narrows alpha or beta, which let a fail-low be stored as an
  exact score.
* `SearchCorrectnessTest` checks the played move and root score against plain alpha-beta.
* `position fen <fen> [moves ...]` is supported; the FEN used to be ignored. A malformed FEN falls
  back to the start position, and an illegal move (and any after it) is ignored instead of crashing
  the engine or corrupting the board.
* `bestmove` prints promotions in lower case, as UCI specifies (`a7a8q`, not `a7a8Q`). Incoming moves
  are matched against the legal moves case-insensitively.

Time management
* A new `TimeManager` budgets each move as `remaining / movestogo (default 30) + 3/4 increment`,
  capped at half the remaining time, minus a safety overhead. The old code assumed 50 moves to go,
  ignored `winc`/`binc`, and planned to spend 90% of the clock when `movestogo` was 1. In 1,800
  games each at 10+0.1 and 40/10 (cutechess, `timemargin=200`) the new build lost none on time and
  had no disconnects; T3 had lost about 1% on time and up to 13% to disconnects at 10+0.1.
* The search reads the clock every 256 nodes using its own counter, instead of every 4096 nodes of
  `nodesVisited`, and no longer skips the check at nodes with a single legal reply. The clock is
  injectable (`Timer`), so most timeout tests use a fake clock; one wall-clock test checks a 100 ms
  budget returns within 2 s.
* `go`, `go infinite`, `go depth N` and `go movetime N` no longer throw. `go` is parsed token by
  token (`GoParams`); unknown tokens are ignored. `infinite` (even with a clock or `movetime`) or no
  clock means no deadline (search to the configured depth). Out-of-range numbers are clamped. `depth N` applies to that move only.
* Added the `Move Overhead` UCI option (default 30 ms, 0–5000), used to reserve time for GUI and
  pipe latency.
* A root position with one legal move returns it immediately.
* `Hash` is advertised as 1–256 MB (default 16) instead of free memory, and is rounded down to a
  power of two.
* The transposition table is no longer reallocated on every `position` command, which GUIs send
  before every move: that allocated 96 MB per move across both players. It is allocated again only
  when the hash size changes; it is still cleared before each search. At 10+0.1 the engine now
  reaches depth 8.8 on average, against 6.4 for T3.
* `stop` is still unsupported: the search runs on the input thread.

Search
* The search is fully deterministic: the principal variation, transposition-table entries, and node
  counts are reproducible. (The move played was then still randomised among equal-scoring root
  moves; see Search correctness above for why that was removed.)

Performance
* The board keeps its aggregate bitboards (occupied, white, black, and each colour without its
  king) up to date on every square change instead of recomputing them from all twelve piece boards
  after every move. Perft throughput rose 9–29% (median of three runs; start position depth 5:
  5.6M → 7.2M nodes/s). Node counts are unchanged.
* `move`/`undo` use make/unmake instead of copy-make. Each move used to copy all piece boards and
  the 64-square piece cache into a new history record (about 790 bytes); now the board journals
  each square change and `undo` rolls the journal back, restoring scalars directly. Move history is
  a set of preallocated arrays. Allocation fell 86% and perft throughput rose a further 14–38%
  (start position depth 5: 7.2M → 10.0M nodes/s; 1.8× the original). The full EPD suite at depth 5
  runs in 37 s, down from 63 s. Node counts are unchanged.
* Removed `Board.setBoards`, `setPieceCache`, `copyOfBoards` and `copyOfPieceCache`. Nothing calls
  them any more, and replacing the board wholesale between `move` and `undo` would invalidate the
  journal.
* Added `BoardStateConsistencyTest`, which walks every EPD position to depth 3 and checks after each
  move and undo that the cached bitboards match a full recomputation and that undo restores the
  FEN, Zobrist key and piece boards exactly. Extra positions with en passant targets (including
  pinned en passant) cover captures the EPD roots never start with, and a 200-ply line checks that
  history grows and unwinds exactly.
* `Board.setByBoard` asserts its square is empty, the one-piece-per-square rule the incremental
  bitboards rely on.
* Legal move generation no longer makes and undoes every pseudo-legal move to test it. It computes
  the checking pieces and pinned pieces once per position, then decides each move from bitboards:
  king moves by testing the destination with the king lifted off, other moves against the check
  and pin masks. Castling, en passant captures and en-passant-creating double pushes still use
  make/undo (making them can clear the move's en passant target). Fast-path captures record their
  captured piece, as making the move did, so move ordering is unchanged. Perft throughput rose a
  further 1.7–2.6× (start position depth 5: 10.0M → 17.1M nodes/s; EPD suite depth 4: 9.5M →
  24.9M; 3.1–3.4× the original). The full EPD suite at depth 5 runs in 11.5 s, down from 37 s.
  Node counts and move order are unchanged.
* Added `LegalMoveFilterTest`, which checks the new filter against the old make/undo filter move
  for move, in order and field by field, across every EPD position to depth 3 and pin, check and
  en passant positions to depth 4, and `LinesTest`, which checks the between-square and line tables
  for every square pair against step-by-step geometry.

Performance testing
* Added an A/B benchmark and a deterministic node-count regression gate for hash-move ordering; the
  gate runs in the normal test suite, so every PR is protected.
* Added a perft move-generation throughput benchmark, tracked over time in CI with
  github-action-benchmark. See [performance testing](performance-testing.md).
* `mvn test -Dtest.groups=PerformanceTest` now passes on a fresh clone. `DepthTest` creates its
  `profile/` directory, no longer divides by zero on sub-millisecond runs, and reports the total
  node count across all positions (it logged only the last position, understating EPD-suite
  throughput about 50-fold). `simplifiedDepthTest` now asserts its perft count.
* `DepthTest` covers all 126 EPD positions. Its parser required a `D6` count, so it silently
  skipped kiwipete, which lists only D1–D5. It now asserts every line parses.
* The benchmarks restore the root log level when they finish, so they no longer silence later test
  classes in the same JVM.
* async-profiler in `DepthTest` is opt-in with `-Dprofile=true`, so ordinary runs are not sampled.
* Surefire picks up `*Benchmark` classes, so the performance group runs `PerftBenchmark` and
  `HashMoveOrderingBenchmark` without naming them.
* `PerftBenchmark` adds a whole-suite metric (126 EPD positions, depth 4) for a broader throughput
  signal.

Strength testing
* Added `tools/elo/`: scripts that build engines from git refs, run cutechess-cli round robins
  against a strength-limited Stockfish anchor, rate them with bayeselo, and split a run across AWS
  spot instances (about 1,000 games an hour per instance, self-terminating). An engine directory
  can carry its own time control for time-odds matches, and runs can skip the anchor. See
  [tournament testing](tournament%20testing%20marks%20chess.md).
* Rewrote the tournament testing guide: the old commands used fixed-depth engines (speed never
  shows), `tc=40/N` (the engine loses on time on the last move of each period), no opening book, a
  removed Stockfish option and stale paths.
* Measured the perf work: 5,000 games at 10+0.1, anchored to Stockfish 19 at UCI_Elo 1320. Base
  1229, T1 1216, T2 1214, T3 1187 (±12); only T3's drop is outside noise. Fixed-depth tests found
  no difference between the builds (identical node counts on 60 positions; T3 and base level at
  depth 4), and base given 1.4× the time loses 28 ± 14 to itself, so the engine plays worse when it
  searches deeper. The missing quiescence search is the likely cause, still to be tested.

Build & CI
* Upgraded the language target to Java 25 (from 17) and refreshed dependencies and Maven plugins to
  their latest releases (JUnit 5.14, AssertJ 3.27, Guava 33.4, Logback 1.5.34, SLF4J 2.0.17 off the
  alpha, JaCoCo 0.8.15, async-profiler 4.4). JaCoCo now runs on current JDKs, so coverage no longer
  needs to be skipped locally.
* Removed an erroneous `jacoco-maven-plugin` entry from `<dependencies>` (it belongs only in the
  build plugins) which had pulled build-time libraries onto the application classpath.
* Bumped GitHub Actions to current major versions (checkout v7, setup-java v5, codecov v7,
  dependency-submission v5), clearing the Node 20 runtime deprecation.
* Fixed the CI build, which failed on the deprecated `actions/upload-artifact@v2`.
* Replaced the self-committing JaCoCo coverage badge with Codecov, so CI no longer commits to `main`
  on every run.

Security
* Resolved the open Dependabot alerts: Logback (logback-core arbitrary-code-execution and related,
  via 1.5.34), AssertJ (XXE in `isXmlEqualTo`, via 3.27.7), and plexus-utils (directory traversal —
  removed from the application classpath, and pinned to 3.6.1 on the JaCoCo plugin).

## v1.1 20260621

Bugs
* 50 move rule accounts for moves from both players.
* PGN parser no longer loses moves due to greedy commenting parsing.
* PeSTO evaluator scores correctly. Its piece-value, game-phase and board-orientation
  tables were misaligned with the engine's piece indexing, so the start position scored
  -398 instead of 0.
* The black player is built with the black colour (it was constructed as white).
* FEN move counters round-trip. The half-move clock and full-move counter are stored
  independently, seeded from the loaded FEN, and restored on undo, so loading and
  re-emitting a FEN preserves both counters and the 50-move rule reflects the loaded clock.
* Zobrist keys give the piece-square, castling, en-passant and side-to-move categories
  disjoint index ranges, eliminating key collisions that could produce false
  threefold-repetition draws.

Search
* Checkmate and stalemate are scored at terminal nodes, so the engine reliably finds
  forced mate (preferring shorter mates) and treats stalemate as a draw.
* The transposition table's stored best move is searched first (hash-move ordering) and is
  validated against the legal moves, so a colliding entry can never surface an illegal move.
* Transposition table mate scores are corrected by the search distance from the root rather
  than the absolute game move number, keeping stored mate scores valid across searches.
* Move tie-breaks are randomised only at the root; interior nodes are deterministic, making
  the principal variation reproducible.

Evaluation
* End-game detection is computed per position instead of latching a flag and mutating shared
  state, so reaching an end game in one search line no longer corrupts the evaluation of
  later, piece-rich positions (or the opponent, who shares the evaluator).

## v1. 20240322
Chess Engine / Chess move generator written in Java.  

Engine:
* Bitboards to represent the board
* Magic bitboard move generator
* Basic UCI protocol

Search
* Alpha/Beta search (negascout) and iterative deepening
* Transposition Tables
* MVV-LVA move ordering

Evaluation
* Material counting
* Piece-Square Tables

#### Elo calculation is as follows:
WIP: Feedback welcomed.

Assuming Stockfish 15 Elo with limited strength has an Elo of 1350, and I use SPRT to evaluate whether I'm within
50 Elo (not stronger), then Mark's Chess it is at least 50 Elo weaker than Stockfish.

```bash
cutechess-cli \
  -engine cmd=./bin/app.sh  name="ABTTd4-se"  arg="-w AlphaBetaPlayerWithTT -b AlphaBetaPlayerWithTT -wd 100 -bd 100 -e SimpleEvaluator"  dir=$MARKS_CHESS_DIR \
  -engine cmd=/usr/local/bin/stockfish option.UCI_LimitStrength=true "option.Use NNUE=false" \
  -each proto=uci \
    tc=40/15 \
  -pgnout $MARKS_CHESS_DIR/log/output_pgn_file.pgn \
  -sprt elo0=0 elo1=50 alpha=0.05 beta=0.05 \
  -recover \
  -concurrency 8 \
  -games 2 \
  -rounds 2500 \
  -repeat 2 \
  -maxmoves 200 \
  -ratinginterval 10 \
  > $MARKS_CHESS_DIR/log/output_engine_evaluators.log 2>&1
```

```text
Finished game 97 (ABTTd4-se vs Stockfish 15.1): * {No result}
Score of ABTTd4-se vs Stockfish 15.1: 38 - 51 - 5  [0.431] 94
    ...      ABTTd4-se playing White: 20 - 24 - 3  [0.457] 47
    ...      ABTTd4-se playing Black: 18 - 27 - 2  [0.404] 47
    ...      White vs Black: 47 - 42 - 5  [0.527] 94
Elo difference: -48.4 +/- 69.8, LOS: 8.4 %, DrawRatio: 5.3 %
SPRT: llr -3.03 (-103.0%), lbound -2.94, ubound 2.94 - H0 was accepted
```
