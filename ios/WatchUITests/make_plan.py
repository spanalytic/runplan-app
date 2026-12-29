#!/usr/bin/env python3
"""Writes a plan as the iPhone would send it (WatchPlan in core/WatchSync.kt), with short steps so a whole
session fits in a test. Usage: make_plan.py <folder> (the watch app's Application Support)."""
import datetime, pathlib, sys

out = pathlib.Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=True)
today = (datetime.date.today() - datetime.date(1970, 1, 1)).days
row = lambda *f: "\x1f".join("" if x is None else str(x) for x in f)


def step(label, kind, secs, metres, zone, fast, slow, typical, last=0):
    return row("T", label, kind, secs, metres, zone, fast, slow, typical, 0, 0, 0, last)


def session(day, title, about, steps, done=0):
    return [row("S", f"d{day}", day, title, about, done), *steps]


easy = [step("Easy", "INTERVAL", None, 6000.0, "E", 385.0, "NaN", 415.0, 1)]
hard = [
    step("Warm-up", "WARMUP", 40.0, None, "E", 385.0, "NaN", 415.0),
    step("Rep 1 of 2", "INTERVAL", 40.0, None, "I", 318.0, 330.0, 324.0),
    step("Recovery 1 of 2", "RECOVERY", 20.0, None, None, "NaN", "NaN", 470.0),
    step("Rep 2 of 2", "INTERVAL", None, 150.0, "I", 318.0, 330.0, 324.0),
    step("Cool-down", "COOLDOWN", 300.0, None, "E", 385.0, "NaN", 415.0, 1),
]
lines = [row("RUNPLAN-PLAN", 1, 1, 1, 1), row("R")]
lines += session(today, "Intervals", "About 40 min, 5.9 km", hard)
lines += session(today + 1, "Easy run", "About 42 min, 6.0 km", easy)
lines += session(today + 3, "Long run", "About 1 h 10, 10.0 km", easy)
(out / "plan.txt").write_text("\n".join(lines) + "\n")
