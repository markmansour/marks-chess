#!/bin/bash
# Round robin of every engine in $ENGINES_DIR plus a strength-limited Stockfish anchor.
# Runs locally or on the AWS instance (see aws.sh). Settings come from the environment:
#
#   ENGINES_DIR  engines built by build-engines.sh  (default $ELO_HOME/engines)
#   BOOK         PGN opening book                    (default $ELO_HOME/books/8moves_v3.pgn)
#   TC           cutechess time control              (default 10+0.1; see docs before using 40/N)
#   ROUNDS       rounds per pairing, 2 games each    (default 56)
#   CONCURRENCY  games at once                       (default 2; ~7 on a 16-core instance)
#   ANCHOR_ELO   Stockfish UCI_Elo                   (default 1320, Stockfish's minimum; "none" for no anchor)
#   OUT          results directory                   (default $ELO_HOME/runs/<timestamp>)
#   SEED         opening-order seed, for reproducible runs (default: random, recorded in settings.txt)
#   TRACE        1: also write $OUT/trace.log, cutechess's timestamped protocol trace cut to go, bestmove,
#                isready and readyok, and $OUT/vmstat.log, host CPU and memory every 5 s (default 0)
#
# An engine directory may hold a "tc" file to override TC for that engine (time-odds matches).
set -euo pipefail

ELO_HOME=${ELO_HOME:-$HOME/.cache/chess-elo}
ENGINES_DIR=${ENGINES_DIR:-$ELO_HOME/engines}
BOOK=${BOOK:-$ELO_HOME/books/8moves_v3.pgn}
TC=${TC:-10+0.1}
ROUNDS=${ROUNDS:-56}
CONCURRENCY=${CONCURRENCY:-2}
ANCHOR_ELO=${ANCHOR_ELO:-1320}
OUT=${OUT:-$ELO_HOME/runs/$(date +%Y%m%d-%H%M%S)}
TRACE=${TRACE:-0}
VMSTAT_INTERVAL_S=5
STOCKFISH=${STOCKFISH:-stockfish}
SEED=${SEED:-$(( (RANDOM << 15) | RANDOM ))}

[ -f "$BOOK" ] || { echo "opening book not found: $BOOK" >&2; exit 1; }
mkdir -p "$OUT"

args=()
for dir in "$ENGINES_DIR"/*/; do
  [ -x "${dir}run.sh" ] || continue   # also skips the literal glob when the directory is empty
  name=$(basename "$dir")
  tc=$TC; [ -f "${dir}tc" ] && tc=$(cat "${dir}tc")
  args+=(-engine "name=$name" "cmd=${dir}run.sh" "dir=$dir" "tc=$tc")
  echo "$name: $(cat "${dir}COMMIT") tc=$tc" >> "$OUT/engines.txt"
done
[ ${#args[@]} -gt 0 ] || { echo "no engines in $ENGINES_DIR" >&2; exit 1; }

if [ "$ANCHOR_ELO" = none ]; then
  anchor=none
else
  anchor=sf$ANCHOR_ELO
  args+=(-engine "name=$anchor" "cmd=$STOCKFISH" "tc=$TC" option.UCI_LimitStrength=true "option.UCI_Elo=$ANCHOR_ELO" option.Threads=1 option.Hash=16)
fi

cat > "$OUT/settings.txt" <<EOF
tc=$TC rounds=$ROUNDS games_per_pairing=$((ROUNDS * 2)) concurrency=$CONCURRENCY anchor=$anchor seed=$SEED
book=$(basename "$BOOK") host=$(hostname) started=$(date -u +%Y-%m-%dT%H:%M:%SZ)
java=$(java -version 2>&1 | head -1)
stockfish=$("$STOCKFISH" quit 2>/dev/null | head -1)
EOF

debug=()
vmstat_pid=
stop_vmstat() { if [ -n "$vmstat_pid" ]; then kill "$vmstat_pid" 2>/dev/null || true; fi; }
trap stop_vmstat EXIT   # also when cutechess fails and set -e ends the script
if [ "$TRACE" = 1 ]; then
  debug=(-debug)
  if command -v vmstat > /dev/null; then
    vmstat -t "$VMSTAT_INTERVAL_S" > "$OUT/vmstat.log" &
    vmstat_pid=$!
  fi
fi

# With -debug, cutechess writes every protocol line ("<ms> >engine(n): ..." or "<ms> <engine(n): ...") to stdout.
# Those go to trace.log, cut to the lines that time a move or a ping; everything else stays in cutechess.log.
cutechess-cli "${args[@]}" \
  -each proto=uci timemargin=200 restart=off \
  -tournament round-robin \
  -openings "file=$BOOK" format=pgn order=random -repeat \
  -games 2 -rounds "$ROUNDS" -concurrency "$CONCURRENCY" -recover -maxmoves 200 -srand "$SEED" \
  -ratinginterval 50 ${debug[@]+"${debug[@]}"} \
  -pgnout "$OUT/games.pgn" 2>&1 \
  | awk -v trace="$OUT/trace.log" '
      /^[0-9]+ [<>]/ { if ($0 ~ /: (go|bestmove|isready|readyok)/) { print > trace; fflush(trace) } next }
      { print; fflush() }' > "$OUT/cutechess.log"   # flushed per line: status and mid-run fetches see the latest

touch "$OUT/DONE"
echo "$OUT"
