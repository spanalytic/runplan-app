package dev.runplan.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import dev.runplan.app.R
import dev.runplan.app.data.AppState
import dev.runplan.app.ui.components.barWidths
import dev.runplan.app.ui.components.bars
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.Countdown
import dev.runplan.core.NextUp
import dev.runplan.core.Paces
import dev.runplan.core.Plan
import dev.runplan.core.PlanView
import dev.runplan.core.RunStat
import dev.runplan.core.WeekGlance
import dev.runplan.core.Widgets
import kotlin.math.min
import kotlin.math.roundToInt

/** The three home screen widgets. Sizes in dp are used until the home screen says how much room there is. */
enum class WidgetKind(val title: String, val widthDp: Int, val heightDp: Int) {
    NEXT("Next workout", 340, 170),
    COUNTDOWN("Days to race day", 160, 160),
    WEEK("This week", 160, 160),
}

/** A widget ready to show: its picture, the same in words for screen readers, and the session its button starts. */
class WidgetView(val picture: Bitmap, val words: String, val startId: String? = null)

/** Draws the widgets as pictures, so they use the app's own fonts and charts, which widgets can't otherwise do. */
class WidgetArt(ctx: Context) {
    private val density = ctx.resources.displayMetrics.density
    private val condensed = font(ctx, R.font.barlow_condensed_semibold)
    private val condensedBold = font(ctx, R.font.barlow_condensed_bold)
    private val body = font(ctx, R.font.barlow_medium)

    private fun font(ctx: Context, id: Int) = runCatching { ResourcesCompat.getFont(ctx, id) }.getOrNull() ?: Typeface.DEFAULT

    fun view(kind: WidgetKind, state: AppState, plan: Plan?, today: Long, widthDp: Int = kind.widthDp, heightDp: Int = kind.heightDp): WidgetView = when (kind) {
        WidgetKind.NEXT -> {
            val n = Widgets.next(plan, state.done, today)
            val size = listOfNotNull(n.km?.let { "%.1f km".format(it) }, n.minutes?.let { "$it minutes" }).joinToString(", ")
            WidgetView(paint(widthDp, heightDp) { next(it, n, plan?.paces) }, listOf(n.label, n.title, size).filter { it.isNotEmpty() }.joinToString(". "), n.startId)
        }
        WidgetKind.COUNTDOWN -> {
            val c = Widgets.countdown(plan, state.done, today)
            WidgetView(paint(widthDp, heightDp) { countdown(it, c) }, "${c.big} ${c.small}".replace("✓ ", "").replace("– ", ""))
        }
        WidgetKind.WEEK -> {
            val w = Widgets.week(plan, state.done, state.runs.map { RunStat(it.epochDay, it.metres, it.sec) }, today)
            WidgetView(paint(widthDp, heightDp) { week(it, w) }, "This week: ${amount(w.ran, w)}" + if (w.planned > 0) " of ${w.planned.roundToInt()} ${w.unit}" else " ${w.unit}")
        }
    }

    /** Draws in dp. */
    private fun paint(widthDp: Int, heightDp: Int, draw: (Board) -> Unit): Bitmap {
        val b = Bitmap.createBitmap((widthDp * density).toInt().coerceAtLeast(1), (heightDp * density).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        draw(Board(Canvas(b).apply { scale(this@WidgetArt.density, this@WidgetArt.density) }, widthDp.toFloat(), heightDp.toFloat()))
        return b
    }

    private class Board(val c: Canvas, val w: Float, val h: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        fun text(s: String, x: Float, y: Float, size: Float, face: Typeface, colour: Color, room: Float = Float.MAX_VALUE, align: Paint.Align = Paint.Align.LEFT): Float {
            p.style = Paint.Style.FILL
            p.typeface = face
            p.color = colour.toArgb()
            p.textAlign = align
            p.textSize = size
            val wide = p.measureText(s)
            if (wide > room) p.textSize = size * room / wide
            c.drawText(s, x, y, p)
            return p.measureText(s)
        }

        fun ring(x: Float, y: Float, r: Float, stroke: Float, colour: Color, sweep: Float = 360f) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = stroke
            p.strokeCap = if (sweep < 360f) Paint.Cap.ROUND else Paint.Cap.BUTT
            p.color = colour.toArgb()
            c.drawArc(RectF(x - r, y - r, x + r, y + r), -90f, sweep, false, p)
        }

        fun dot(x: Float, y: Float, r: Float, colour: Color) {
            p.style = Paint.Style.FILL
            p.color = colour.toArgb()
            c.drawCircle(x, y, r, p)
        }
    }

    private fun next(b: Board, n: NextUp, paces: Paces?) {
        val pad = 18f
        val room = b.w - 2 * pad - if (n.startId != null) PLAY_DP + 8f else 0f
        val w = n.workout
        if (w == null || paces == null) {
            b.text(n.label, pad, b.h / 2 - 14, 14f, body, Palette.Slate, room)
            b.text(n.title, pad, b.h / 2 + 18, 32f, condensed, Palette.Ink, room)
            return
        }
        b.text(n.label, pad, pad + 12, 14f, body, Palette.Slate, room)
        b.text(n.title, pad, pad + 43, 32f, condensed, Palette.Ink, room)
        // the session's shape fills what's left, above its distance and time if there's room for both
        val top = maxOf(pad + 56, if (n.startId != null) pad + PLAY_DP + 4f else 0f)
        val numbers = b.h - pad - top >= 56
        val bottom = b.h - pad - if (numbers) 34 else 0
        if (bottom - top >= 14) {
            val bars = bars(w, paces)
            val gap = if (bars.size > 12) 1.5f else 3f
            val widths = barWidths(bars, b.w - 2 * pad - gap * (bars.size - 1))
            var x = pad
            bars.forEachIndexed { i, bar ->
                val h = Palette.height(bar.zone) * (bottom - top)
                b.p.style = Paint.Style.FILL
                b.p.color = Palette.zone(bar.zone).toArgb()
                val r = min(widths[i] / 2, if (bars.size > 12) 2f else 5f)
                b.c.drawRoundRect(RectF(x, bottom - h, x + widths[i], bottom), r, r, b.p)
                x += widths[i] + gap
            }
        }
        if (numbers) {
            var x = pad
            for ((value, unit) in listOf(n.km?.let { "%.1f".format(it) } to "km", n.minutes?.toString() to "min")) {
                if (value == null) continue
                x += b.text(value, x, b.h - pad, 24f, condensed, Palette.Ink) + 4
                x += b.text(unit, x, b.h - pad, 14f, body, Palette.Slate) + 18
            }
        }
    }

    private fun countdown(b: Board, n: Countdown) {
        val d = min(b.w, b.h) - 28
        val stroke = d * 0.095f
        val r = (d - stroke) / 2
        val x = b.w / 2
        val y = b.h / 2
        b.ring(x, y, r, stroke, Palette.Soft)
        if (n.done > 0) b.ring(x, y, r, stroke, Palette.Signal, (360 * n.done).toFloat().coerceAtMost(360f))
        val inside = 2 * r - stroke
        // short numbers go big, words ("Race day") shrink to fit
        b.text(n.big, x, y + d * 0.09f, d * 0.4f, condensedBold, Palette.Ink, inside * 0.8f, Paint.Align.CENTER)
        b.text(n.small, x, y + d * 0.235f, maxOf(d * 0.105f, 11f), body, Palette.Slate, inside * 0.8f, Paint.Align.CENTER)
    }

    private fun amount(v: Double, w: WeekGlance) = if (w.unit == "min") "${v.roundToInt()}" else "%.1f".format(v)

    private fun week(b: Board, w: WeekGlance) {
        val pad = 16f
        val room = b.w - 2 * pad
        b.text("This week", pad, pad + 18, 22f, condensed, Palette.Ink, room)
        val rest = if (w.planned > 0) "of ${w.planned.roundToInt()} ${w.unit}" else w.unit
        val y = (pad + 18 + b.h - pad - 10) / 2 + 14
        val x = pad + b.text(amount(w.ran, w), pad, y, 42f, condensedBold, Palette.Ink, room * 0.55f) + 5
        b.text(rest, x, y, 15f, body, Palette.Slate, b.w - pad - x)
        // a dot per day: filled when run, a ring when still to come
        val step = (room - 16) / 6
        val dots = b.h - pad - 9
        w.days.forEachIndexed { i, d ->
            val cx = pad + 8 + i * step
            val colour = d.workout?.let { Palette.zone(PlanView.keyZone(it)) }
            when {
                colour != null && d.done -> b.dot(cx, dots, 8f, colour)
                colour != null -> b.ring(cx, dots, 6.5f, 3f, colour)
                d.ran -> b.dot(cx, dots, 8f, Palette.Slate)
                else -> b.dot(cx, dots, 2.5f, Color(0xFFC3CAD3))
            }
            if (d.today) b.dot(cx, dots + 14, 2f, Palette.Ink)
        }
    }

    companion object {
        /** The start button, which sits on top of the picture (see widget_picture.xml). */
        const val PLAY_DP = 52
    }
}
