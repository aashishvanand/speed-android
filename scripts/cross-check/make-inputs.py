#!/usr/bin/env python3
"""Writes the inputs half of the Swift/Kotlin cross-check fixture.

Deterministic (fixed seed), so re-running only changes the file when this
script changes. Run ./export-from-swift.sh afterwards to fill in what
CFSpeedKit computes for each input.
"""
import json, random, sys

rng = random.Random(20261126)
r = lambda lo, hi, d=3: round(rng.uniform(lo, hi), d)

latency = [[], [12.0], [10.0, 30.0], [5.0, 5.0, 5.0, 5.0], [0.0, 0.0], [8.5, 7.25, 9.0, 120.0, 8.0]]
latency += [[r(1, 400) for _ in range(rng.randint(2, 40))] for _ in range(30)]

def throughput_case(duration, tick=0.2, jitter=0.0, base=None, total=None):
    base = base if base is not None else r(0.3, 3000, 2)
    samples, t = [], 0.0
    while t < duration - 1e-9:
        start = round(t, 6)
        t = min(duration, t + tick + (rng.uniform(-jitter, jitter) if jitter else 0))
        ramp = min(1.0, (start + 0.2) / (duration * 0.25))
        samples.append([start, round(t, 6), round(base * ramp * rng.uniform(0.6, 1.3), 4)])
    total = total if total is not None else int(sum(m * (e - s) for s, e, m in samples) * 1e6 / 8)
    return {"totalBytes": total, "durationSeconds": duration, "samples": samples}

throughput = [
    {"totalBytes": 0, "durationSeconds": 0.0, "samples": []},
    {"totalBytes": 1_000_000, "durationSeconds": 8.0, "samples": []},
    {"totalBytes": 5_000_000, "durationSeconds": 1.0, "samples": [[0.0, 0.2, 10.0], [0.2, 0.4, 20.0]]},
    # A tick landing a hair before the ramp boundary (1.6 s of 8 s) must count.
    {"totalBytes": 9_000_000, "durationSeconds": 8.0, "samples": [[1.5995, 1.8, 50.0], [1.8, 2.0, 70.0], [1.2, 1.4, 1.0]]},
]
throughput += [throughput_case(rng.choice([0.5, 1, 2, 3, 6, 8, 10, 15]), jitter=rng.choice([0, 0, 0.05])) for _ in range(30)]

quality = [
    {"download": 487.0, "latencyMs": 9.0, "jitterMs": 1.2, "loadedLatencyIncreaseMs": 4.0},
    {"download": 487.0, "latencyMs": 9.0, "jitterMs": None, "loadedLatencyIncreaseMs": 4.0},
    {"download": 487.0, "latencyMs": 9.0, "jitterMs": 1.2, "loadedLatencyIncreaseMs": None},
]
# Values on and either side of every threshold in the AIM tables.
edges = [0.0, 1, 5, 9.999, 10, 10.001, 15, 20, 25, 30, 40, 50, 60, 99.99, 100, 100.01, 499, 500, 501, 2000]
for _ in range(120):
    quality.append({k: rng.choice(edges) if rng.random() < 0.6 else r(0, 700, 2)
                    for k in ("download", "latencyMs", "jitterMs", "loadedLatencyIncreaseMs")})

results = []
for _ in range(25):
    results.append({
        "idle": [r(1, 120) for _ in range(rng.randint(1, 20))],
        "downloadLoaded": rng.choice([None, [r(1, 600) for _ in range(rng.randint(1, 12))]]),
        "uploadLoaded": rng.choice([None, [r(1, 600) for _ in range(rng.randint(1, 12))]]),
        "downloadP90": rng.choice(edges) if rng.random() < 0.3 else r(0, 3000, 2),
    })

speeds = [0, -1, 0.004, 0.005, 0.994, 0.995, 0.9951, 1, 4.25, 9.949, 9.95, 9.951, 10, 42.5, 99.5, 999.4, 999.5, 999.7,
          1000, 1234.5, 9994.9, 9995, 9995.1, 12345, 1e9]
speeds += [r(0, 20000, rng.choice([1, 2, 3, 4])) for _ in range(40)]
# Byte counts ("data used") aren't cross-checked: each app uses its platform's
# file-size style (Apple writes "Zero kB" and "1 kB", Android "0 B" and "1 kB").

json.dump({
    "about": "Inputs and CFSpeedKit's outputs for them. Regenerate with scripts/cross-check/make-inputs.py, then export-from-swift.sh.",
    "latency": [{"samples": s} for s in latency],
    "rampUp": [{"durationSeconds": d} for d in [0.1, 0.5, 1, 2, 2.5, 4, 5, 6, 8, 10, 30]],
    "throughput": throughput,
    "quality": quality,
    "results": results,
    "speedFormat": [{"mbps": m} for m in speeds],
}, sys.stdout, indent=1)
