# Tournament Testing
I use [cutechess-cli](https://github.com/cutechess/cutechess) to play tournaments and
[bayeselo](https://www.remi-coulom.fr/Bayesian-Elo/) (`bin/bayeselo`) to turn the games into ratings.
See the [debugging guide](debugging.md) for single-game debugging.

## Setup
* **cutechess-cli**: follow the [macOS build guide](https://github.com/cutechess/cutechess/wiki/Building-from-source#macos),
  then `make install`.
* **Stockfish** as the rating anchor: `brew install stockfish` (Stockfish 19 at the time of writing).
* **This engine**: build the runnable jar, which `bin/app.sh` launches:
  ```bash
  mvn package assembly:single -DskipTests -Djacoco.skip=true
  ```
* **Opening book**: required, or a deterministic engine replays the same games. A **PGN** book
  works with every build; builds before `position fen` support ignore EPD/FEN books. Stockfish's
  [8moves_v3.pgn](https://github.com/official-stockfish/books) (34,700 openings) works well.

## Things that skew results
* **Fixed depth hides speed.** With `-wd 4 -bd 4` the engine plays the same moves however fast it is.
  Use `-wd 100 -bd 100` (depth cap only; the clock decides) to measure anything speed-related.
* **Repeating time controls (`tc=40/N`) were risky before the time-management fix.** On the last
  move before the control (`movestogo 1`) the old engine budgeted 90% of its remaining time. It
  lost games this way on an overloaded laptop, though not on AWS with `timemargin=200`. Builds with
  `TimeManager` cap any move at half the remaining time. Increment controls such as `tc=10+0.1`
  remain the default.
* **Overloading the machine causes losses on time**, even for Stockfish. On an 8-core (4 performance +
  4 efficiency) Mac, keep `-concurrency 2` and add `timemargin=200` to absorb JVM pauses.
* **Stockfish's strength limit.** `option.UCI_LimitStrength=true` with `option.UCI_Elo=N` (minimum 1320,
  the default). Since Stockfish 16, `UCI_Elo` is calibrated against CCRL 40/4 ratings at 60s+0.6s, so at
  faster controls the anchor is approximate. `Use NNUE` no longer exists (removed in 16.1); Stockfish 19
  prints `No such option` and ignores it.

## Running a tournament
Round robin of engine builds plus the Stockfish anchor. `build-engines.sh` puts each build in
`$ELO_HOME/engines/<name>/` with a `run.sh` that starts it with time-managed search:

```bash
E=$HOME/.cache/chess-elo   # engines/<name>/ and books/
cutechess-cli \
  -engine name=base cmd=$E/engines/base/run.sh dir=$E/engines/base \
  -engine name=t3   cmd=$E/engines/t3/run.sh   dir=$E/engines/t3 \
  -engine name=sf1320 cmd=stockfish option.UCI_LimitStrength=true option.UCI_Elo=1320 option.Threads=1 option.Hash=16 \
  -each proto=uci tc=10+0.1 timemargin=200 \
  -tournament round-robin \
  -openings file=$E/books/8moves_v3.pgn format=pgn order=random -repeat \
  -games 2 -rounds 56 -concurrency 2 -recover -maxmoves 200 -ratinginterval 50 \
  -pgnout games.pgn > cutechess.log 2>&1
```

`-games 2 -repeat` plays each opening twice with colours swapped. Use `-sprt elo0=0 elo1=10 alpha=0.05 beta=0.05`
with two engines to stop as soon as a change is proven better or worse.

## Scripts (`tools/elo/`)
The commands above are wrapped in scripts, so a run is repeatable:

```bash
tools/elo/build-engines.sh base=f6f2c27 new=HEAD   # one jar per git ref, in ~/.cache/chess-elo/engines/
tools/elo/tournament.sh                            # round robin + Stockfish anchor (TC, ROUNDS, CONCURRENCY, SEED)
tools/elo/rate.sh ~/.cache/chess-elo/runs/<run>    # bayeselo ratings plus a failure summary
```

The default (`ROUNDS=56`, 112 games per pairing) is exploratory: about ±50 Elo per engine with five
engines. Rating claims need several times more games; set `ROUNDS` accordingly.

## Running on AWS
`tools/elo/aws.sh` runs the same tournament on a spot instance (`c8g.4xlarge`, 16 Graviton4 cores, about
$0.22–0.27/hour in us-west-2), about three times faster than the laptop:

```bash
tools/elo/aws.sh setup                   # once: key pair + security group (SSH from your current IP only)
ROUNDS=250 tools/elo/aws.sh start        # launch, install tools, upload engines, start (CONCURRENCY=7)
tools/elo/aws.sh status                  # games finished so far
tools/elo/aws.sh fetch                   # download results and rate them
tools/elo/aws.sh stop                    # terminate the instance
```

Every instance terminates itself after `MAX_HOURS` (default 8), so a forgotten instance cannot keep billing.
A failed launch terminates the instances that failed to provision once provisioning finishes. `aws.sh teardown` deletes the key pair and security group.

## Calculating Elo
Rate all games together and pin Stockfish to its `UCI_Elo`. Ratings are then on a scale anchored to
Stockfish 19 at 1320 under these conditions, not a portable absolute Elo; compare runs only when the anchor,
time control and hardware match:

```
% ./bin/bayeselo
ResultSet>readpgn games.pgn
ResultSet>elo
ResultSet-EloRating>mm
ResultSet-EloRating>exactdist
ResultSet-EloRating>offset 1320 sf1320
ResultSet-EloRating>ratings
```

The `+`/`-` columns are 95% intervals. Differences of 10–20 Elo need thousands of games to resolve.

# History of Results
## Version 2 - 20261226 (make/unmake perf work)
Engines built from `f6f2c27` (base) and the perf commits T1–T3 on `perf/make-unmake`, all running
`AlphaBetaPlayerWithTT` with time-managed search.

```bash
tools/elo/build-engines.sh base=f6f2c27 t1=4f5c780 t2=393d78d t3=b01092e
INSTANCES=5 ROUNDS=250 CONCURRENCY=7 MAX_HOURS=3 tools/elo/aws.sh start
tools/elo/aws.sh fetch && tools/elo/aws.sh stop
```

5,000 games, tc 10+0.1, 8moves_v3 book, 5 × c8g.4xlarge spot. Anchored to Stockfish 19 at UCI_Elo
1320 (anchored scale, not CCRL):

```
Rank Name     Elo    +    - games score oppo. draws
   1 sf1320  1320   12   12  2000   63%  1211    4%
   2 base    1229   12   12  2000   50%  1234   13%
   3 t1      1216   11   12  2000   47%  1237   12%
   4 t2      1214   12   11  2000   47%  1238   13%
   5 t3      1187   12   12  2000   43%  1245   12%
```

64 games (1.3%) ended in time losses, disconnects or stalls, spread evenly across engines.

Only T3's drop is clear: base − t3 is 42 ± 17. Base − t1 (13) and base − t2 (15) are within
noise (about ±17). Follow-up tests:

| Test | Result |
|---|---|
| Node counts, 60 positions at fixed depth 5 | identical for all four builds |
| base vs t3 at fixed depth 4, 400 games | level, −10 ± 27 for base |
| Real search speed (same 60 positions) | t3 about 1.4× base (perft: 3.1–3.4×) |
| base at 10+0.1 vs base at 14+0.14, 1,000 games | the base with more time loses, −28 ± 14 |

The tests found no fixed-depth difference between the builds, and giving base more time made it
weaker. That fits the faster builds losing by searching deeper rather than by searching differently.
The missing quiescence search is the likely cause, but untested. Two more
findings: about 13% of games in the time-odds run ended in engine disconnects (9 in the 5,000-game
run), and `go infinite` crashes the engine because it expects `wtime`/`btime`.

## Version 1 - 20240317
[git sha 8f50187](https://github.com/markmansour/marks-chess/tree/8f50187)
```bash
cutechess-cli \
  -engine name="ABTTdinf" cmd=./bin/app.sh arg="-w AlphaBetaPlayerWithTT -b AlphaBetaPlayerWithTT -wd 100 -bd 100" dir=$MARKS_CHESS_DIR \
  -engine cmd=/usr/local/bin/stockfish option.UCI_LimitStrength=true "option.Use NNUE=false" \
  -each proto=uci tc=40/60 \
  -pgnout $MARKS_CHESS_DIR/log/output_pgn_file.pgn \
  -recover \
  -concurrency 8 \
  -games 2 \
  -rounds 50 \
  -debug \
  > $MARKS_CHESS_DIR/log/output_engine.log 2>&1
```

### From cutechess
```
Finished game 100 (Stockfish 15.1 vs ABTTdinf): 0-1 {Black mates}
Score of ABTTdinf vs Stockfish 15.1: 41 - 58 - 1  [0.415] 100
...      ABTTdinf playing White: 27 - 23 - 0  [0.540] 50
...      ABTTdinf playing Black: 14 - 35 - 1  [0.290] 50
...      White vs Black: 62 - 37 - 1  [0.625] 100
Elo difference: -59.6 +/- 69.6, LOS: 4.4 %, DrawRatio: 1.0 %
SPRT: llr 0 (0.0%), lbound -inf, ubound inf

Player: ABTTdinf
   "Draw by 3-fold repetition": 1
   "Loss: Black disconnects": 2
   "Loss: Black mates": 22
   "Loss: White disconnects": 1
   "Loss: White mates": 33
   "Win: Black loses on time": 2
   "Win: Black mates": 14
   "Win: White mates": 25
Player: Stockfish 15.1
   "Draw by 3-fold repetition": 1
   "Loss: Black loses on time": 2
   "Loss: Black mates": 14
   "Loss: White mates": 25
   "Win: Black disconnects": 2
   "Win: Black mates": 22
   "Win: White disconnects": 1
   "Win: White mates": 33
Finished match
```

### bayeselo Elo
```
Rank Name             Elo    +    - games score oppo. draws
  1 Stockfish 15.1    36   33   32   100   59%   -36    1%
  2 ABTTdinf         -36   32   33   100   42%    36    1%
```


