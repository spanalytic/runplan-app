package dev.runplan.app.data

import dev.runplan.app.RunPlan
import dev.runplan.core.ActivityFiles
import dev.runplan.core.Analytics
import dev.runplan.core.Day
import dev.runplan.core.Fmt
import dev.runplan.core.Lap
import dev.runplan.core.Plan
import dev.runplan.core.RunStat
import dev.runplan.core.TrackPoint
import dev.runplan.core.Vdot
import dev.runplan.core.fixed

/** A file to share: its [name], type and contents. */
data class ExportFile(val name: String, val mime: String, val text: String)

/** CSV, GPX and TCX exports, shared through the system share sheet. */
object Exports {
    private fun share(file: ExportFile, title: String) = RunPlan.phone.share(listOf(file), title)

    private fun csvCell(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    private fun n(d: Double, digits: Int = 1) = if (d.isFinite()) fixed(d, digits) else ""

    private fun csv(name: String, header: String, rows: List<List<String>>) =
        ExportFile(name, "text/csv", (listOf(header) + rows.map { it.joinToString(",") }).joinToString("") { it + "\n" })

    /** One row per run. */
    fun runsCsv(runs: List<RunRecord>) = share(
        csv(
            "runplan_runs.csv",
            "date,title,workout_id,duration_sec,distance_km,avg_pace_sec_per_km,avg_pace,steps_on_target,steps_with_target,felt,sore",
            runs.sortedBy { it.startMs }.map { r ->
                val targeted = r.steps.mapNotNull { it.hit }
                listOf(
                    Day(r.epochDay).toString(), csvCell(r.title), r.workoutId ?: "",
                    n(r.sec, 0), n(r.metres / 1000, 3), n(r.pace, 0), Fmt.pace(r.pace),
                    targeted.count { it }.toString(), targeted.size.toString(),
                    r.feel?.label ?: "", csvCell(r.sore.joinToString(" ") { it.label }),
                )
            },
        ),
        "Export runs",
    )

    /** One row per week from the first run to this week, with planned km where a plan covers it. */
    fun weeklyCsv(runs: List<RunRecord>, plan: Plan?) {
        if (runs.isEmpty()) return
        val today = Day.today().epochDay
        val weeks = ((Analytics.mondayOf(today) - Analytics.mondayOf(runs.minOf { it.epochDay })) / 7 + 1).toInt()
        val periods = Analytics.weekly(runs.map { RunStat(it.epochDay, it.metres, it.sec) }, today, weeks)
        share(
            csv(
                "runplan_weekly.csv", "week_start,runs,distance_km,duration_sec,avg_pace_sec_per_km,planned_km",
                periods.map { p ->
                    val planned = plan?.let { pl ->
                        pl.workouts.filter { it.epochDay in p.startEpochDay until p.startEpochDay + 7 }
                            .takeIf { it.isNotEmpty() }?.sumOf { it.estimate(pl.paces).first }
                    }
                    val pace = if (p.metres > 0) p.sec / (p.metres / 1000) else Double.NaN
                    listOf(
                        Day(p.startEpochDay).toString(), p.runs.toString(), n(p.metres / 1000, 2),
                        n(p.sec, 0), n(pace, 0), planned?.let { n(it, 1) } ?: "",
                    )
                },
            ),
            "Export weekly distance",
        )
    }

    /** Every best effort in every run, with the 5K time it predicts. */
    fun effortsCsv(runs: List<RunRecord>) = share(
        csv(
            "runplan_best_efforts.csv", "date,run_title,effort,distance_m,time_sec,pace_sec_per_km,predicted_5k_sec",
            runs.sortedBy { it.startMs }.flatMap { r ->
                r.efforts.orEmpty().map { e ->
                    listOf(
                        Day(r.epochDay).toString(), csvCell(r.title), e.label, n(e.metres, 1),
                        n(e.sec, 1), n(e.pace, 1), if (e.metres >= 1600) n(Vdot.predictTime(e.vdot, 5000.0), 0) else "",
                    )
                }
            },
        ),
        "Export best efforts",
    )

    private fun stem(r: RunRecord) = "runplan_${Day(r.epochDay)}"

    private fun stepsFile(r: RunRecord) = csv(
        "${stem(r)}_steps.csv", "step,label,zone,target_fast,target_slow,duration_sec,distance_m,pace_sec_per_km,on_target,on_or_ahead",
        r.steps.mapIndexed { i, s ->
            listOf(
                (i + 1).toString(), csvCell(s.label), s.zoneCode, n(s.fast, 0), n(s.slow, 0),
                n(s.sec, 0), n(s.metres, 0), n(s.pace, 0), s.hit?.toString() ?: "", s.onOrAhead?.toString() ?: "",
            )
        },
    )

    private fun trackFile(r: RunRecord): ExportFile? =
        RunPlan.store.trackCsv(r.id)?.let { ExportFile("${stem(r)}_track.csv", "text/csv", it) }

    /** The time on the track's clock when the run started. */
    private fun clock0(r: RunRecord, points: List<TrackPoint>) = if (r.startClockMs > 0) r.startClockMs else points.first().tMs

    private fun gpxFile(r: RunRecord, points: List<TrackPoint>): ExportFile? = if (points.isEmpty()) null else
        ExportFile("${stem(r)}.gpx", "application/gpx+xml", ActivityFiles.gpx(r.title, r.startMs, clock0(r, points), points))

    /** TCX with one lap per workout step. */
    fun tcxFile(r: RunRecord, points: List<TrackPoint>, name: String = "${stem(r)}.tcx"): ExportFile? {
        if (points.isEmpty()) return null
        val laps = r.steps.mapIndexedNotNull { i, s -> r.stepStartsMs.getOrNull(i)?.let { Lap(it, s.sec, s.metres, s.label.startsWith("Recovery")) } }
        return ExportFile(name, "application/vnd.garmin.tcx+xml", ActivityFiles.tcx(r.startMs, clock0(r, points), points, laps, Strava.description(r)))
    }

    /** One row per step of one run. */
    fun stepsCsv(r: RunRecord) = share(stepsFile(r), "Export steps")

    /** Raw GPS fixes (time, position, accuracy, Doppler speed) as CSV. */
    fun trackCsv(r: RunRecord) { trackFile(r)?.let { share(it, "Export GPS track") } }

    /** GPX track (filtered positions) for Strava, Garmin Connect etc. */
    fun gpx(r: RunRecord, points: List<TrackPoint>) { gpxFile(r, points)?.let { share(it, "Export GPX") } }

    fun tcx(r: RunRecord, points: List<TrackPoint>) { tcxFile(r, points)?.let { share(it, "Export TCX") } }

    /** GPX, TCX, steps CSV and GPS CSV in one share. */
    fun all(r: RunRecord, points: List<TrackPoint>) =
        RunPlan.phone.share(listOfNotNull(gpxFile(r, points), tcxFile(r, points), stepsFile(r), trackFile(r)), "Export all")
}
