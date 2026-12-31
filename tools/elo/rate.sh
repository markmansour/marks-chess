#!/bin/bash
# Rate a tournament with bayeselo, pinning the Stockfish anchor to its UCI_Elo.
#
#   tools/elo/rate.sh <run-dir or games.pgn> [anchor-name] [anchor-elo]
# Anchor "none" rates the field relative to its own average (0).
set -euo pipefail

[ $# -ge 1 ] || { echo "usage: $0 <run-dir or games.pgn> [anchor-name|none] [anchor-elo]" >&2; exit 2; }
src=$1
pgn=$([ -d "$src" ] && echo "$src/games.pgn" || echo "$src")
anchor=${2:-sf1320}
elo=${3:-${anchor#sf}}
bayeselo="$(git -C "$(dirname "$0")" rev-parse --show-toplevel)/bin/bayeselo"

[ -f "$pgn" ] || { echo "no games at $pgn" >&2; exit 1; }

offset="offset $elo $anchor"; [ "$anchor" = none ] && offset="offset 0"
# ratings, then los: likelihood of superiority, the probability (%) that the row engine is stronger
# than the column engine. Use it to judge close pairs rather than overlapping +/- ranges.
printf 'readpgn %s\nelo\nmm\nexactdist\n%s\nratings\nlos\nx\nx\n' "$pgn" "$offset" \
  | "$bayeselo" 2>&1 \
  | sed -n '/Rank Name/,$p' | sed -E 's/^(ResultSet[^>]*>)+//' | grep -v '^ResultSet' | sed '/^$/d'

# Failures skew ratings: they measure crashes and clock handling, not chess. -recover keeps a
# tournament going after them, so surface them here. The cutechess log is the fullest record.
log=$(dirname "$pgn")/cutechess.log
[ -f "$log" ] || log=$pgn
echo
echo "Games: $(grep -c '^\[Result' "$pgn")"
for what in 'loses on time' 'disconnects' 'connection stalls' 'illegal move' 'Cannot start engine'; do
  # Skip the end-of-match summary ("Loss: White loses on time": 1), which repeats each reason.
  n=$(grep -v '^ *"' "$log" | grep -c "$what" || true)
  [ "$n" -gt 0 ] && echo "WARNING: $n x '$what' (see $log)"
done
true
