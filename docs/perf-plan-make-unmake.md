# Perf plan: harness fixes, incremental caches, make/unmake

Branch: `perf/make-unmake`. Scope: steps 0–2 of the profiling plan (2026-12-17).

## Baseline (before any change)

Profiled with async-profiler on the 126-position EPD suite, perft depth 5 (382,938,880 nodes), JDK 25.

- `Game.cleanUpMoves` (make+undo per pseudo-legal move): 82% inclusive CPU
- `Board.calculateAllCacheBoards` / `calculateOccupied`: 28% (12-board OR after every update and undo)
- `Game.undo` → `Board.setBoards`: 17% (array copy + cache recompute)
- Allocation: ~790 bytes per `move()`; `Piece[64]` + `long[13]` snapshots = 78% of bytes allocated
- Throughput: `PerftBenchmark` startpos d5 5.9M nps, kiwipete d4 6.7M nps; EPD d5 ≈ 14.6M nps in `DepthTest`

## Invariants (every task)

- `DepthTest` perft counts exact for all 126 positions, depths 1–5.
- Unit suite green, including `HashMoveOrderingRegressionTest`.
- Move generation **order unchanged** → `perf-results/baseline.csv` reproduces byte-for-byte.
- Zobrist key after `move` and after `undo` identical to before (existing tests + new assertion).
- `Game`'s public API unchanged.

## Tasks

### T0 — Fix the performance harness
1. `DepthTest`: create `./profile/` if absent.
2. `DepthTest`: sum `perftCount` across positions; guard divide-by-zero on milliseconds.
3. `DepthTest`: async-profiler opt-in via `-Dprofile=true` (off by default).
4. `pom.xml`: Surefire includes `**/*Benchmark.java` so `-Dtest.groups=PerformanceTest` runs the benchmarks.
5. Add `PerftBenchmark` EPD-suite metric (d4, all 126 positions) for a broader, faster throughput signal.

Done when: `mvn test -Dtest.groups=PerformanceTest -Djacoco.skip=true` passes on a fresh clone and reports correct nps.

### T1 — Maintain cache boards incrementally
- `setByBoard`, `clearByBoard`, `clearLocation` update `occupied`, `white`, `black`, `whiteWithoutKing`, `blackWithoutKing` with one bit operation each (per-piece-index lookup tables for colour / king).
- Remove `calculateAllCacheBoards()` from `Board.update`. Keep it for bulk paths (`setBoards`, constructors).
- Debug-only consistency assertion (`assert cachesConsistent()`) after `update`, enabled in tests (`-ea`).

Done when: invariants hold; `calculateOccupied` disappears from the profile.

### T2 — Replace copy-make with a change journal (make/unmake)
- `Board` keeps an `int[]` journal. Each primitive that changes a square appends one packed entry
  `(op, boardIndex, pieceIndex, location)`. `Board.mark()` returns the journal length; `Board.rollback(mark)`
  reverses entries back to the mark (set↔clear), updating boards, piece cache and cache boards, skipping Zobrist (the
  key is restored wholesale from history).
- `Game.History` record + `ArrayList<History>` → preallocated parallel primitive arrays (`Move[]`, `int[]` mark,
  en passant, castling, clocks; `long[]` hash; `boolean[]` check), grown on demand (games have no depth limit).
- `undo`: `rollback(mark)`, then restore scalars; set en passant / castling fields directly (no Zobrist work), then
  `forceZobristKey`.
- `doesMoveExposeCheck`: use mark/rollback instead of copying boards and piece cache. The probe is not in `Game`
  history, so it must still save and restore en passant (field set directly, no Zobrist work) and force the saved
  Zobrist key afterwards. (Codex review.)
- Clocks, explicitly: `undo` keeps decrementing `clock` (its current invariant) and restores the halfmove and fullmove
  counters from history. Active colour stays a symmetric flip. (Codex review.)
- `Move` objects keep the mutations made during make (`setCapturePiece`, `clearEnPassant`), as today; changing that is
  out of scope.
- Journal recording starts after construction / FEN population (clear it at the end of each constructor), so setup
  writes are never rolled back.
- T1 lookup tables treat `Piece.EMPTY` (board index 12) as contributing to no colour cache, matching
  `calculateAllCacheBoards`. (Codex review.)
- Remove `copyOfBoards`/`setBoards`/`setPieceCache` from hot paths (keep methods if still used elsewhere).

Done when: invariants hold; `move()` allocates nothing but its history slot growth; profile shows no `long[]`/`Piece[]`
allocation from `Game.move`.

## Results

Medians of three `PerftBenchmark` runs (nodes/s); `DepthTest` EPD d5 wall time.

| | Baseline | T1 | T2 |
|---|---|---|---|
| startpos d5 | 5.57M | 7.20M | 9.97M (1.79×) |
| kiwipete d4 | 6.90M | 8.25M | 9.44M (1.37×) |
| EPD suite d4 | 7.30M | 7.98M | 9.46M (1.30×) |
| DepthTest EPD d5 (126 positions) | — | 63 s | 37 s |

Allocation per EPD d4 pass: 9.7 GB → 1.4 GB. Remaining allocation is `Move` objects and move-list arrays (step 4 of
the wider plan); remaining CPU is dominated by legality checking via make/undo in `cleanUpMoves` (step 3).

## Measurement protocol

Per task: run `PerftBenchmark` 3× and take the median; record EPD d5 time from `DepthTest`. Report against the baseline
above. Node counts must not change.

## Review

Each task's plan and diff is reviewed by Codex (read-only) before commit.
