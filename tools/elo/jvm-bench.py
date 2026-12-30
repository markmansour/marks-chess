#!/usr/bin/env python3
"""Compare JVM options for the engine under tournament-like CPU load.

Runs ENGINES copies of the engine at once (a c8g.4xlarge tournament runs 7 games = 14 engines), each
searching the benchmark positions to a fixed depth, so every variant does identical work. Variants
run in interleaved rounds so drift on the host hits them all alike. Per variant it reports the mean
and worst per-engine search time, the GC pause total and the largest engine RSS.

  jvm-bench.py JAR [--engines 14] [--rounds 3] [--out DIR] [--variant 'label|jvm options[|jar]'] ...

Without --variant it runs the default set below. A variant's optional third field names a different jar,
so the same harness compares builds (e.g. a speed change) as well as JVM options; all variants must
search the same node counts. Needs Linux or macOS (RSS via ps).
"""
import argparse, os, re, statistics, subprocess, threading, time

POSITIONS = [
    ("position startpos moves e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5a4 g8f6", 11),
    ("position fen r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 8),
    ("position fen r1bq1rk1/pp2bppp/2n1pn2/2pp4/3P1B2/2PBPN2/PP1N1PPP/R2QK2R w KQ - 0 8", 10),
]

VARIANT_FIELDS = 3   # label|jvm options|jar

DEFAULT_VARIANTS = [
    "g1|",
    "serial|-XX:+UseSerialGC",
    "serial-fixed|-XX:+UseSerialGC -Xms512m -Xmx512m",
    "serial-fixed-pretouch|-XX:+UseSerialGC -Xms512m -Xmx512m -XX:+AlwaysPreTouch",
    "serial-fixed-1cpu|-XX:+UseSerialGC -Xms512m -Xmx512m -XX:ActiveProcessorCount=1",
    "parallel|-XX:+UseParallelGC",
]


def rss_kb(pid):
    out = subprocess.run(["ps", "-o", "rss=", "-p", str(pid)], capture_output=True, text=True).stdout.strip()
    return int(out) if out else 0


def one_engine(jar, opts, gclog, result):
    cmd = ["java"] + opts.split() + [f"-Xlog:gc:file={gclog}", "-jar", jar,
           "-w", "AlphaBetaPlayerWithTT", "-b", "AlphaBetaPlayerWithTT", "-wd", "100", "-bd", "100"]
    p = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                         text=True, bufsize=1)
    assert p.stdin is not None and p.stdout is not None
    p.stdin.write("uci\nisready\n"); p.stdin.flush()
    for line in p.stdout:
        if line.startswith("readyok"):
            break
    search, nodes, peak = 0.0, [], 0
    for pos, depth in POSITIONS:
        p.stdin.write(f"{pos}\ngo depth {depth}\n"); p.stdin.flush()
        t, last = time.monotonic(), ""
        for line in p.stdout:
            if line.startswith("info depth"):
                last = line
            elif line.startswith("bestmove"):
                break
        search += time.monotonic() - t
        toks = last.split()
        nodes.append(int(toks[toks.index("nodes") + 1]))
        peak = max(peak, rss_kb(p.pid))
    p.stdin.write("quit\n"); p.stdin.flush(); p.wait()
    result.update(search=search, nodes=nodes, rss=peak)


def gc_pause_ms(path):
    total = 0.0
    with open(path) as f:
        for line in f:
            if "Pause" in line:
                m = re.search(r"([0-9.]+)ms\s*$", line)
                if m:
                    total += float(m.group(1))
    return total


def run_variant(jar, label, opts, engines, out, rnd):
    results = [dict() for _ in range(engines)]
    threads = []
    for i in range(engines):
        log = os.path.join(out, f"{label}-r{rnd}-e{i}.gc.log")
        threads.append(threading.Thread(target=one_engine, args=(jar, opts, log, results[i])))
    for t in threads: t.start()
    for t in threads: t.join()
    gc = [gc_pause_ms(os.path.join(out, f"{label}-r{rnd}-e{i}.gc.log")) for i in range(engines)]
    return results, gc


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("jar")
    ap.add_argument("--engines", type=int, default=14)
    ap.add_argument("--rounds", type=int, default=3)
    ap.add_argument("--out", default="jvm-bench-out")
    ap.add_argument("--variant", action="append")
    a = ap.parse_args()
    # label|opts[|jar]: the jar defaults to the positional JAR.
    variants = [(v.split("|") + [a.jar])[:VARIANT_FIELDS] for v in (a.variant or DEFAULT_VARIANTS)]
    os.makedirs(a.out, exist_ok=True)
    java = subprocess.run(["java", "-version"], capture_output=True, text=True).stderr.splitlines()[0]
    print(f"{java}; {os.cpu_count()} cpus; {a.engines} engines; {a.rounds} rounds", flush=True)

    stats = {label: {"search": [], "worst": [], "gc": [], "rss": []} for label, _, _ in variants}
    expected_nodes = None
    for rnd in range(a.rounds):
        for label, opts, jar in variants:
            results, gc = run_variant(jar, label, opts, a.engines, a.out, rnd)
            for r in results:
                if expected_nodes is None:
                    expected_nodes = r["nodes"]
                if r["nodes"] != expected_nodes:   # fixed-depth search is deterministic
                    raise SystemExit(f"{label}: node counts {r['nodes']} != {expected_nodes}")
            s = stats[label]
            s["search"].append(statistics.mean(r["search"] for r in results))
            s["worst"].append(max(r["search"] for r in results))
            s["gc"].append(statistics.mean(gc))
            s["rss"].append(max(r["rss"] for r in results))
            print(f"round {rnd + 1} {label:22s} mean {s['search'][-1]:6.2f}s  worst {s['worst'][-1]:6.2f}s  "
                  f"gc {s['gc'][-1]:6.1f}ms  rss {s['rss'][-1] / 1024:5.0f}MB", flush=True)

    base = statistics.mean(stats[variants[0][0]]["search"])
    print(f"\nsummary (mean over rounds; vs {variants[0][0]})")
    for label, _, _ in variants:
        s = stats[label]
        m = statistics.mean(s["search"])
        print(f"{label:22s} mean {m:6.2f}s ({(m / base - 1) * 100:+5.1f}%)  worst {max(s['worst']):6.2f}s  "
              f"gc {statistics.mean(s['gc']):6.1f}ms  rss {max(s['rss']) / 1024:5.0f}MB")


if __name__ == "__main__":
    main()
