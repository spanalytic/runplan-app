package dev.runplan.app.data

import dev.runplan.core.Analytics
import dev.runplan.core.BackupException
import dev.runplan.core.BackupFile
import dev.runplan.core.RunFacts
import dev.runplan.core.RunStat
import dev.runplan.core.Distance
import dev.runplan.core.Ease
import dev.runplan.core.Effort
import dev.runplan.core.Feel
import dev.runplan.core.Fmt
import dev.runplan.core.Goal
import dev.runplan.core.Kept
import dev.runplan.core.Moves
import dev.runplan.core.Level
import dev.runplan.core.Milestone
import dev.runplan.core.Progress
import dev.runplan.core.Recovery
import dev.runplan.core.Plan
import dev.runplan.core.PlanBuilder
import dev.runplan.core.Profile
import dev.runplan.core.Sore
import dev.runplan.core.StepResult
import dev.runplan.core.Terrain
import dev.runplan.core.TrackCsv
import dev.runplan.core.TrackPoint
import dev.runplan.core.Phase
import dev.runplan.core.Repeat
import dev.runplan.core.SessionType
import dev.runplan.core.Single
import dev.runplan.core.Step
import dev.runplan.core.StepKind
import dev.runplan.core.WatchRun
import dev.runplan.core.Workout
import dev.runplan.core.Zone
import dev.runplan.core.roundHalfUp
import dev.runplan.core.wallClockMs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

data class Settings(
    val voice: Boolean = true,
    val paceAlerts: Boolean = true,
    val splits: Boolean = true,
)

data class RunRecord(
    val id: String,
    val epochDay: Long,
    val workoutId: String?,
    val title: String,
    val startMs: Long,
    val sec: Double,
    val metres: Double,
    val steps: List<StepResult>,
    val splits: List<Double>,
    val startClockMs: Long = 0,                 // elapsedRealtime at start, same clock as track points
    val stepStartsMs: List<Long> = emptyList(), // elapsedRealtime at the start of each step
    val sentToStrava: Boolean = false,
    val efforts: List<Effort>? = null,          // null until computed from the track
    val ascentM: Double = Double.NaN,
    /** How the runner said it felt afterwards, null until they do. */
    val feel: Feel? = null,
    val sore: Set<Sore> = emptySet(),
    /** They've answered the offer of an easier next session (either way), so don't ask again. */
    val easeAnswered: Boolean = false,
) {
    val pace: Double get() = if (metres > 50) sec / (metres / 1000) else Double.NaN
    val facts: RunFacts get() = RunFacts(title, startMs, metres, steps, efforts.orEmpty())
}

/** A run as core's recorder hands it over, without the numbers worked out from its track. */
fun WatchRun.toRecord() = RunRecord(
    id = id, epochDay = epochDay, workoutId = workoutId, title = title, startMs = startMs, sec = sec, metres = metres,
    steps = steps, splits = splits, startClockMs = startClockMs, stepStartsMs = stepStartsMs,
)

data class AppState(
    val profile: Profile? = null,
    val done: Set<String> = emptySet(),
    val settings: Settings = Settings(),
    val runs: List<RunRecord> = emptyList(),
    /** Bumped when the derived numbers (best efforts, climb) are calculated differently. */
    val analyticsVersion: Int = 0,
    /** Sessions moved to another day of their week: workout id -> day. */
    val moves: Map<String, Long> = emptyMap(),
    /** Done sessions as they were when done (workout id -> workout), so editing the plan doesn't change them. */
    val kept: Map<String, Workout> = emptyMap(),
    /** Milestones from earlier plans ("Finished your 5K plan"), kept when a new plan starts. */
    val pastMilestones: List<Milestone> = emptyList(),
    /** Sessions made easier after a hard or sore run: workout id -> percent of the session kept. */
    val eased: Map<String, Int> = emptyMap(),
    /** Race-day kit list: ids ticked off. */
    val raceKit: Set<String> = emptySet(),
    /**
     * Ids of runs that came from the watch, newest first. A run stays listed after it is deleted, so the
     * watch knows it was saved and it isn't brought back.
     */
    val watchRuns: List<String> = emptyList(),
)

/**
 * Single JSON file of app state plus one CSV per GPS track.
 * The plan itself is never stored: it is rebuilt from the profile, with any moved sessions laid on top.
 */
class Store(private val files: Files) : SynchronizedObject() {
    private val file = "state.json"
    /** Copy of state.json as it was when the app last started and read it cleanly. */
    private val backup = "state.json.bak"
    /** Progress of the run being recorded, saved every few seconds; gone once the run is saved or discarded. */
    private val checkpoint = "run-in-progress.json"

    /** Told when a run is deleted, so pictures made of it can go too. */
    var onRunDeleted: (String) -> Unit = {}

    /** Short messages for the user about what happened while loading (restored data, recovered run). */
    val notices = ArrayList<String>()
    /** Set if state.json couldn't be read or copied aside: then it is never written over. */
    private var keepOffStateFile = false

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private var basePlan: Plan? = buildPlan(_state.value.profile)
    private val _plan = MutableStateFlow(shownPlan(_state.value))
    val plan: StateFlow<Plan?> = _plan.asStateFlow()

    init {
        recoverKept()
        recoverInterruptedRun()
    }

    private fun buildPlan(p: Profile?): Plan? = p?.let { runCatching { PlanBuilder.build(it) }.getOrNull() }

    /**
     * The plan as shown: built from the profile, sessions made easier, done sessions kept as they
     * were (so an easier one isn't cut again), then moves.
     */
    private fun shownPlan(s: AppState): Plan? =
        basePlan?.let { Moves.apply(Kept.apply(Ease.apply(it, s.eased), s.kept.values), s.moves) }

    fun update(f: (AppState) -> AppState) = synchronized(this) {
        val old = _state.value
        val new = keepDone(f(old))
        _state.value = new
        if (new.profile != old.profile) basePlan = buildPlan(new.profile)
        if (new.profile != old.profile || new.moves != old.moves || new.kept != old.kept || new.eased != old.eased) _plan.value = shownPlan(new)
        save(new)
    }

    /**
     * Takes a copy of each newly done session from the plan as shown before this change, and lets go
     * of sessions no longer done, so only sessions not yet done are rebuilt when the plan is edited.
     */
    private fun keepDone(s: AppState): AppState {
        val shown = _plan.value
        val add = (s.done - s.kept.keys).mapNotNull { id -> shown?.find(id)?.let { id to it } }
        val kept = (s.kept + add).filterKeys { it in s.done }
        return if (kept == s.kept) s else s.copy(kept = kept)
    }

    /**
     * Saves from before done sessions were kept: the plan may already have been rebuilt under them
     * (for example after adding hills), so work out which plan they were done from.
     */
    private fun recoverKept() {
        val st = _state.value
        val profile = st.profile ?: return
        val missing = st.done - st.kept.keys
        if (missing.isEmpty()) return
        val runs = st.runs.filter { it.workoutId != null }.groupBy { it.workoutId!! }
            .mapValues { (_, rs) -> rs.maxBy { it.startMs }.let { it.title to it.metres } }
        val found = runCatching { Kept.recover(profile, st.moves, missing, runs) }.getOrDefault(emptyMap())
        if (found.isNotEmpty()) update { it.copy(kept = it.kept + found) }
    }

    fun setProfile(p: Profile?) = update { it.copy(profile = p) }
    fun setDone(id: String, done: Boolean) = update { it.copy(done = if (done) it.done + id else it.done - id) }
    /** Puts [w] on [day] (same week); a session already there swaps onto [w]'s day. */
    fun moveSession(w: Workout, day: Long) = update { st ->
        val shown = _plan.value ?: return@update st
        st.copy(moves = Moves.move(shown, st.moves, w, day))
    }
    fun setSettings(s: Settings) = update { it.copy(settings = s) }
    fun tickKit(id: String, on: Boolean) = update { it.copy(raceKit = if (on) it.raceKit + id else it.raceKit - id) }

    private fun updateRun(id: String, f: (RunRecord) -> RunRecord) = update { st -> st.copy(runs = st.runs.map { if (it.id == id) f(it) else it }) }
    fun setFeel(runId: String, feel: Feel) = updateRun(runId) { it.copy(feel = feel) }
    fun setSore(runId: String, sore: Set<Sore>) = updateRun(runId) { it.copy(sore = sore) }
    /** Keep the plan as it is after a hard or sore run. */
    fun declineEase(runId: String) = updateRun(runId) { it.copy(easeAnswered = true) }
    /** Makes a session easier, keeping about [percent] of it. [runId] is the run that led to it. */
    fun ease(runId: String, workoutId: String, percent: Int) = update { st ->
        st.copy(
            eased = st.eased + (workoutId to percent),
            runs = st.runs.map { if (it.id == runId) it.copy(easeAnswered = true) else it },
        )
    }
    /** Puts a session back to the plan's own version. */
    fun undoEase(workoutId: String) = update { it.copy(eased = it.eased - workoutId) }

    /** Derived numbers for a track: best efforts and climb. */
    fun analyse(points: List<TrackPoint>): Pair<List<Effort>, Double> =
        Analytics.bestEfforts(points) to Analytics.ascent(points)

    /**
     * Fills in best efforts / climb for runs saved before analytics existed, and recalculates
     * every run's climb once after the method changes. Call off the main thread.
     */
    fun backfillAnalytics() {
        val redo = _state.value.analyticsVersion < ANALYTICS_VERSION
        val missing = _state.value.runs.filter { it.efforts == null || redo }
        if (missing.isEmpty()) return
        val done = missing.associate { r ->
            val pts = readTrack(r.id)
            r.id to ((r.efforts ?: Analytics.bestEfforts(pts)) to if (pts.isEmpty()) r.ascentM else Analytics.ascent(pts))
        }
        update { st ->
            st.copy(
                runs = st.runs.map { r -> done[r.id]?.let { (e, a) -> r.copy(efforts = e, ascentM = a) } ?: r },
                analyticsVersion = ANALYTICS_VERSION,
            )
        }
    }

    fun markSentToStrava(runId: String) = update { st ->
        st.copy(runs = st.runs.map { if (it.id == runId) it.copy(sentToStrava = true) else it })
    }

    fun addRun(r: RunRecord, points: List<TrackPoint>) {
        writeTrack(r.id, points)
        update { st ->
            st.copy(
                runs = listOf(r) + st.runs.filter { it.id != r.id },
                done = r.workoutId?.let { st.done + it } ?: st.done,
            )
        }
    }

    /**
     * Saves a run recorded on the watch, as if the phone had recorded it: it ticks off its session and gets
     * the same numbers. Returns it, or null if it was already saved once. Call off the main thread.
     */
    fun addWatchRun(w: WatchRun): RunRecord? {
        if (w.id in _state.value.watchRuns) return null
        val (efforts, ascent) = analyse(w.points)
        // the plan may have changed since the watch last heard from the phone
        val r = w.toRecord().copy(workoutId = w.workoutId?.takeIf { _plan.value?.find(it) != null }, efforts = efforts, ascentM = ascent)
        addRun(r, w.points)
        update { it.copy(watchRuns = (listOf(w.id) + it.watchRuns).take(WATCH_RUNS_KEPT)) }
        return r
    }

    fun deleteRun(id: String) {
        files.delete(trackFile(id))
        onRunDeleted(id)
        update { st ->
            val wid: String? = st.runs.firstOrNull { it.id == id }?.workoutId
            val stillDone = wid != null && st.runs.any { it.id != id && it.workoutId == wid }
            st.copy(
                runs = st.runs.filter { it.id != id },
                done = if (wid != null && !stillDone) st.done - wid else st.done,
            )
        }
    }

    fun resetPlan() = update { it.copy(profile = null, done = emptySet(), moves = emptyMap(), kept = emptyMap(), eased = emptyMap(), raceKit = emptySet()) }

    /**
     * Replaces the plan with one built from [p]. Runs stay; done flags and moves belong to the old
     * plan and go. Finishing the old plan stays as a milestone.
     */
    fun startNewPlan(p: Profile) = update { st ->
        val old = _plan.value
        val finished = old?.takeIf { it.workouts.isNotEmpty() && it.workouts.all { w -> w.id in st.done } }
            ?.let { Milestone(Progress.finishedTitle(it), it.workouts.maxOf { w -> w.epochDay }) }
        st.copy(
            profile = p, done = emptySet(), moves = emptyMap(), kept = emptyMap(), eased = emptyMap(), raceKit = emptySet(),
            pastMilestones = st.pastMilestones + listOfNotNull(finished),
        )
    }

    /**
     * Average km a week over the last 4 weeks of saved runs, rounded and kept within what setup
     * offers (5 to 100), or null with less than 4 weeks of run history.
     */
    fun recentWeeklyKm(today: Long): Double? =
        Analytics.recentWeeklyKm(_state.value.runs.map { RunStat(it.epochDay, it.metres, it.sec) }, today)
            ?.let { roundHalfUp(it).toDouble().coerceIn(5.0, 100.0) }

    /**
     * The current plan's answers, brought up to date as a starting point for the next plan:
     * fitness from the race just run, weekly distance from the last 4 weeks, and recovery weeks
     * suggested when the plan is finished (two after a half or full marathon, otherwise one).
     */
    fun nextPlanTemplate(today: Long): Profile? {
        val st = _state.value
        val p = st.profile ?: return null
        val plan = _plan.value
        val finished = plan != null && Progress.planStatus(plan, st.done, today).finished
        val race = plan?.workouts?.firstOrNull { it.type == SessionType.RACE }?.id?.let { id ->
            st.runs.filter { it.workoutId == id }.maxByOrNull { it.startMs }
                ?.steps?.firstOrNull { it.zoneCode == Zone.G.code && it.metres > 0 }
        }
        val goalM = p.goal.distance.metres
        val raceSec = race?.takeIf { kotlin.math.abs(it.metres - goalM) <= goalM * 0.1 }?.let { it.sec * goalM / it.metres }
        val weekKm = recentWeeklyKm(today)
        return p.copy(
            recentDistance = if (raceSec != null) p.goal.distance else p.recentDistance,
            // a beginner plan's fitness is a placeholder: ask for a real one
            recentSec = raceSec ?: if (p.beginner) 0.0 else p.recentSec,
            level = if (p.beginner) Level.INTERMEDIATE else p.level,
            // "Start right away" starts here: today, or tomorrow if today already had a session or run
            startEpochDay = Recovery.startNow(
                today,
                ((plan?.workouts?.map { it.epochDay } ?: emptyList()) + st.runs.map { it.epochDay }).filter { it <= today }.maxOrNull(),
            ),
            raceEpochDay = if (p.raceEpochDay > today + 28) p.raceEpochDay else today + 7 * 12,
            currentKm = weekKm ?: p.currentKm,
            peakKm = null,
            recoveryWeeks = when {
                !finished -> 0
                p.goal == Goal.HALF || p.goal == Goal.MARATHON -> Recovery.MAX_WEEKS
                else -> 1
            },
        )
    }

    // ---- backup file ----------------------------------------------------------------------

    /** Writes the plan, settings and every run with its track (see [BackupFile]). Returns the number of runs. */
    fun writeBackup(line: (String) -> Unit): Int {
        val st = _state.value
        // a track at a time: a long history of them is tens of megabytes
        val saved = st.runs.asSequence().mapNotNull { r -> trackCsv(r.id)?.let { r.id to it.lineSequence() } }
        BackupFile.write(toJson(st).toString(), saved, line)
        return st.runs.size
    }

    /**
     * Brings a backup in: its plan and settings replace the ones here, and its runs join the ones
     * already here (a run in both is left as it is here). Nothing changes unless the whole file is
     * good, and the state from before is kept as state.json.before-restore. Returns the number of
     * runs added.
     * @throws BackupException if the file can't be used
     */
    fun readBackup(lines: Sequence<String>): Int = synchronized(this) {
        fun waiting(id: String) = "restore/$id.csv"
        files.delete("restore")
        try {
            var id: String? = null
            val rows = StringBuilder()
            fun close() { id?.let { files.write(waiting(it), rows.toString()) }; rows.clear() }
            val json = BackupFile.read(lines) { track, line ->
                if (track != id) { close(); id = track }
                rows.append(line).append('\n')
            }
            close()
            val from = runCatching { fromJson(JSONObject(json)) }.getOrNull() ?: throw BackupException("That backup is damaged.")
            val known = _state.value.runs.mapTo(HashSet()) { it.id }
            val added = from.runs.filter { it.id !in known }
            if (files.exists(file)) files.copy(file, "state.json.before-restore")
            // tracks first: a track without its run does no harm, a run without its track loses its map
            added.forEach { r -> files.read(waiting(r.id))?.let { files.write(trackFile(r.id), it) } }
            // the plan here goes first, so its sessions can't be taken for the done ones in the backup
            resetPlan()
            update { st ->
                from.copy(
                    runs = (st.runs + added).sortedByDescending { it.startMs },
                    pastMilestones = (from.pastMilestones + st.pastMilestones).distinct(),
                    analyticsVersion = minOf(from.analyticsVersion, st.analyticsVersion),
                    // this phone's watch must not send again what was deleted here
                    watchRuns = (st.watchRuns + from.watchRuns).distinct().take(WATCH_RUNS_KEPT),
                )
            }
            recoverKept()
            added.size
        } finally {
            files.delete("restore")
        }
    }

    // ---- run in progress ------------------------------------------------------------------

    /**
     * Saves the progress of the run being recorded, so a crash or the phone killing the app
     * loses at most a few seconds. The track goes where the finished run's track will go.
     */
    fun saveCheckpoint(r: RunRecord, points: List<TrackPoint>) = synchronized(this) {
        writeTrack(r.id, points)
        files.write(checkpoint, runToJson(r).toString(), flush = true)
    }

    /** The run was saved or discarded: drop its progress (and, if discarded, its track). */
    fun clearCheckpoint(discardTrackOf: String? = null) = synchronized(this) {
        discardTrackOf?.let { files.delete(trackFile(it)) }
        files.delete(checkpoint)
    }

    /**
     * A progress file left behind means the app stopped mid-run (crash, or the phone closed it).
     * Called at start-up, before any run can be recording: keeps the run up to the last save.
     */
    private fun recoverInterruptedRun() {
        if (!files.exists(checkpoint)) return
        val r = runCatching { runFromJson(JSONObject(files.read(checkpoint)!!)) }.getOrNull()
        when {
            r == null -> runCatching { files.copy(checkpoint, "run-in-progress.damaged-${wallClockMs()}.json") }
            _state.value.runs.any { it.id == r.id } -> Unit   // it was saved after all
            r.sec < 1 -> files.delete(trackFile(r.id))
            else -> runCatching {
                val pts = readTrack(r.id)
                val (efforts, ascent) = analyse(pts)
                addRun(r.copy(efforts = efforts, ascentM = ascent), pts)
                notices += "Your last run was interrupted. It has been saved up to ${Fmt.km(r.metres, 1)} km."
            }
        }
        files.delete(checkpoint)
    }

    // ---- tracks ---------------------------------------------------------------------------

    private fun writeTrack(id: String, points: List<TrackPoint>) = files.write(
        trackFile(id),
        buildString {
            append(TrackCsv.HEADER).append('\n')
            points.forEach { append(TrackCsv.line(it)).append('\n') }
        },
    )

    private fun trackFile(id: String) = "tracks/$id.csv"

    /** A run's GPS track as it is stored: every raw reading, as CSV. */
    fun trackCsv(id: String): String? = files.read(trackFile(id))

    fun readTrack(id: String): List<TrackPoint> = trackCsv(id)?.lineSequence()?.drop(1)?.mapNotNull { TrackCsv.parse(it) }?.toList().orEmpty()

    // ---- JSON -----------------------------------------------------------------------------

    private fun save(s: AppState) {
        if (!keepOffStateFile) files.write(file, toJson(s).toString(), flush = true)
    }

    /**
     * Reads state.json. If it can't be read, it is never overwritten or silently replaced by an
     * empty state: it is kept aside as state.json.damaged-<time> and the backup taken at the last
     * clean start is used instead. Only if that fails too does the app start empty.
     */
    private fun load(): AppState {
        if (!files.exists(file)) {
            // a missing file with a backup present means something went wrong, not a fresh install
            return if (files.exists(backup)) restoreBackup("Your saved data was missing.") else AppState()
        }
        val ok = runCatching { fromJson(JSONObject(files.read(file)!!)) }.getOrNull()
        if (ok != null) {
            runCatching { files.copy(file, backup) }
            return ok
        }
        val kept = runCatching { files.copy(file, "state.json.damaged-${wallClockMs()}") }.isSuccess
        if (!kept) keepOffStateFile = true
        return restoreBackup("Your saved data couldn't be read.")
    }

    private fun restoreBackup(problem: String): AppState {
        val restored = runCatching { fromJson(JSONObject(files.read(backup)!!)) }.getOrNull()
        if (restored != null) {
            notices += "$problem It has been restored from a backup, so recent changes may be missing."
            runCatching { save(restored) }
            return restored
        }
        notices += if (keepOffStateFile) "$problem It has been left as it is, so changes made now won't be saved."
            else "$problem A copy has been kept, but the app is starting fresh."
        return AppState()
    }

    companion object {
        /** 1: climb from distance-smoothed altitude, barometer when recorded (was GPS, 15 s smoothing, 2 m step). */
        const val ANALYTICS_VERSION = 1

        /** How many watch runs the phone remembers having saved: far more than a watch could be holding. */
        private const val WATCH_RUNS_KEPT = 200

        /** JSON has no NaN, so non-finite numbers are stored as null. */
        private fun num(d: Double): Any = if (d.isFinite()) d else JSONObject.NULL
        private fun JSONObject.dbl(k: String): Double = if (isNull(k)) Double.NaN else getDouble(k)

        fun toJson(s: AppState): JSONObject = JSONObject().apply {
            s.profile?.let { p ->
                put("profile", JSONObject().apply {
                    put("recentDistance", p.recentDistance.name)
                    put("recentSec", p.recentSec)
                    put("goal", p.goal.name)
                    put("startEpochDay", p.startEpochDay)
                    put("raceEpochDay", p.raceEpochDay)
                    put("days", JSONArray(p.days))
                    put("currentKm", p.currentKm)
                    put("peakKm", p.peakKm ?: JSONObject.NULL)
                    put("terrain", p.terrain.name)
                    put("hills", p.hills)
                    put("level", p.level.name)
                    put("recoveryWeeks", p.recoveryWeeks)
                })
            }
            put("done", JSONArray(s.done.toList()))
            put("analyticsVersion", s.analyticsVersion)
            put("moves", JSONObject().apply { s.moves.forEach { (id, day) -> put(id, day) } })
            put("kept", JSONObject().apply { s.kept.forEach { (id, w) -> put(id, workoutToJson(w)) } })
            put("pastMilestones", JSONArray().apply {
                s.pastMilestones.forEach { put(JSONObject().put("title", it.title).put("epochDay", it.epochDay)) }
            })
            put("eased", JSONObject().apply { s.eased.forEach { (id, percent) -> put(id, percent) } })
            put("raceKit", JSONArray(s.raceKit.toList()))
            put("watchRuns", JSONArray(s.watchRuns))
            put("settings", JSONObject().apply {
                put("voice", s.settings.voice)
                put("paceAlerts", s.settings.paceAlerts)
                put("splits", s.settings.splits)
            })
            put("runs", JSONArray().apply {
                s.runs.forEach { put(runToJson(it)) }
            })
        }

        fun runToJson(r: RunRecord): JSONObject = JSONObject().apply {
            put("id", r.id)
            put("epochDay", r.epochDay)
            put("workoutId", r.workoutId ?: JSONObject.NULL)
            put("title", r.title)
            put("startMs", r.startMs)
            put("sec", r.sec)
            put("metres", r.metres)
            put("splits", JSONArray().apply { r.splits.forEach { put(num(it)) } })
            put("startClockMs", r.startClockMs)
            put("stepStartsMs", JSONArray(r.stepStartsMs))
            put("sentToStrava", r.sentToStrava)
            put("ascentM", num(r.ascentM))
            r.feel?.let { put("feel", it.name) }
            if (r.sore.isNotEmpty()) put("sore", JSONArray(r.sore.map { it.name }))
            if (r.easeAnswered) put("easeAnswered", true)
            r.efforts?.let { es ->
                put("efforts", JSONArray().apply {
                    es.forEach { e -> put(JSONObject().put("label", e.label).put("metres", e.metres).put("sec", e.sec)) }
                })
            }
            put("steps", JSONArray().apply {
                r.steps.forEach { st ->
                    put(JSONObject().apply {
                        put("label", st.label)
                        put("zone", st.zoneCode)
                        put("fast", num(st.fast))
                        put("slow", num(st.slow))
                        put("sec", st.sec)
                        put("metres", st.metres)
                    })
                }
            })
        }

        fun fromJson(o: JSONObject): AppState {
            val profile = o.optJSONObject("profile")?.let { p ->
                val days = p.getJSONArray("days").let { a -> (0 until a.length()).map { a.getInt(it) } }
                Profile(
                    recentDistance = Distance.valueOf(p.getString("recentDistance")),
                    recentSec = p.getDouble("recentSec"),
                    goal = Goal.valueOf(p.getString("goal")),
                    startEpochDay = p.getLong("startEpochDay"),
                    raceEpochDay = p.getLong("raceEpochDay"),
                    days = days,
                    currentKm = p.getDouble("currentKm"),
                    peakKm = if (p.isNull("peakKm")) null else p.getDouble("peakKm"),
                    terrain = runCatching { Terrain.valueOf(p.optString("terrain", "FLAT")) }.getOrDefault(Terrain.FLAT),
                    hills = p.optBoolean("hills", false),
                    level = runCatching { Level.valueOf(p.optString("level", "INTERMEDIATE")) }.getOrDefault(Level.INTERMEDIATE),
                    recoveryWeeks = p.optInt("recoveryWeeks", 0),
                )
            }
            val done = o.optJSONArray("done")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            val settings = o.optJSONObject("settings")?.let {
                Settings(it.optBoolean("voice", true), it.optBoolean("paceAlerts", true), it.optBoolean("splits", true))
            } ?: Settings()
            val runs = o.optJSONArray("runs")?.let { a ->
                (0 until a.length()).map { i -> runFromJson(a.getJSONObject(i)) }
            } ?: emptyList()
            val moves = o.optJSONObject("moves")?.let { m -> m.keys().asSequence().associateWith { m.getLong(it) } } ?: emptyMap()
            // a kept workout that can't be read is dropped: it is taken again from the plan
            val kept = o.optJSONObject("kept")?.let { k ->
                k.keys().asSequence().mapNotNull { id -> runCatching { id to workoutFromJson(k.getJSONObject(id)) }.getOrNull() }.toMap()
            } ?: emptyMap()
            val past = o.optJSONArray("pastMilestones")?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    runCatching { a.getJSONObject(i).let { Milestone(it.getString("title"), it.getLong("epochDay")) } }.getOrNull()
                }
            } ?: emptyList()
            val eased = o.optJSONObject("eased")?.let { m -> m.keys().asSequence().associateWith { m.getInt(it) } } ?: emptyMap()
            val raceKit = o.optJSONArray("raceKit")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            val watchRuns = o.optJSONArray("watchRuns")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
            return AppState(profile, done, settings, runs, o.optInt("analyticsVersion", 0), moves, kept, past, eased, raceKit, watchRuns)
        }

        fun workoutToJson(w: Workout): JSONObject = JSONObject().apply {
            put("epochDay", w.epochDay)
            put("planDay", w.planDay)
            put("week", w.week)
            put("phase", w.phase.name)
            put("type", w.type.name)
            put("note", w.note)
            fun step(s: Step) = JSONObject().apply {
                put("kind", s.kind.name)
                put("secs", s.secs ?: JSONObject.NULL)
                put("metres", s.metres ?: JSONObject.NULL)
                put("zone", s.zone?.name ?: JSONObject.NULL)
                put("hill", s.hill)
                put("walk", s.walk)
            }
            put("blocks", JSONArray().apply {
                w.blocks.forEach { b ->
                    put(when (b) {
                        is Single -> JSONObject().put("step", step(b.step))
                        is Repeat -> JSONObject().put("times", b.times).put("steps", JSONArray().apply { b.steps.forEach { put(step(it)) } })
                    })
                }
            })
        }

        fun workoutFromJson(o: JSONObject): Workout {
            fun step(s: JSONObject) = Step(
                kind = StepKind.valueOf(s.getString("kind")),
                secs = if (s.isNull("secs")) null else s.getDouble("secs"),
                metres = if (s.isNull("metres")) null else s.getDouble("metres"),
                zone = if (s.isNull("zone")) null else Zone.valueOf(s.getString("zone")),
                hill = s.optBoolean("hill", false),
                walk = s.optBoolean("walk", false),
            )
            val blocks = o.getJSONArray("blocks").let { a ->
                (0 until a.length()).map { i ->
                    val b = a.getJSONObject(i)
                    if (b.has("step")) Single(step(b.getJSONObject("step")))
                    else Repeat(b.getInt("times"), b.getJSONArray("steps").let { sa -> (0 until sa.length()).map { step(sa.getJSONObject(it)) } })
                }
            }
            return Workout(
                epochDay = o.getLong("epochDay"),
                week = o.getInt("week"),
                phase = Phase.valueOf(o.getString("phase")),
                type = SessionType.valueOf(o.getString("type")),
                blocks = blocks,
                note = o.optString("note", ""),
                planDay = o.optLong("planDay", o.getLong("epochDay")),
            )
        }

        fun runFromJson(r: JSONObject): RunRecord {
            val steps = r.getJSONArray("steps").let { sa ->
                (0 until sa.length()).map { j ->
                    val s = sa.getJSONObject(j)
                    StepResult(s.getString("label"), s.getString("zone"), s.dbl("fast"), s.dbl("slow"), s.getDouble("sec"), s.getDouble("metres"))
                }
            }
            val splits = r.getJSONArray("splits").let { sa -> (0 until sa.length()).map { j -> if (sa.isNull(j)) Double.NaN else sa.getDouble(j) } }
            return RunRecord(
                id = r.getString("id"),
                epochDay = r.getLong("epochDay"),
                workoutId = if (r.isNull("workoutId")) null else r.getString("workoutId"),
                title = r.getString("title"),
                startMs = r.getLong("startMs"),
                sec = r.getDouble("sec"),
                metres = r.getDouble("metres"),
                steps = steps,
                splits = splits,
                startClockMs = r.optLong("startClockMs", 0),
                stepStartsMs = r.optJSONArray("stepStartsMs")?.let { sa -> (0 until sa.length()).map { j -> sa.getLong(j) } } ?: emptyList(),
                sentToStrava = r.optBoolean("sentToStrava") || !r.isNull("stravaId"),
                ascentM = if (r.isNull("ascentM")) Double.NaN else r.getDouble("ascentM"),
                feel = Feel.entries.firstOrNull { it.name == r.optString("feel") },
                sore = r.optJSONArray("sore")?.let { a -> (0 until a.length()).mapNotNull { i -> Sore.entries.firstOrNull { it.name == a.getString(i) } }.toSet() } ?: emptySet(),
                easeAnswered = r.optBoolean("easeAnswered", false),
                efforts = r.optJSONArray("efforts")?.let { ea ->
                    (0 until ea.length()).map { k ->
                        val e = ea.getJSONObject(k)
                        Effort(e.getString("label"), e.getDouble("metres"), e.getDouble("sec"))
                    }
                },
            )
        }
    }
}
