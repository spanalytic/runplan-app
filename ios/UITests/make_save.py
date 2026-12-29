#!/usr/bin/env python3
"""Makes up a runner's saved data, for screenshots: five weeks into a ten-week 10K plan, with every
session run as laps of Hyde Park. Usage: make_save.py <folder> (the app's Application Support)."""
import datetime, json, math, pathlib, random, sys

out = pathlib.Path(sys.argv[1])
(out / "tracks").mkdir(parents=True, exist_ok=True)
rnd = random.Random(4)
EPOCH = datetime.date(1970, 1, 1)
today = datetime.date.today()
start = today - datetime.timedelta(days=today.weekday() + 35)
day = lambda d: (d - EPOCH).days

PARK = [(51.5036, -0.1528), (51.5085, -0.1560), (51.5127, -0.1592), (51.5118, -0.1690), (51.5112, -0.1760), (51.5096, -0.1868),
        (51.5058, -0.1862), (51.5026, -0.1850), (51.5024, -0.1775), (51.5021, -0.1720), (51.5030, -0.1610), (51.5036, -0.1528)]
KX = 111320 * math.cos(math.radians(51.507))
KY = 111320
LEGS = [math.hypot((b[1] - a[1]) * KX, (b[0] - a[0]) * KY) for a, b in zip(PARK, PARK[1:])]


def at(m):
    m %= sum(LEGS)
    for (a, b), leg in zip(zip(PARK, PARK[1:]), LEGS):
        if m <= leg:
            f = m / leg
            return a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f
        m -= leg
    return PARK[-1]


EASY, TEMPO, HARD = (385, None), (338, 352), (318, 330)


def step(label, zone, target, secs, pace):
    return dict(label=label, zone=zone, fast=target and target[0], slow=target and target[1], sec=secs, pace=pace)


def session(kind, week):
    if kind == "Easy run":
        return [step("Easy", "E", EASY, 1500 + 120 * week, 415)]
    if kind == "Long run":
        return [step("Easy", "E", EASY, 3000 + 420 * week, 425)]
    n, secs, zone, target, rest = (5, 180, "I", HARD, 120) if kind == "Intervals" else (4, 300, "T", TEMPO, 60)
    steps = [step("Warm-up", "E", EASY, 600, 418)]
    for i in range(n):
        steps.append(step(f"Rep {i + 1} of {n}", zone, target, secs, rnd.uniform(target[0] - 6, target[1] + 6)))
        if i < n - 1:
            steps.append(step("Recovery", "E", None, rest, 470))
    return steps + [step("Cool-down", "E", EASY, 600, 425)]


runs, done = [], []
for w in range(6):
    for d, kind in ((1, "Intervals"), (3, "Tempo intervals"), (5, "Easy run"), (6, "Long run")):
        date = start + datetime.timedelta(days=7 * w + d)
        if date >= today:
            continue
        t0 = int(datetime.datetime(date.year, date.month, date.day, 8, 0).timestamp() * 1000)
        clock, t, m, lines, results, starts, splits, last = 500_000, 0, 0.0, [], [], [], [], 0
        for s in session(kind, w):
            starts.append(clock + t * 1000)
            m0 = m
            for _ in range(int(s["sec"])):
                v = 1000 / s["pace"] * (1 + 0.04 * math.sin(t / 40) + rnd.uniform(-0.01, 0.01))
                m += v
                t += 1
                if m // 1000 > len(splits):
                    splits.append(t - last)
                    last = t
                lat, lon = at(m)
                alt = 22 + 9 * math.sin(m / 700)
                lines.append(f"{clock + t * 1000},{lat:.7f},{lon:.7f},{alt:.1f},4.0,{v:.2f},0.3,{m:.1f},{lat:.7f},{lon:.7f},{v:.2f},NaN")
            results.append(dict(label=s["label"], zone=s["zone"], fast=s["fast"], slow=s["slow"], sec=s["sec"], metres=m - m0))
        (out / "tracks" / f"{t0}.csv").write_text("t_ms,lat,lon,alt,acc,speed,speed_acc,dist,f_lat,f_lon,f_speed,baro_alt\n" + "\n".join(lines) + "\n")
        runs.append(dict(id=str(t0), epochDay=day(date), workoutId=f"d{day(date)}", title=kind, startMs=t0, sec=t, metres=m, splits=splits,
                         startClockMs=clock, stepStartsMs=starts, steps=results, feel="STEADY"))
        done.append(f"d{day(date)}")

state = dict(
    profile=dict(recentDistance="K5", recentSec=1650, goal="K10", startEpochDay=day(start), raceEpochDay=day(start) + 69, days=[1, 3, 5, 6],
                 currentKm=24, peakKm=None, terrain="ROLLING", hills=False, level="INTERMEDIATE"),
    done=done, settings=dict(voice=True, paceAlerts=True, splits=True), runs=runs[::-1])
(out / "state.json").write_text(json.dumps(state))
print(f"{len(runs)} runs, plan from {start}")
