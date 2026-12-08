#!/usr/bin/env python3
"""runplan - a free, rules-based Runna-style plan generator.

Race time -> VDOT (Daniels/Gilbert) -> training paces -> periodised plan.
Outputs:
  plan.csv                      one row per session
  workouts/<name>.json          RunnerUp structured workouts (pace targets per step)
  workouts.zip                  the same, zipped for transfer to the phone

Stdlib only. Run `python runplan.py -h` for options.
"""
from __future__ import annotations

import argparse
import csv
import json
import math
import zipfile
from dataclasses import dataclass, field
from datetime import date, timedelta
from pathlib import Path

# --------------------------------------------------------------------------- #
# VDOT model (Daniels & Gilbert, "Oxygen Power", 1979)
# --------------------------------------------------------------------------- #

DISTANCES = {
    "1500": 1500.0, "mile": 1609.344, "3k": 3000.0, "5k": 5000.0, "10k": 10000.0,
    "15k": 15000.0, "10mi": 16093.44, "half": 21097.5, "marathon": 42195.0,
}


def vo2_at(v: float) -> float:
    """O2 cost (ml/kg/min) of running at v metres/min."""
    return -4.60 + 0.182258 * v + 0.000104 * v * v


def pct_max(t: float) -> float:
    """Fraction of VO2max sustainable for t minutes."""
    return 0.8 + 0.1894393 * math.exp(-0.012778 * t) + 0.2989558 * math.exp(-0.1932605 * t)


def vdot(dist_m: float, t_sec: float) -> float:
    t = t_sec / 60.0
    return vo2_at(dist_m / t) / pct_max(t)


def velocity_for_vo2(vo2: float) -> float:
    """Inverse of vo2_at: metres/min."""
    a, b, c = 0.000104, 0.182258, -(4.60 + vo2)
    return (-b + math.sqrt(b * b - 4 * a * c)) / (2 * a)


def predict_time(v_dot: float, dist_m: float) -> float:
    """Race time (s) for dist_m at a given VDOT (bisection)."""
    lo, hi = 60.0, 60.0 * 60 * 10
    for _ in range(100):
        mid = (lo + hi) / 2
        if vdot(dist_m, mid) > v_dot:
            lo = mid  # too fast -> needs more time
        else:
            hi = mid
    return (lo + hi) / 2


def projected(v_dot: float, weeks: int) -> tuple[float, float]:
    """Realistic race-day VDOT range after following a plan for `weeks` weeks (race week adds nothing)."""
    train = max(weeks - 1, 0)
    scale = 1.0 if v_dot < 40 else 0.75 if v_dot < 50 else 0.5
    return v_dot + min(4.0, train / 6 * scale), v_dot + min(5.0, train / 4 * scale)


def round_time(sec: float, dist_m: float) -> float:
    step = 5.0 if dist_m <= 5000 else 15.0 if dist_m <= 10000 else 30.0 if dist_m <= 21100 else 60.0
    return math.floor(sec / step + 0.5) * step


def race_target(v_dot: float, weeks: int, dist_m: float) -> float:
    """Race-day target time (s): the middle of `projected` for the whole plan. Only race day is paced to it."""
    lo, hi = projected(v_dot, weeks)
    return round_time(predict_time((lo + hi) / 2, dist_m), dist_m)


def pace_at_fraction(v_dot: float, frac: float) -> float:
    """Pace (s/km) at a fraction of VO2max."""
    return 60000.0 / velocity_for_vo2(v_dot * frac)


@dataclass
class Paces:
    vdot: float
    easy: tuple[float, float]      # (fast, slow) s/km
    marathon: float
    half: float
    threshold: float
    interval: float
    rep: float
    goal: float = 0.0              # race-day target pace (set by build_plan), s/km

    @classmethod
    def from_vdot(cls, v: float) -> "Paces":
        return cls(
            vdot=v,
            easy=(pace_at_fraction(v, 0.72), pace_at_fraction(v, 0.62)),
            marathon=predict_time(v, DISTANCES["marathon"]) / 42.195,
            half=predict_time(v, DISTANCES["half"]) / 21.0975,
            threshold=pace_at_fraction(v, 0.88),
            interval=pace_at_fraction(v, 0.975),
            rep=pace_at_fraction(v, 1.055),
        )

    def zone(self, name: str) -> tuple[float, float]:
        """(fast, slow) target band in s/km for a named zone."""
        if name == "E":
            return self.easy
        centre = {"M": self.marathon, "HM": self.half, "T": self.threshold,
                  "I": self.interval, "R": self.rep, "G": self.goal}[name]
        tol = 5
        return (centre - tol, centre + tol)

    def centre(self, name: str) -> float:
        f, s = self.zone(name)
        return (f + s) / 2


def fmt_pace(s: float) -> str:
    s = round(s)
    return f"{s // 60}:{s % 60:02d}"


def fmt_time(s: float) -> str:
    s = round(s)
    h, rem = divmod(s, 3600)
    m, sec = divmod(rem, 60)
    return f"{h}:{m:02d}:{sec:02d}" if h else f"{m}:{sec:02d}"


def parse_time(txt: str) -> float:
    parts = [float(p) for p in txt.split(":")]
    sec = 0.0
    for p in parts:
        sec = sec * 60 + p
    return sec


# --------------------------------------------------------------------------- #
# Workout model
# --------------------------------------------------------------------------- #

@dataclass
class Step:
    kind: str                 # warmup | interval | recovery | cooldown | rest
    secs: float | None = None
    metres: float | None = None
    zone: str | None = None   # E, M, HM, T, I, R or None (no target)
    hill: bool = False        # uphill by effort (recovery: back down); no pace target
    walk: bool = False        # walked (beginner plan); no pace target


@dataclass
class Repeat:
    times: int
    steps: list[Step]


@dataclass
class Workout:
    day: date
    week: int
    phase: str
    session: str              # Easy | Long | Intervals | Threshold | ...
    blocks: list = field(default_factory=list)
    note: str = ""

    # -- estimates --------------------------------------------------------- #
    def _flat(self):
        for b in self.blocks:
            if isinstance(b, Repeat):
                for _ in range(b.times):
                    yield from b.steps
            else:
                yield b

    def estimate(self, p: Paces) -> tuple[float, float]:
        km = mins = 0.0
        for s in self._flat():
            pace = p.centre(s.zone) if s.zone else WALK_PACE if s.walk else p.easy[1] + 20  # jog
            secs = s.secs if s.secs is not None else (60 if s.hill and s.metres is None else None)
            if s.metres is not None:
                km += s.metres / 1000
                mins += s.metres / 1000 * pace / 60
            elif secs is not None:
                mins += secs / 60
                km += secs / pace
        return km, mins

    def describe(self, p: Paces) -> str:
        def one(s: Step) -> str:
            amt = (f"{s.metres / 1000:g} km" if s.metres is not None
                   else f"{s.secs / 60:g} min" if s.secs is not None else "lap button")
            if s.zone is None:
                if s.kind == "rest" and s.secs is None and not s.hill:
                    return "wait for the start (lap button)"
                if s.walk:
                    return f"{amt} walk"
                if s.hill:
                    if s.secs is None:
                        return "jog to/down the hill (lap button)"
                    return {"interval": f"{s.secs:g}s hard uphill", "rest": f"{s.secs:g}s countdown"}.get(s.kind, f"{s.secs:g}s rest")
                return f"{amt} jog" if s.kind in ("recovery", "rest") else amt
            f, sl = p.zone(s.zone)
            return f"{amt} @ {s.zone} {fmt_pace(f)}-{fmt_pace(sl)}/km"

        parts = []
        for b in self.blocks:
            if isinstance(b, Repeat):
                inner = " + ".join(one(s) for s in b.steps)
                parts.append(f"{b.times}x ({inner})")
            else:
                parts.append(one(b))
        return " | ".join(parts)

    @property
    def filename(self) -> str:
        return f"W{self.week:02d}-{self.day:%a}-{self.session}"

    # -- RunnerUp export ----------------------------------------------------- #
    def runnerup_json(self, p: Paces) -> dict:
        """RunnerUp's Garmin-style workout JSON (see WorkoutSerializer.java)."""
        steps: list[dict] = []
        order = 0
        group = 1

        def step_json(s: Step, parent: int | None) -> dict:
            nonlocal order
            order += 1
            d: dict = {"stepOrder": order, "groupId": parent or group,
                       "stepTypeKey": s.kind}
            if parent is not None:
                d["parentGroupId"] = parent
            if s.metres is not None:
                d.update(endConditionTypeKey="distance",
                         endConditionValue=round(s.metres * 100),
                         endConditionUnitKey="centimeter")
            elif s.secs is not None:
                d.update(endConditionTypeKey="time",
                         endConditionValue=round(s.secs * 1000),
                         endConditionUnitKey="ms")
            else:
                d.update(endConditionTypeKey="lap.button",
                         endConditionUnitKey="dimensionless")
            if s.zone:
                fast, slow = p.zone(s.zone)
                # RunnerUp stores pace zones as speeds in cm/ms: (slow, fast)
                d.update(targetTypeKey="pace.zone",
                         targetValueOne=100.0 / slow,
                         targetValueTwo=100.0 / fast,
                         targetValueUnitKey="centimetersPerMillisecond")
            else:
                d.update(targetTypeKey="no.target", targetValueUnitKey="dimensionless")
            return d

        for b in self.blocks:
            if isinstance(b, Repeat):
                group += 1
                order += 1
                rep_group = group
                steps.append({"stepOrder": order, "groupId": rep_group,
                              "stepTypeKey": "repeat",
                              "endConditionTypeKey": "iterations",
                              "endConditionValue": b.times,
                              "endConditionUnitKey": "dimensionless"})
                for s in b.steps:
                    steps.append(step_json(s, rep_group))
                group += 1
            else:
                steps.append(step_json(b, None))
        return {"com.garmin.connect.workout.json.UserWorkoutJson": {"workoutSteps": steps}}


# --------------------------------------------------------------------------- #
# Plan rules
# --------------------------------------------------------------------------- #

GOALS = {
    #          peak km @5 days, long-run cap km, taper weeks (multipliers)
    "5k":       (40, 13, [0.65]),
    "10k":      (45, 16, [0.65]),
    "half":     (52, 19, [0.75, 0.5]),
    "marathon": (68, 32, [0.8, 0.65, 0.45]),
}

DAY_NAMES = ["mon", "tue", "wed", "thu", "fri", "sat", "sun"]
DEFAULT_DAYS = {
    3: ["tue", "thu", "sun"],
    4: ["tue", "wed", "fri", "sun"],
    5: ["tue", "wed", "thu", "sat", "sun"],
    6: ["tue", "wed", "thu", "fri", "sat", "sun"],
}


def assign_roles(days: list[str]) -> dict[str, str]:
    """first day = Q1, last = Long, Q2 (4+ days) spaced from both, rest = Easy."""
    n = len(days)
    roles = {d: "Easy" for d in days}
    roles[days[0]] = "Q1"
    roles[days[-1]] = "Long"
    if n >= 4:
        # put Q2 on the free day furthest (circularly) from both Q1 and the long run
        def gap(a: str, b: str) -> int:
            d = abs(DAY_NAMES.index(a) - DAY_NAMES.index(b))
            return min(d, 7 - d)
        free = days[1:-1]
        roles[max(free, key=lambda d: (min(gap(d, days[0]), gap(d, days[-1])), -free.index(d)))] = "Q2"
    return roles


def r5(x: float) -> float:
    """Round km to nearest 0.5."""
    return max(0.5, round(x * 2) / 2)


def phase_for(i: int, build_weeks: int) -> tuple[str, float]:
    """Phase name and progress (0..1) within that phase for week index i."""
    base = max(1, round(build_weeks * 0.3))
    build = max(1, round(build_weeks * 0.45))
    peak = max(1, build_weeks - base - build)
    for name, length, start in (("Base", base, 0), ("Build", build, base),
                                ("Peak", peak, base + build)):
        if i < start + length:
            return name, (i - start) / max(1, length - 1)
    return "Peak", 1.0


def lerp(a: float, b: float, t: float) -> float:
    return a + (b - a) * t


def q1_session(phase: str, t: float, goal: str, taper: bool) -> tuple[str, list]:
    """VO2max / speed day."""
    wu, cd = Step("warmup", secs=15 * 60, zone="E"), Step("cooldown", secs=10 * 60, zone="E")
    if taper:
        return "Intervals", [wu, Repeat(3, [Step("interval", secs=180, zone="I"),
                                            Step("recovery", secs=120)]), cd]
    if phase == "Base":
        n = round(lerp(6, 10, t))
        return "Strides", [wu, Repeat(n, [Step("interval", secs=60, zone="R"),
                                          Step("recovery", secs=120)]), cd]
    # Build / Peak: I-pace reps, growing rep length and total time
    rep_min = round(lerp(3, 5, t)) if phase == "Build" else 5
    total = lerp(12, 20, t) if phase == "Build" else lerp(20, 25, t)
    if goal in ("half", "marathon") and phase == "Peak":
        total = 20
    n = max(3, round(total / rep_min))
    rec = max(60, round(rep_min * 0.4) * 60)   # 5' rep -> 2' jog
    return "Intervals", [wu, Repeat(n, [Step("interval", secs=rep_min * 60, zone="I"),
                                        Step("recovery", secs=rec)]), cd]


def hill_session(phase: str, t: float, i: int, taper: bool, terrain: str, hills: bool) -> tuple[str, list] | None:
    """Hill session replacing the week's Q1, or None. Base: hill sprints every other week in
    place of strides. Build: hill repeats every 4th/3rd/2nd week (flat/rolling/hilly race).
    Peak: hilly races keep hill repeats every 3rd week."""
    if not hills or taper:
        return None

    # 10 min easy, jog to the hill (lap button at the bottom), then each rep: 10 s countdown,
    # hard uphill (at least 30 s, like every hard rep), 10 s rest at the top, jog back down (lap button at the bottom), cool-down
    def session(name: str, rep: float, n: int):
        return name, [Step("warmup", secs=10 * 60, zone="E"),
                      Step("recovery", hill=True),
                      Repeat(n, [Step("rest", secs=10, hill=True),
                                 Step("interval", secs=rep, hill=True),
                                 Step("recovery", secs=10, hill=True),
                                 Step("recovery", hill=True)]),
                      Step("cooldown", secs=10 * 60, zone="E")]

    def repeats(rep: float, n: int):
        return session("HillRepeats", rep, n)
    if phase == "Base":
        return None if i % 2 else session("HillSprints", 30, round(lerp(6, 10, t)))
    if phase == "Build":
        every = {"flat": 4, "rolling": 3, "hilly": 2}[terrain]
        return None if i % every else repeats(round(lerp(60, 90, t) / 15) * 15, round(lerp(6, 10, t)))
    if phase == "Peak" and terrain == "hilly" and i % 3 == 0:
        return repeats(90, 8)
    return None


HILL_NOTES = {
    "HillSprints": "Find a short, steep hill. Sprint up hard, then walk or jog back down and press lap at the bottom.",
    "HillRepeats": "Find a steady hill. Run up at a hard effort, jog back down and press lap at the bottom. Run by effort, not pace.",
}


def q2_session(phase: str, t: float, goal: str, taper: bool) -> tuple[str, list]:
    """Threshold / race-specific day."""
    wu, cd = Step("warmup", secs=12 * 60, zone="E"), Step("cooldown", secs=10 * 60, zone="E")
    if taper:
        return "Threshold", [wu, Repeat(2, [Step("interval", secs=8 * 60, zone="T"),
                                            Step("recovery", secs=90)]), cd]
    if phase == "Base":
        return "Threshold", [wu, Repeat(3, [Step("interval", secs=5 * 60, zone="T"),
                                            Step("recovery", secs=60)]), cd]
    if phase == "Build":
        rep = round(lerp(6, 10, t))
        n = 4 if rep <= 8 else 3
        return "Threshold", [wu, Repeat(n, [Step("interval", secs=rep * 60, zone="T"),
                                            Step("recovery", secs=90)]), cd]
    # Peak: race-specific
    if goal == "marathon":
        km = round(lerp(8, 14, t))
        return "MarathonPace", [wu, Step("interval", metres=km * 1000, zone="M"), cd]
    if goal == "half":
        km = round(lerp(5, 8, t))
        return "HalfPace", [wu, Step("interval", metres=km * 1000, zone="HM"), cd]
    mins = round(lerp(15, 25, t))
    return "Tempo", [wu, Step("interval", secs=mins * 60, zone="T"), cd]


def long_session(km: float, phase: str, t: float, goal: str, week: int) -> tuple[str, list]:
    if goal == "marathon" and phase in ("Build", "Peak") and week % 2 == 0:
        fin = r5(min(km * 0.35, lerp(5, 12, t) if phase == "Peak" else 5))
        return "LongFastFinish", [Step("interval", metres=(km - fin) * 1000, zone="E"),
                                  Step("interval", metres=fin * 1000, zone="M")]
    if goal == "half" and phase == "Peak" and week % 2 == 0:
        fin = r5(min(km * 0.25, lerp(3, 5, t)))
        return "LongFastFinish", [Step("interval", metres=(km - fin) * 1000, zone="E"),
                                  Step("interval", metres=fin * 1000, zone="HM")]
    return "Long", [Step("interval", metres=km * 1000, zone="E")]


def build_plan(paces: Paces, goal: str, start: date, race_day: date,
               days: list[str], current_km: float, peak_km: float | None,
               terrain: str = "flat", hills: bool = False) -> list[Workout]:
    peak_default, long_cap, taper_mults = GOALS[goal]
    n_days = len(days)
    roles = assign_roles(days)
    week0 = start - timedelta(days=start.weekday())  # Monday
    n_weeks = (race_day - week0).days // 7 + 1
    taper_n = len(taper_mults)
    build_weeks = n_weeks - taper_n
    if build_weeks < 3:
        raise SystemExit(f"Need at least {taper_n + 3} weeks to race day; got {n_weeks}.")
    # training paces are today's fitness; race pace aims at the time the plan should bring
    race_sec = race_target(paces.vdot, n_weeks, DISTANCES[goal])
    paces.goal = race_sec / (DISTANCES[goal] / 1000)

    peak = peak_km or peak_default * n_days / 5
    peak = max(peak, current_km)
    long_share = {3: 0.40, 4: 0.36, 5: 0.32, 6: 0.28}[min(6, max(3, n_days))]

    # weekly volumes: +<=10%/wk towards peak, every 4th week a 20% cut-back
    vols, v = [], current_km
    for i in range(build_weeks):
        if i > 0:
            v = min(peak, v * 1.10) if (i % 4) != 0 else v
        vols.append(v * (0.8 if (i % 4 == 3 and i < build_weeks - 1) else 1.0))
    vols += [peak * m for m in taper_mults]

    plan: list[Workout] = []
    for i in range(n_weeks):
        monday = week0 + timedelta(weeks=i)
        taper = i >= build_weeks
        phase, t = ("Taper", 1.0) if taper else phase_for(i, build_weeks)
        is_down = (not taper) and i % 4 == 3 and i < build_weeks - 1
        week_km = vols[i]
        long_km = r5(min(long_cap, max(6.0, week_km * long_share)))
        if taper:
            long_km = r5(min(long_km, long_cap * (0.6 if i < n_weeks - 1 else 0)))

        sessions: list[Workout] = []
        for d in days:
            day = monday + timedelta(days=DAY_NAMES.index(d))
            if day < start or day > race_day:
                continue
            role = roles[d]
            race_week = monday <= race_day < monday + timedelta(days=7)
            if role == "Q2" and (is_down or race_week):
                role = "Easy"                       # one quality day only in cut-back / race weeks
            w = Workout(day, i + 1, phase, "")
            if role == "Q1":
                w.session, w.blocks = (hill_session(phase, t, i, taper, terrain, hills)
                                       or q1_session(phase, t, goal, taper))
                w.note = HILL_NOTES.get(w.session, "")
            elif role == "Q2":
                w.session, w.blocks = q2_session(phase, t, goal, taper)
            elif role == "Long":
                if long_km <= 0:
                    continue
                w.session, w.blocks = long_session(long_km, phase, t, goal, i + 1)
                if terrain == "hilly" and phase in ("Build", "Peak"):
                    w.note = "Pick a hilly route if you can."
            else:
                w.session = "Easy"
            sessions.append(w)

        # race-week: race replaces whatever is on race day; drop last session before it if same day
        if monday <= race_day < monday + timedelta(days=7):
            sessions = [s for s in sessions if s.day != race_day]
            dist = DISTANCES[goal]
            race = Workout(race_day, i + 1, "Race", "Race",
                           [Step("warmup", secs=10 * 60, zone="E"),
                            Step("rest"),               # wait for the start: lap button
                            Step("interval", metres=dist, zone="G")])
            race.note = f"Target {fmt_time(race_sec)}"
            sessions.append(race)
            # 2 days before race at most an easy shakeout
            sessions = [s for s in sessions
                        if not (0 < (race_day - s.day).days <= 2 and s.session != "Easy")]

        # fill easy runs with the remaining volume
        fixed = sum(s.estimate(paces)[0] for s in sessions if s.session != "Easy")
        easies = [s for s in sessions if s.session == "Easy"]
        if easies:
            remaining = max(0.0, week_km - fixed)
            each = r5(min(max(4.0, remaining / len(easies)), max(6.0, long_km * 0.75)))
            if taper:
                each = r5(max(4.0, min(each, 6.0)))
            for s in easies:
                km = each
                if 0 < (race_day - s.day).days <= 2:
                    km = min(km, 4.0)
                    s.note = "Shakeout: add 4x30s strides"
                s.blocks = [Step("interval", metres=km * 1000, zone="E")]
        if is_down:
            for s in sessions:
                s.note = (s.note + " " if s.note else "") + "Cut-back week"
        plan.extend(sorted(sessions, key=lambda s: s.day))
    return plan


# --------------------------------------------------------------------------- #
# Beginner plan (StartRunning.kt): 9 weeks x 3 run/walk sessions to 30 min non-stop
# --------------------------------------------------------------------------- #

WALK_PACE = 600.0          # s/km, estimates only
BEGINNER_WEEKS, BEGINNER_PER_WEEK = 9, 3
BEGINNER_DAYS = ["tue", "thu", "sat"]


def _run(sec: int) -> Step:
    return Step("interval", secs=sec)


def _walk(sec: int) -> Step:
    return Step("recovery", secs=sec, walk=True)


def beginner_main(week: int, n: int) -> list:
    """The running part of programme week 1..9, session 1..3 (NHS Couch to 5K)."""
    if week == 1:
        return [Repeat(8, [_run(60), _walk(90)])]
    if week == 2:
        return [Repeat(6, [_run(90), _walk(120)])]
    if week == 3:
        return [Repeat(2, [_run(90), _walk(90), _run(180), _walk(180)])]
    if week == 4:
        return [_run(180), _walk(90), _run(300), _walk(150), _run(180), _walk(90), _run(300)]
    if week == 5:
        return {1: [Repeat(3, [_run(300), _walk(180)])],
                2: [_run(480), _walk(300), _run(480)]}.get(n, [_run(1200)])
    if week == 6:
        return {1: [_run(300), _walk(180), _run(480), _walk(180), _run(300)],
                2: [_run(600), _walk(180), _run(600)]}.get(n, [_run(1500)])
    return [_run({7: 1500, 8: 1680}.get(week, 1800))]


def beginner_note(week: int, n: int, non_stop: bool) -> str:
    if week == 1 and n == 1:
        return "Your first session. Run slowly enough that you could still talk, and walk briskly in between."
    if week == BEGINNER_WEEKS and n == BEGINNER_PER_WEEK:
        return "The last run of the plan: 30 minutes without stopping."
    if non_stop and week in (5, 6):
        return "Your longest run yet. Go slower than feels necessary: it's about time, not speed."
    return "Run slowly enough that you could still talk."


def build_beginner_plan(start: date, days: list[str]) -> list[Workout]:
    """Sessions laid one after another on the 3 run days from the start day; weeks are calendar weeks."""
    if len(days) != BEGINNER_PER_WEEK:
        raise SystemExit("a beginner plan needs exactly 3 run days")
    week0 = start - timedelta(days=start.weekday())
    plan: list[Workout] = []
    d = start
    while len(plan) < BEGINNER_WEEKS * BEGINNER_PER_WEEK:
        if DAY_NAMES[d.weekday()] in days:
            week, n = len(plan) // 3 + 1, len(plan) % 3 + 1
            main = beginner_main(week, n)
            non_stop = len(main) == 1 and isinstance(main[0], Step)
            blocks = [Step("warmup", secs=300, walk=True)] + main + [Step("cooldown", secs=300, walk=True)]
            plan.append(Workout(d, (d - week0).days // 7 + 1, "Start running",
                                "NonStop" if non_stop else "RunWalk", blocks, beginner_note(week, n, non_stop)))
        d += timedelta(days=1)
    return plan


# --------------------------------------------------------------------------- #
# Recovery weeks before a new plan (Recovery.kt)
# --------------------------------------------------------------------------- #

RECOVERY_REST_DAYS = 2


def recovery_plan_start(start: date, weeks: int) -> date:
    """The Monday the plan proper starts: nearest to `weeks` weeks after start, and after it."""
    def monday(d: date) -> date:
        return d - timedelta(days=d.weekday())
    return max(monday(start + timedelta(days=7 * weeks + 3)),
               monday(start + timedelta(days=RECOVERY_REST_DAYS + 1)) + timedelta(days=7))


def build_recovery(start: date, weeks: int, days: list[str], current_km: float) -> tuple[list[Workout], date]:
    """Two rest days, then an easy run on each run day: ~60% of a usual week over one recovery
    week, or 50% then 75% over two. Returns the runs and the Monday the plan proper starts."""
    plan_start = recovery_plan_start(start, weeks)
    first = start + timedelta(days=RECOVERY_REST_DAYS + 1)
    week0 = first - timedelta(days=first.weekday())
    n_weeks = (plan_start - week0).days // 7
    usual = max(current_km, 10.0)
    out: list[Workout] = []
    d = first
    while d < plan_start:
        if DAY_NAMES[d.weekday()] in days:
            k = (d - week0).days // 7
            share = 0.6 if n_weeks == 1 else 0.5 + 0.25 * k / (n_weeks - 1)
            km = r5(min(8.0, max(3.0, usual * share / len(days))))
            out.append(Workout(d, k + 1, "Recovery", "Easy", [Step("interval", metres=km * 1000, zone="E")],
                               "Recovery week: keep it short and easy."))
        d += timedelta(days=1)
    return out, plan_start


# --------------------------------------------------------------------------- #
# CLI
# --------------------------------------------------------------------------- #

def next_monday(d: date) -> date:
    return d + timedelta(days=(7 - d.weekday()) % 7 or 7)


def main(argv=None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--beginner", action="store_true",
                    help="9-week run/walk plan to 30 minutes non-stop (no --recent or --goal needed)")
    ap.add_argument("--recent",
                    help="recent race/time trial as DIST=TIME, e.g. 10k=52:30, 5k=24:10, half=1:55:00")
    ap.add_argument("--goal", choices=GOALS, help="goal race distance")
    ap.add_argument("--race-date", type=date.fromisoformat, help="YYYY-MM-DD (default: start + --weeks)")
    ap.add_argument("--weeks", type=int, default=12, help="plan length if --race-date not given")
    ap.add_argument("--start", type=date.fromisoformat, help="first day of plan (default: next Monday)")
    ap.add_argument("--days", default=None,
                    help="comma list of run days, e.g. tue,thu,sat,sun (first=intervals, last=long)")
    ap.add_argument("--runs-per-week", type=int, default=4, choices=[3, 4, 5, 6])
    ap.add_argument("--current-km", type=float, default=25, help="current weekly km")
    ap.add_argument("--peak-km", type=float, help="override peak weekly km")
    ap.add_argument("--terrain", default="flat", choices=["flat", "rolling", "hilly"], help="how hilly the race is")
    ap.add_argument("--hills", action="store_true", help="add hill sprints / hill repeats")
    ap.add_argument("--recovery-weeks", type=int, default=0, choices=[0, 1, 2],
                    help="easy weeks from --start before the plan proper (after finishing a plan)")
    ap.add_argument("--from-date", type=date.fromisoformat,
                    help="only export sessions on/after this date (use after a recalibration)")
    ap.add_argument("--out", default="plan_out", help="output directory")
    a = ap.parse_args(argv)
    if a.beginner:
        # paces only feed the estimates: a 40-minute 5K, as in the app
        a.recent, a.goal = a.recent or "5k=40:00", "5k"
    elif not (a.recent and a.goal):
        ap.error("--recent and --goal are required (or use --beginner)")

    dist_key, t_txt = a.recent.split("=")
    if dist_key not in DISTANCES:
        raise SystemExit(f"distance must be one of {', '.join(DISTANCES)}")
    v = vdot(DISTANCES[dist_key], parse_time(t_txt))
    paces = Paces.from_vdot(v)
    paces.goal = predict_time(v, DISTANCES[a.goal]) / (DISTANCES[a.goal] / 1000)

    start = a.start or next_monday(date.today())
    race_day = a.race_date or (start + timedelta(weeks=a.weeks) - timedelta(days=start.weekday() + 1))
    days = ([d.strip().lower()[:3] for d in a.days.split(",")] if a.days
            else BEGINNER_DAYS if a.beginner else DEFAULT_DAYS[a.runs_per_week])
    days = sorted(set(days), key=DAY_NAMES.index)
    if len(days) < 3:
        raise SystemExit("need at least 3 run days")

    recovery, n_rec, first_day = [], 0, start
    if a.recovery_weeks:
        recovery, plan_start = build_recovery(start, a.recovery_weeks, days, a.current_km)
        first = start + timedelta(days=RECOVERY_REST_DAYS + 1)
        n_rec = (plan_start - (first - timedelta(days=first.weekday()))).days // 7
        start = plan_start
    if a.beginner:
        plan = build_beginner_plan(start, days)
        last = plan[-1].day
        race_day = last + timedelta(days=6 - last.weekday())
    else:
        plan = build_plan(paces, a.goal, start, race_day, days, a.current_km, a.peak_km, a.terrain, a.hills)
    for w in plan:
        w.week += n_rec
    plan = recovery + plan
    if a.from_date:
        plan = [w for w in plan if w.day >= a.from_date]

    out = Path(a.out)
    wdir = out / "workouts"
    wdir.mkdir(parents=True, exist_ok=True)
    for f in wdir.glob("*.json"):
        f.unlink()

    rows = []
    for w in plan:
        km, mins = w.estimate(paces)
        (wdir / f"{w.filename}.json").write_text(json.dumps(w.runnerup_json(paces), indent=1))
        rows.append({
            "date": w.day.isoformat(), "dow": f"{w.day:%a}", "week": w.week, "phase": w.phase,
            "session": w.session, "est_km": round(km, 1), "est_min": round(mins),
            "workout": w.describe(paces), "note": w.note, "runnerup_file": f"{w.filename}.json",
        })
    with open(out / "plan.csv", "w", newline="") as fh:
        wr = csv.DictWriter(fh, fieldnames=list(rows[0]))
        wr.writeheader()
        wr.writerows(rows)

    with zipfile.ZipFile(out / "workouts.zip", "w", zipfile.ZIP_DEFLATED) as z:
        for f in sorted(wdir.glob("*.json")):
            z.write(f, f.name)

    with open(out / "paces.csv", "w", newline="") as fh:
        wr = csv.writer(fh)
        wr.writerow(["zone", "fast_per_km", "slow_per_km", "use"])
        uses = {"E": "easy & long runs", "M": "marathon pace", "HM": "half-marathon pace",
                "T": "threshold / tempo", "I": "VO2max intervals", "R": "repetitions / strides"}
        uses["G"] = f"{a.goal} race-day target pace"
        for z in ["E", "M", "HM", "T", "I", "R", "G"]:
            f, s = paces.zone(z)
            wr.writerow([z, fmt_pace(f), fmt_pace(s), uses[z]])

    # weekly summary to stdout
    print(f"VDOT {v:.1f} from {a.recent}")
    for z in ["E", "M", "HM", "T", "I", "R"]:
        f, s = paces.zone(z)
        print(f"  {z:>2}: {fmt_pace(f)}-{fmt_pace(s)}/km")
    print("Predicted: " + ", ".join(f"{k} {fmt_time(predict_time(v, DISTANCES[k]))}"
                                    for k in ("5k", "10k", "half", "marathon")))
    print(f"\n{len(plan)} sessions, {first_day} -> {race_day}  ({out}/plan.csv, {out}/workouts.zip)")
    weeks: dict[int, list] = {}
    for r in rows:
        weeks.setdefault(r["week"], []).append(r)
    for wk, rs in weeks.items():
        print(f"  W{wk:02d} {rs[0]['phase']:<5} {sum(r['est_km'] for r in rs):5.1f} km  "
              + ", ".join(f"{r['dow']} {r['session']}" for r in rs))


if __name__ == "__main__":
    main()
