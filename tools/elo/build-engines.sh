#!/bin/bash
# Build one runnable engine per git ref for Elo testing.
#
#   tools/elo/build-engines.sh base=f6f2c27 t3=perf/make-unmake
#
# Each engine lands in $ELO_HOME/engines/<name>/ with engine.jar, run.sh and COMMIT.
# Builds happen in temporary git worktrees, so the current checkout is untouched.
set -euo pipefail

ELO_HOME=${ELO_HOME:-$HOME/.cache/chess-elo}
REPO=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
[ $# -gt 0 ] || { echo "usage: $0 name=ref [name=ref ...]" >&2; exit 1; }

for spec in "$@"; do
  name=${spec%%=*}
  ref=${spec#*=}
  [ "$name" != "$spec" ] && [ -n "$ref" ] || { echo "bad spec '$spec' (want name=ref)" >&2; exit 1; }

  sha=$(git -C "$REPO" rev-parse --short "$ref^{commit}")
  out="$ELO_HOME/engines/$name"
  tmp=$(mktemp -d "${TMPDIR:-/tmp}/elo-build-$name.XXXXXX")
  # Remove the temporary worktree however this iteration ends.
  trap 'git -C "$REPO" worktree remove --force "$tmp/src" 2>/dev/null; git -C "$REPO" worktree prune' EXIT

  git -C "$REPO" worktree add -q --detach "$tmp/src" "$sha"
  if ! (cd "$tmp/src" && mvn -B -q package assembly:single -DskipTests -Djacoco.skip=true > "$tmp/build.log" 2>&1); then
    tail -20 "$tmp/build.log" >&2
    exit 1
  fi

  mkdir -p "$out"
  cp "$tmp/src"/target/*-jar-with-dependencies.jar "$out/engine.jar"
  git -C "$REPO" log -1 --format='%h %s' "$sha" > "$out/COMMIT"
  cat > "$out/run.sh" <<'EOF'
#!/bin/bash
# Time-managed search: the depth cap of 100 is never reached; the clock decides.
# Serial GC: 2.7% faster than G1 and a quarter of the memory with 14 engines per host (jvm-bench, 2026-12-28).
exec java -XX:+UseSerialGC -jar "$(dirname "$0")/engine.jar" -w AlphaBetaPlayerWithTT -b AlphaBetaPlayerWithTT -wd 100 -bd 100
EOF
  chmod +x "$out/run.sh"

  git -C "$REPO" worktree remove --force "$tmp/src"
  trap - EXIT
  echo "$name: $(cat "$out/COMMIT")"
done
