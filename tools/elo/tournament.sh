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

cutechess-cli "${args[@]}" \
  -each proto=uci timemargin=200 restart=off \
  -tournament round-robin \
  -openings "file=$BOOK" format=pgn order=random -repeat \
  -games 2 -rounds "$ROUNDS" -concurrency "$CONCURRENCY" -recover -maxmoves 200 -srand "$SEED" \
  -ratinginterval 50 \
  -pgnout "$OUT/games.pgn" > "$OUT/cutechess.log" 2>&1

touch "$OUT/DONE"
echo "$OUT"
