package dev.runplan.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import dev.runplan.app.AndroidParts
import dev.runplan.app.RunPlan
import dev.runplan.app.data.RunRecord
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.TrackPoint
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

/** Map pictures on OpenStreetMap tiles. */
actual object MapPictures {
    private const val VERSION = 1
    private const val WAIT_MS = 20_000L
    private val memory = LruCache<String, Bitmap>(24)
    /** One at a time: each needs its own tile loader. */
    private val making = Mutex()

    private fun dir(ctx: Context) = File(ctx.cacheDir, "maps").apply { mkdirs() }
    private fun name(id: String, l: MapLook) = mapPictureName(id, l, VERSION)

    actual fun cached(id: String, look: MapLook): ImageBitmap? = memory.get(name(id, look))?.asImageBitmap()

    actual fun forget(id: String) {
        dir(AndroidParts.context).listFiles()?.filter { it.name.startsWith("$id-") }?.forEach { it.delete() }
        memory.evictAll()
    }

    actual suspend fun load(r: RunRecord, look: MapLook): ImageBitmap? = picture(AndroidParts.context, r, look)?.asImageBitmap()

    private suspend fun picture(ctx: Context, r: RunRecord, look: MapLook): Bitmap? {
        val name = name(r.id, look)
        memory.get(name)?.let { return it }
        val file = File(dir(ctx), name)
        withContext(Dispatchers.IO) { if (file.exists()) BitmapFactory.decodeFile(file.path) else null }?.let { memory.put(name, it); return it }
        return making.withLock {
            val track = withContext(Dispatchers.IO) { downsample(RunPlan.store.readTrack(r.id), 900) }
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
        drawRoute(androidx.compose.ui.graphics.Canvas(c), r, track, xs, ys, look)
        if (look.credit) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG)
            fill.color = Palette.Slate.toArgb()
            fill.textSize = 9 * look.density
            fill.textAlign = Paint.Align.RIGHT
            c.drawText(ON_PICTURE, look.widthPx - 8 * look.density, look.heightPx - look.insetBottom - 6 * look.density, fill)
        }
        return out
    }

    private const val ON_PICTURE = "© OpenStreetMap contributors"
    actual val CREDIT = "Maps $ON_PICTURE"
}
