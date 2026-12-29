package dev.runplan.app.data

import dev.runplan.app.RunPlan
import dev.runplan.core.Day
import dev.runplan.core.Fmt
import dev.runplan.core.TrackPoint

/**
 * Free Strava route (no API app, no subscription): the run as a TCX file, with one lap per workout
 * step, handed to the phone to upload.
 */
object Strava {
    const val UPLOAD_URL = "https://www.strava.com/upload/select"

    /** Returns what the person has to do next, or null if the phone shows them. Fails if the run has no track. */
    fun send(r: RunRecord, points: List<TrackPoint>): String? {
        check(points.size >= 2) { "This run has no GPS track to upload." }
        val file = Exports.tcxFile(r, points, "runplan_${Day(r.epochDay)}_${r.id.takeLast(6)}.tcx")!!
        return RunPlan.phone.sendToStrava(file).also { RunPlan.store.markSentToStrava(r.id) }
    }

    fun description(r: RunRecord): String = buildString {
        val w = r.workoutId?.let { RunPlan.store.plan.value?.find(it) }
        if (w != null) append(Fmt.summary(w)).append('\n')
        val paced = r.steps.filter { it.fast.isFinite() && it.label.startsWith("Rep") }
        if (paced.isNotEmpty()) {
            append("Reps on or ahead of target: ${paced.count { it.onOrAhead == true }} of ${paced.size}\n")
            paced.forEach { append("${it.label}: ${Fmt.pace(it.pace)}/km (target ${Fmt.band(it.fast, it.slow)})\n") }
        }
        append("Recorded with RunPlan")
    }
}
