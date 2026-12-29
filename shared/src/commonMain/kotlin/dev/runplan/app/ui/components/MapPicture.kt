package dev.runplan.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.runplan.app.RunPlan
import dev.runplan.app.data.RunRecord
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.PlanView
import dev.runplan.core.RouteLine
import dev.runplan.core.TrackPoint
import dev.runplan.core.Zone
import dev.runplan.core.radians
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.math.cos

/** Recoveries, walks and waits on the map: darker than elsewhere, as the map itself is grey. */
private val QuietOnMap = Color(0xFF7D8896)

fun mapColour(z: Zone?): Color = if (z == null) QuietOnMap else Palette.zone(z)

/** How a map picture is made. [insetTop] and [insetBottom] are covered by other things, so the route keeps clear of them. */
data class MapLook(val widthPx: Int, val heightPx: Int, val density: Float, val line: Float, val insetTop: Float = 0f, val insetBottom: Float = 0f, val credit: Boolean = false)

/**
 * Still pictures of a run's route on the map, coloured by the part of the workout. Each is made
 * once and kept in the phone's cache, so a page of them opens quickly, works offline and doesn't
 * ask the map server for the same tiles again. Without a connection the first time, there's no
 * picture yet: [load] gives null and tries again next time. Android draws on OpenStreetMap, the
 * iPhone on Apple Maps.
 */
expect object MapPictures {
    /** Whose maps they are, for the page that shows them. */
    val CREDIT: String
    fun cached(id: String, look: MapLook): ImageBitmap?
    suspend fun load(r: RunRecord, look: MapLook): ImageBitmap?
    /** Drop a deleted run's pictures. */
    fun forget(id: String)
}

/** A picture's file name: a new look or a new way of drawing gets a new file. */
internal fun mapPictureName(id: String, l: MapLook, version: Int) =
    "$id-${l.widthPx}x${l.heightPx}-${l.insetTop.toInt()}-${l.insetBottom.toInt()}-v$version.jpg"

/**
 * Draws the route on a map picture. [xs] and [ys] are where each point of [track] is on it, in
 * pixels. An out-and-back shows both ways side by side.
 */
internal fun drawRoute(c: Canvas, r: RunRecord, track: List<TrackPoint>, xs: FloatArray, ys: FloatArray, look: MapLook) {
    val line = look.line * look.density
    val (ox, oy) = RouteLine.offset(xs, ys, line * 0.55f, 10f * look.density)
    val paint = Paint().apply { isAntiAlias = true; style = PaintingStyle.Stroke; strokeCap = StrokeCap.Round; strokeJoin = StrokeJoin.Round }
    val path = Path()
    path.moveTo(ox[0], oy[0])
    for (i in 1 until ox.size) path.lineTo(ox[i], oy[i])
    paint.color = Color.White
    paint.strokeWidth = line + 3 * look.density
    c.drawPath(path, paint)
    paint.strokeWidth = line
    val colours = track.map { mapColour(zoneAt(r, it.tMs)) }
    var i = 0
    while (i < ox.size - 1) {
        path.reset()
        path.moveTo(ox[i], oy[i])
        val colour = colours[i + 1]
        while (i < ox.size - 1 && colours[i + 1] == colour) { i++; path.lineTo(ox[i], oy[i]) }
        paint.color = colour
        c.drawPath(path, paint)
    }
    val fill = Paint().apply { isAntiAlias = true }
    fun dot(x: Float, y: Float, colour: Color, radius: Float) {
        fill.color = Color.White
        c.drawCircle(Offset(x, y), radius + 2 * look.density, fill)
        fill.color = colour
        c.drawCircle(Offset(x, y), radius, fill)
    }
    dot(ox.first(), oy.first(), Palette.Good, line * 0.9f)
    dot(ox.last(), oy.last(), Palette.Ink, line * 0.9f)
}

/** The zone of the workout step under way at [tMs]. */
private fun zoneAt(r: RunRecord, tMs: Long): Zone? {
    if (r.stepStartsMs.isEmpty() || r.stepStartsMs.size != r.steps.size) return PlanView.keyZone(r.steps)
    val i = r.stepStartsMs.indexOfLast { it <= tMs }.coerceAtLeast(0)
    return PlanView.zoneOf(r.steps[i])
}

/**
 * A run's route on the map, as a still picture that fills [modifier]. Until it's ready (or with no
 * connection to fetch the map) the route is drawn on a plain background.
 */
@Composable
fun MapPicture(r: RunRecord, modifier: Modifier = Modifier, line: Dp = 4.dp, insetTop: Dp = 0.dp, insetBottom: Dp = 0.dp, credit: Boolean = false) {
    BoxWithConstraints(modifier.background(Color(0xFFE4E8ED))) {
        val density = LocalDensity.current
        val look = with(density) {
            MapLook(maxWidth.roundToPx(), maxHeight.roundToPx(), density.density, line.value, insetTop.toPx(), insetBottom.toPx(), credit)
        }
        val picture by produceState(MapPictures.cached(r.id, look), r.id, look) { if (value == null) value = MapPictures.load(r, look) }
        val made = picture
        if (made != null) {
            Image(made, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        } else {
            val shape by produceState<List<TrackPoint>?>(null, r.id) {
                value = withContext(Dispatchers.IO) { downsample(RunPlan.store.readTrack(r.id), 200) }
            }
            Box(Modifier.fillMaxSize().padding(top = insetTop + 14.dp, bottom = insetBottom + 14.dp, start = 14.dp, end = 14.dp), contentAlignment = Alignment.Center) {
                val points = shape
                if (points != null && points.size >= 2) RouteThumb(points, Modifier.fillMaxSize(), color = Palette.zone(PlanView.keyZone(r.steps)), width = line)
                else if (points != null) WorkoutShape(bars(r.steps), height = 48.dp)   // no GPS: the run's shape instead
            }
        }
    }
}

/** Keep at most [max] points, evenly spaced, always including the last. */
fun downsample(points: List<TrackPoint>, max: Int): List<TrackPoint> {
    if (points.size <= max) return points
    val step = points.size.toDouble() / max
    return (0 until max).map { points[(it * step).toInt()] } + points.last()
}

/** The route on its own, with no map behind it (no tiles, no network). */
@Composable
fun RouteThumb(points: List<TrackPoint>, modifier: Modifier = Modifier, color: Color = Palette.Ink, width: Dp = 2.dp) {
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val lat0 = points.first().bestLat
        val k = cos(radians(lat0))
        val xs = points.map { it.bestLon * k }
        val ys = points.map { -it.bestLat }
        val minX = xs.min(); val maxX = xs.max(); val minY = ys.min(); val maxY = ys.max()
        val span = maxOf(maxX - minX, maxY - minY).takeIf { it > 0 } ?: return@Canvas
        val pad = 3.dp.toPx()
        val scale = (minOf(size.width, size.height) - 2 * pad) / span
        val ox = (size.width - (maxX - minX) * scale) / 2
        val oy = (size.height - (maxY - minY) * scale) / 2
        val path = Path()
        xs.indices.forEach { i ->
            val o = Offset((ox + (xs[i] - minX) * scale).toFloat(), (oy + (ys[i] - minY) * scale).toFloat())
            if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        drawPath(path, color, style = Stroke(width = width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
