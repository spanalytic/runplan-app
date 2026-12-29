@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.UIKitView
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.Paces
import dev.runplan.core.RouteLine
import dev.runplan.core.TrackPoint
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGContextAddLineToPoint
import platform.CoreGraphics.CGContextBeginPath
import platform.CoreGraphics.CGContextClosePath
import platform.CoreGraphics.CGContextFillEllipseInRect
import platform.CoreGraphics.CGContextFillPath
import platform.CoreGraphics.CGContextMoveToPoint
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextSetLineCap
import platform.CoreGraphics.CGContextSetLineJoin
import platform.CoreGraphics.CGContextSetLineWidth
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextSetRGBStrokeColor
import platform.CoreGraphics.CGContextStrokePath
import platform.CoreGraphics.CGLineCap
import platform.CoreGraphics.CGLineJoin
import platform.CoreGraphics.CGRectMake
import platform.CoreLocation.CLLocationCoordinate2D
import platform.CoreLocation.CLLocationCoordinate2DMake
import platform.MapKit.MKCoordinateForMapPoint
import platform.MapKit.MKMapPointForCoordinate
import platform.MapKit.MKMapPointMake
import platform.MapKit.MKMapRect
import platform.MapKit.MKMapRectMake
import platform.MapKit.MKMapView
import platform.MapKit.MKMapViewDelegateProtocol
import platform.MapKit.MKOverlayLevelAboveLabels
import platform.MapKit.MKOverlayProtocol
import platform.MapKit.MKOverlayRenderer
import platform.MapKit.MKZoomScale
import platform.MapKit.addOverlay
import platform.MapKit.overlays
import platform.MapKit.removeOverlays
import platform.UIKit.UIEdgeInsetsMake
import platform.UIKit.UIUserInterfaceStyle
import platform.darwin.NSObject

/** The route in the map's own units, counted from its top left corner so that small numbers stay exact. */
private class RouteOverlay(points: List<TrackPoint>, val colours: List<Color>) : NSObject(), MKOverlayProtocol {
    private val at = points.map { p -> MKMapPointForCoordinate(CLLocationCoordinate2DMake(p.bestLat, p.bestLon)).useContents { x to y } }
    private val left = at.minOf { it.first }
    private val top = at.minOf { it.second }
    private val width = at.maxOf { it.first } - left
    private val height = at.maxOf { it.second } - top
    val xs = DoubleArray(at.size) { at[it].first - left }
    val ys = DoubleArray(at.size) { at[it].second - top }
    /** Room around the route: its line, dots and arrows stick out, and by more the further out you zoom. */
    val margin = maxOf(width, height) * 0.5 + 1000
    val around: CValue<MKMapRect> get() = MKMapRectMake(left, top, width, height)

    override fun boundingMapRect(): CValue<MKMapRect> = MKMapRectMake(left - margin, top - margin, width + 2 * margin, height + 2 * margin)
    override fun coordinate(): CValue<CLLocationCoordinate2D> = MKCoordinateForMapPoint(MKMapPointMake(left + width / 2, top + height / 2))
}

/**
 * Draws the route as on Android: a thin line coloured by pace zone, each pass shifted a little to the
 * right of its direction of travel (so an out-and-back shows both ways side by side), with small
 * arrowheads showing the direction. Worked out for the zoom it is drawn at.
 */
private class RouteRenderer(private val route: RouteOverlay) : MKOverlayRenderer(overlay = route) {
    override fun drawMapRect(mapRect: CValue<MKMapRect>, zoomScale: MKZoomScale, inContext: CGContextRef?) {
        val c = inContext ?: return
        val n = route.xs.size
        // in screen points, which is what widths and gaps are given in; the map is drawn in its own units
        val xs = FloatArray(n) { (route.xs[it] * zoomScale).toFloat() }
        val ys = FloatArray(n) { (route.ys[it] * zoomScale).toFloat() }
        val (ox, oy) = RouteLine.offset(xs, ys, 1.75f, 10f)
        fun un(v: Float) = v / zoomScale + route.margin
        CGContextSetLineWidth(c, 3 / zoomScale)
        CGContextSetLineCap(c, CGLineCap.kCGLineCapRound)
        CGContextSetLineJoin(c, CGLineJoin.kCGLineJoinRound)
        var i = 0
        while (i < n - 1) {
            val colour = route.colours[i + 1]
            CGContextBeginPath(c)
            CGContextMoveToPoint(c, un(ox[i]), un(oy[i]))
            while (i < n - 1 && route.colours[i + 1] == colour) { i++; CGContextAddLineToPoint(c, un(ox[i]), un(oy[i])) }
            CGContextSetRGBStrokeColor(c, colour.red.toDouble(), colour.green.toDouble(), colour.blue.toDouble(), 1.0)
            CGContextStrokePath(c)
        }
        fun fill(colour: Color) = CGContextSetRGBFillColor(c, colour.red.toDouble(), colour.green.toDouble(), colour.blue.toDouble(), 1.0)
        val len = 5f
        val half = 3.5f
        for (a in RouteLine.arrows(ox, oy, 80f, 10f)) {
            CGContextBeginPath(c)
            CGContextMoveToPoint(c, un(a.x + a.dx * len), un(a.y + a.dy * len))
            CGContextAddLineToPoint(c, un(a.x - a.dy * half), un(a.y + a.dx * half))
            CGContextAddLineToPoint(c, un(a.x + a.dy * half), un(a.y - a.dx * half))
            CGContextClosePath(c)
            fill(route.colours[a.index])
            CGContextFillPath(c)
        }
        fun dot(x: Float, y: Float, colour: Color) = listOf(8f to Color.White, 5.5f to colour).forEach { (r, k) ->
            fill(k)
            CGContextFillEllipseInRect(c, CGRectMake(un(x - r), un(y - r), 2 * r / zoomScale, 2 * r / zoomScale))
        }
        dot(ox.first(), oy.first(), Palette.Good)
        dot(ox.last(), oy.last(), Palette.Ink)
    }
}

private class RouteDrawer : NSObject(), MKMapViewDelegateProtocol {
    override fun mapView(mapView: MKMapView, rendererForOverlay: MKOverlayProtocol): MKOverlayRenderer =
        (rendererForOverlay as? RouteOverlay)?.let { RouteRenderer(it) } ?: MKOverlayRenderer(overlay = rendererForOverlay)
}

/** Interactive map of a run on Apple Maps. */
@Composable
actual fun RouteMap(points: List<TrackPoint>, paces: Paces?, modifier: Modifier, height: Dp, covered: Dp) {
    // kept here: the map itself only holds it weakly
    val drawer = remember { RouteDrawer() }
    val route = remember(points, paces) { downsample(points, 1500).takeIf { it.size >= 2 }?.let { RouteOverlay(it, paceColours(it, paces)) } }
    UIKitView(
        factory = {
            MKMapView().apply {
                overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleLight
                preferredConfiguration = mutedMap()
                delegate = drawer
                pitchEnabled = false
                rotateEnabled = false
                insetsLayoutMarginsFromSafeArea = false
            }
        },
        modifier = modifier.fillMaxWidth().height(height),
        update = { m ->
            val bottom = covered.value.toDouble()
            val moved = m.layoutMargins.useContents { this.bottom } != bottom + 8
            if (moved) m.layoutMargins = UIEdgeInsetsMake(8.0, 8.0, bottom + 8, 8.0)   // Apple's name and the route keep inside these
            if (route == null || (!moved && m.overlays.firstOrNull() === route)) return@UIKitView
            m.removeOverlays(m.overlays)
            m.addOverlay(route, MKOverlayLevelAboveLabels)
            m.setVisibleMapRect(route.around, UIEdgeInsetsMake(40.0, 40.0, 40.0, 40.0), animated = false)
        },
    )
}
