@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.runplan.app.RunPlan
import dev.runplan.app.data.RunRecord
import dev.runplan.app.data.toByteArray
import dev.runplan.app.data.toNSData
import dev.runplan.core.TrackPoint
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.CoreGraphics.CGSizeMake
import platform.CoreLocation.CLLocationCoordinate2DMake
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.MapKit.MKMapPointForCoordinate
import platform.MapKit.MKMapPointsPerMeterAtLatitude
import platform.MapKit.MKMapRectMake
import platform.MapKit.MKMapSnapshot
import platform.MapKit.MKMapSnapshotOptions
import platform.MapKit.MKMapSnapshotter
import platform.MapKit.MKPointOfInterestFilter
import platform.MapKit.MKStandardMapConfiguration
import platform.MapKit.MKStandardMapEmphasisStyleMuted
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UITraitCollection
import platform.UIKit.UIUserInterfaceStyle
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** Greyed Apple map, without shops and sights, so the route's colours carry the information. */
internal fun mutedMap() = MKStandardMapConfiguration(emphasisStyle = MKStandardMapEmphasisStyleMuted)
    .apply { pointOfInterestFilter = MKPointOfInterestFilter.filterExcludingAllCategories }

/** Map pictures on Apple Maps. */
actual object MapPictures {
    private const val VERSION = 1
    private const val WAIT_MS = 20_000L
    private const val KEEP = 24
    /** The most recent last. Only touched on the main thread. */
    private val memory = LinkedHashMap<String, ImageBitmap>()
    private val making = Mutex()

    private val dir by lazy {
        val caches = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
        "$caches/maps".also { NSFileManager.defaultManager.createDirectoryAtPath(it, withIntermediateDirectories = true, attributes = null, error = null) }
    }

    private fun name(id: String, l: MapLook) = mapPictureName(id, l, VERSION)

    private fun keep(name: String, picture: ImageBitmap) {
        memory[name] = picture
        if (memory.size > KEEP) memory.remove(memory.keys.first())
    }

    actual fun cached(id: String, look: MapLook): ImageBitmap? = memory[name(id, look)]

    actual fun forget(id: String) {
        memory.keys.filter { it.startsWith("$id-") }.forEach { memory.remove(it) }
        val fm = NSFileManager.defaultManager
        fm.contentsOfDirectoryAtPath(dir, null).orEmpty().filterIsInstance<String>().filter { it.startsWith("$id-") }
            .forEach { fm.removeItemAtPath("$dir/$it", null) }
    }

    actual suspend fun load(r: RunRecord, look: MapLook): ImageBitmap? {
        val name = name(r.id, look)
        memory[name]?.let { return it }
        val file = "$dir/$name"
        withContext(Dispatchers.IO) {
            NSData.dataWithContentsOfFile(file)?.let { d -> runCatching { Image.makeFromEncoded(d.toByteArray()).toComposeImageBitmap() }.getOrNull() }
        }?.let { keep(name, it); return it }
        // one at a time, so a page of them doesn't ask for all its maps at once
        return making.withLock {
            val track = withContext(Dispatchers.IO) { downsample(RunPlan.store.readTrack(r.id), 900) }
            if (track.size < 2) return@withLock null
            val map = withTimeoutOrNull(WAIT_MS) { snapshot(track, look) } ?: return@withLock null
            // where the bottom gets covered, the same map again, ending above it: Apple's name, which has to stay in view, is in its corner
            val clear = if (look.insetBottom <= 0) null else withTimeoutOrNull(WAIT_MS) { snapshot(track, look, short = true) } ?: return@withLock null
            val made = withContext(Dispatchers.Default) {
                draw(r, track, map, clear, look).also { p ->
                    Image.makeFromBitmap(p.asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG, 90)?.bytes?.toNSData()?.writeToFile(file, atomically = true)
                }
            }
            keep(name, made)
            made
        }
    }

    /** The map around the route, clear of the parts that will be covered. [short] leaves off the covered part at the bottom. */
    private suspend fun snapshot(track: List<TrackPoint>, look: MapLook, short: Boolean = false): MKMapSnapshot? {
        val at = track.map { p -> MKMapPointForCoordinate(CLLocationCoordinate2DMake(p.bestLat, p.bestLon)).useContents { x to y } }
        val left = at.minOf { it.first }; val right = at.maxOf { it.first }
        val top = at.minOf { it.second }; val bottom = at.maxOf { it.second }
        // sizes in points, as MapKit counts them
        val w = look.widthPx / look.density.toDouble()
        val h = look.heightPx / look.density.toDouble()
        val insetTop = look.insetTop / look.density.toDouble()
        val insetBottom = look.insetBottom / look.density.toDouble()
        val pad = 16.0
        // bigger pictures have Apple's name in the bottom corner
        val padBottom = if (w > 250) 30.0 else pad
        val freeW = (w - 2 * pad).coerceAtLeast(1.0)
        val freeH = (h - insetTop - insetBottom - pad - padBottom).coerceAtLeast(1.0)
        // map units per point; a very short run still shows a few streets
        val scale = maxOf((right - left) / freeW, (bottom - top) / freeH, MKMapPointsPerMeterAtLatitude(track.first().bestLat) * 1.2)
        val tall = if (short) h - insetBottom else h
        val options = MKMapSnapshotOptions().apply {
            size = CGSizeMake(w, tall)
            mapRect = MKMapRectMake((left + right) / 2 - w / 2 * scale, (top + bottom) / 2 - (insetTop + pad + freeH / 2) * scale, w * scale, tall * scale)
            preferredConfiguration = mutedMap()
            traitCollection = UITraitCollection.traitCollectionWithTraitsFromCollections(
                listOf(
                    UITraitCollection.traitCollectionWithUserInterfaceStyle(UIUserInterfaceStyle.UIUserInterfaceStyleLight),
                    UITraitCollection.traitCollectionWithDisplayScale(look.density.toDouble()),
                ),
            )
        }
        val maker = MKMapSnapshotter(options = options)
        return suspendCancellableCoroutine { c ->
            c.invokeOnCancellation { maker.cancel() }
            maker.startWithCompletionHandler { made, _ -> if (c.isActive) c.resume(made) }
        }
    }

    private fun draw(r: RunRecord, track: List<TrackPoint>, map: MKMapSnapshot, clear: MKMapSnapshot?, look: MapLook): ImageBitmap {
        val out = ImageBitmap(look.widthPx, look.heightPx)
        val c = Canvas(out)
        fun put(m: MKMapSnapshot, height: Int) {
            val p = Image.makeFromEncoded(UIImagePNGRepresentation(m.image)!!.toByteArray()).toComposeImageBitmap()
            c.drawImageRect(p, IntOffset.Zero, IntSize(p.width, p.height), IntOffset.Zero, IntSize(out.width, height), Paint())
        }
        put(map, out.height)
        if (clear != null) put(clear, out.height - look.insetBottom.roundToInt())
        val xs = FloatArray(track.size)
        val ys = FloatArray(track.size)
        track.forEachIndexed { i, p ->
            map.pointForCoordinate(CLLocationCoordinate2DMake(p.bestLat, p.bestLon)).useContents {
                xs[i] = (x * look.density).toFloat(); ys[i] = (y * look.density).toFloat()
            }
        }
        drawRoute(c, r, track, xs, ys, look)
        return out
    }

    actual val CREDIT = "Maps by Apple"
}
