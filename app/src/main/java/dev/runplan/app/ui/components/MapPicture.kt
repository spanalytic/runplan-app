package dev.runplan.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.util.LruCache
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.runplan.app.RunPlanApp
import dev.runplan.app.data.RunRecord
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.PlanView
import dev.runplan.core.RouteLine
import dev.runplan.core.TrackPoint
import dev.runplan.core.Zone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.drawing.MapSnapshot
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/** Recoveries, walks and waits on the map: darker than elsewhere, as the map itself is grey. */
private val QuietOnMap = Color(0xFF7D8896)

fun mapColour(z: Zone?): Color = if (z == null) QuietOnMap else Palette.zone(z)

/** How a map picture is made. [insetTop] and [insetBottom] are covered by other things, so the route keeps clear of them. */
data class MapLook(val widthPx: Int, val heightPx: Int, val density: Float, val line: Float, val insetTop: Float = 0f, val insetBottom: Float = 0f, val credit: Boolean = false)

/**
 * Still pictures of a run's route on the map, coloured by the part of the workout. Each is made
 * once and kept in the phone's cache, so a page of them opens quickly, works offline and doesn't
 * ask the map server for the same tiles again. Without a connection the first time, there's no
 * picture yet: [load] gives null and tries again next time.
 */
object MapPictures {
    private const val VERSION = 1
    private const val WAIT_MS = 20_000L
    private val memory = LruCache<String, Bitmap>(24)
    /** One at a time: each needs its own tile loader. */
    private val making = Mutex()

    private fun dir(ctx: Context) = File(ctx.cacheDir, "maps").apply { mkdirs() }
    private fun name(id: String, l: MapLook) = "$id-${l.widthPx}x${l.heightPx}-${l.insetTop.toInt()}-${l.insetBottom.toInt()}-v$VERSION.jpg"

    fun cached(id: String, look: MapLook): Bitmap? = memory.get(name(id, look))

    /** Drop a deleted run's pictures. */
    fun forget(ctx: Context, id: String) {
        dir(ctx).listFiles()?.filter { it.name.startsWith("$id-") }?.forEach { it.delete() }
        memory.evictAll()
    }

    suspend fun load(ctx: Context, r: RunRecord, look: MapLook): Bitmap? {
        val name = name(r.id, look)
        memory.get(name)?.let { return it }
        val file = File(dir(ctx), name)
        withContext(Dispatchers.IO) { if (file.exists()) BitmapFactory.decodeFile(file.path) else null }?.let { memory.put(name, it); return it }
        return making.withLock {
            val track = withContext(Dispatchers.IO) { downsample(RunPlanApp.store.readTrack(r.id), 900) }
            if (track.size < 2) return@withLock null
            val made = runCatching { make(ctx, r, track, look) }.getOrNull() ?: return@withLock null
            withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File(file.path + ".tmp")
                    tmp.outputStream().use { made.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    tmp.renameTo(file)
                }
            }
            memory.put(name, made)
            made
        }
    }

    private suspend fun make(ctx: Context, r: RunRecord, track: List<TrackPoint>, look: MapLook): Bitmap? = withContext(Dispatchers.Main) {
        val geo = track.map { GeoPoint(it.bestLat, it.bestLon) }
        val box = BoundingBox.fromGeoPoints(geo)
        val pad = 16 * look.density
        val w = (look.widthPx - 2 * pad).toInt().coerceAtLeast(1)
        val h = (look.heightPx - look.insetTop - look.insetBottom - 2 * pad).toInt().coerceAtLeast(1)
        val zoom = MapView.getTileSystem().getBoundingBoxZoom(box, w, h).let { if (it == Double.MIN_VALUE) 16.0 else it.coerceIn(3.0, 17.0) }
        val shift = ((look.insetTop - look.insetBottom) / 2).toInt()
        val projection = Projection(zoom, look.widthPx, look.heightPx, box.centerWithDateLine, 0f, false, false, 0, shift)
        // the street map is drawn at a whole zoom level, about half size, and enlarged: its streets are
        // then a good width on a phone's fine screen, and it takes a quarter of the downloads
        val tileZoom = floor(zoom - 0.5).coerceAtLeast(2.0)
        val enlarge = 2.0.pow(zoom - tileZoom)
        val under = Projection(
            tileZoom, ceil(look.widthPx / enlarge).toInt(), ceil(look.heightPx / enlarge).toInt(), box.centerWithDateLine,
            0f, false, false, 0, (shift / enlarge).toInt(),
        )
        // the snapshot loads the tiles it needs and calls back once they're all there
        val provider = MapTileProviderBasic(ctx.applicationContext, TileSourceFactory.MAPNIK)
        var snapshot: MapSnapshot? = null
        try {
            val tiles: Bitmap = withTimeoutOrNull(WAIT_MS) {
                suspendCancellableCoroutine<Bitmap> { cont ->
                    val s = MapSnapshot(
                        { done -> if (cont.isActive) cont.resume(done.bitmap) },
                        MapSnapshot.INCLUDE_FLAG_UPTODATE or MapSnapshot.INCLUDE_FLAG_EXPIRED, provider, emptyList(), under,
                    )
                    snapshot = s
                    Thread(s, "map-picture").start()
                }
            } ?: return@withContext null
            withContext(Dispatchers.Default) { draw(r, track, geo, projection, tiles, enlarge.toFloat(), look) }
        } finally {
            snapshot?.onDetach() ?: provider.detach()
        }
    }

    private fun draw(r: RunRecord, track: List<TrackPoint>, geo: List<GeoPoint>, projection: Projection, tiles: Bitmap, enlarge: Float, look: MapLook): Bitmap {
        val out = Bitmap.createBitmap(look.widthPx, look.heightPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // both are centred on the same place
        val w = tiles.width * enlarge
        val h = tiles.height * enlarge
        val x = (look.widthPx - w) / 2
        val y = (look.heightPx - h) / 2
        c.drawBitmap(tiles, null, RectF(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = Muted })
        val pt = Point()
        val xs = FloatArray(geo.size)
        val ys = FloatArray(geo.size)
        geo.forEachIndexed { i, g -> projection.toPixels(g, pt); xs[i] = pt.x.toFloat(); ys[i] = pt.y.toFloat() }
        val line = look.line * look.density
        // an out-and-back shows both ways side by side
        val (ox, oy) = RouteLine.offset(xs, ys, line * 0.55f, 10f * look.density)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val path = Path()
        path.moveTo(ox[0], oy[0])
        for (i in 1 until ox.size) path.lineTo(ox[i], oy[i])
        paint.color = android.graphics.Color.WHITE
        paint.strokeWidth = line + 3 * look.density
        c.drawPath(path, paint)
        paint.strokeWidth = line
        val colours = track.map { mapColour(zoneAt(r, it.tMs)).toArgb() }
        var i = 0
        while (i < ox.size - 1) {
            path.reset()
            path.moveTo(ox[i], oy[i])
            val colour = colours[i + 1]
            while (i < ox.size - 1 && colours[i + 1] == colour) { i++; path.lineTo(ox[i], oy[i]) }
            paint.color = colour
            c.drawPath(path, paint)
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fun dot(x: Float, y: Float, colour: Color, radius: Float) {
            fill.color = android.graphics.Color.WHITE
            c.drawCircle(x, y, radius + 2 * look.density, fill)
            fill.color = colour.toArgb()
            c.drawCircle(x, y, radius, fill)
        }
        dot(ox.first(), oy.first(), Palette.Good, line * 0.9f)
        dot(ox.last(), oy.last(), Palette.Ink, line * 0.9f)
        if (look.credit) {
            fill.color = Palette.Slate.toArgb()
            fill.textSize = 9 * look.density
            fill.textAlign = Paint.Align.RIGHT
            c.drawText(CREDIT, look.widthPx - 8 * look.density, look.heightPx - look.insetBottom - 6 * look.density, fill)
        }
        return out
    }

    /** The zone of the workout step under way at [tMs]. */
    private fun zoneAt(r: RunRecord, tMs: Long): Zone? {
        if (r.stepStartsMs.isEmpty() || r.stepStartsMs.size != r.steps.size) return PlanView.keyZone(r.steps)
        val i = r.stepStartsMs.indexOfLast { it <= tMs }.coerceAtLeast(0)
        return PlanView.zoneOf(r.steps[i])
    }

    const val CREDIT = "© OpenStreetMap contributors"
}

/**
 * A run's route on the map, as a still picture that fills [modifier]. Until it's ready (or with no
 * connection to fetch the map) the route is drawn on a plain background.
 */
@Composable
fun MapPicture(r: RunRecord, modifier: Modifier = Modifier, line: Dp = 4.dp, insetTop: Dp = 0.dp, insetBottom: Dp = 0.dp, credit: Boolean = false) {
    val ctx = LocalContext.current
    BoxWithConstraints(modifier.background(Color(0xFFE4E8ED))) {
        val density = LocalDensity.current
        val look = with(density) {
            MapLook(maxWidth.roundToPx(), maxHeight.roundToPx(), density.density, line.value, insetTop.toPx(), insetBottom.toPx(), credit)
        }
        val picture by produceState(MapPictures.cached(r.id, look), r.id, look) { if (value == null) value = MapPictures.load(ctx, r, look) }
        val made = picture
        if (made != null) {
            Image(made.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        } else {
            val shape by produceState<List<TrackPoint>?>(null, r.id) {
                value = withContext(Dispatchers.IO) { downsample(RunPlanApp.store.readTrack(r.id), 200) }
            }
            Box(Modifier.fillMaxSize().padding(top = insetTop + 14.dp, bottom = insetBottom + 14.dp, start = 14.dp, end = 14.dp), contentAlignment = Alignment.Center) {
                val points = shape
                if (points != null && points.size >= 2) RouteThumb(points, Modifier.fillMaxSize(), color = Palette.zone(PlanView.keyZone(r.steps)), width = line)
                else if (points != null) WorkoutShape(bars(r.steps), height = 48.dp)   // no GPS: the run's shape instead
            }
        }
    }
}
