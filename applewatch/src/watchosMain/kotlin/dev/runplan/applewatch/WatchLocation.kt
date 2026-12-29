@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.applewatch

import dev.runplan.core.TrackPoint
import dev.runplan.core.steadyClockMs
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreLocation.CLAccuracyAuthorization
import platform.CoreLocation.CLActivityTypeFitness
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLDistanceFilterNone
import platform.CoreLocation.kCLLocationAccuracyBest
import platform.Foundation.NSError
import platform.Foundation.timeIntervalSinceNow
import platform.darwin.NSObject

/** The watch's own GPS (or the iPhone's while it is close by: Apple picks). It goes on with the wrist down while a run is recording. */
internal class WatchLocation(private val onFix: (TrackPoint) -> Unit) : NSObject(), CLLocationManagerDelegateProtocol {
    private val manager = CLLocationManager()
    private var waiting: ((Boolean) -> Unit)? = null

    init {
        manager.delegate = this
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = kCLDistanceFilterNone
        manager.activityType = CLActivityTypeFitness
    }

    /** Asks for location the first time, then answers: true for the exact location, false for none or only a rough one. */
    fun ask(answer: (Boolean) -> Unit) {
        waiting = answer
        if (manager.authorizationStatus == kCLAuthorizationStatusNotDetermined) manager.requestWhenInUseAuthorization() else settle()
    }

    private fun settle() {
        val answer = waiting ?: return
        val status = manager.authorizationStatus
        if (status == kCLAuthorizationStatusNotDetermined) return   // still being asked
        waiting = null
        fun exact() = manager.accuracyAuthorization == CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy
        when {
            status != kCLAuthorizationStatusAuthorizedWhenInUse && status != kCLAuthorizationStatusAuthorizedAlways -> answer(false)
            exact() -> answer(true)
            else -> manager.requestTemporaryFullAccuracyAuthorizationWithPurposeKey("Run") { answer(exact()) }
        }
    }

    fun start() {
        manager.allowsBackgroundLocationUpdates = true
        manager.startUpdatingLocation()
    }

    fun stop() {
        manager.stopUpdatingLocation()
        manager.allowsBackgroundLocationUpdates = false
    }

    override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) = settle()

    override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
        for (l in didUpdateLocations) (l as? CLLocation)?.let { point(it) }?.let(onFix)
    }

    override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {}   // it keeps trying by itself

    /** Null for a reading that can't be used: no position, or an old one the watch had kept. As on the iPhone. */
    private fun point(l: CLLocation): TrackPoint? {
        val ageMs = (-l.timestamp.timeIntervalSinceNow * 1000).toLong()
        if (l.horizontalAccuracy < 0 || ageMs > 10_000) return null
        return l.coordinate.useContents {
            TrackPoint(
                tMs = steadyClockMs() - ageMs.coerceAtLeast(0),
                lat = latitude,
                lon = longitude,
                // the watch blends its barometer into this, so there is no separate barometer reading
                alt = l.altitude,
                acc = l.horizontalAccuracy.toFloat(),
                speed = if (l.speed >= 0) l.speed.toFloat() else Float.NaN,
                speedAcc = if (l.speedAccuracy >= 0) l.speedAccuracy.toFloat() else Float.NaN,
            )
        }
    }
}
