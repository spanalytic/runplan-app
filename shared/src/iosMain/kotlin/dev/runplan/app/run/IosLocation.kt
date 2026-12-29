@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.app.run

import dev.runplan.core.TrackPoint
import dev.runplan.core.steadyClockMs
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreLocation.CLAccuracyAuthorization
import platform.CoreLocation.CLActivityTypeFitness
import platform.CoreLocation.CLAuthorizationStatus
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

enum class LocationAnswer { YES, NO, ONLY_ROUGH }

/** The iPhone's GPS, which goes on in the background and with the screen locked while a run is recording. */
internal class IosLocation(private val onFix: (TrackPoint) -> Unit) : NSObject(), CLLocationManagerDelegateProtocol {
    private val manager = CLLocationManager()
    private var waiting: ((LocationAnswer) -> Unit)? = null

    init {
        manager.delegate = this
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = kCLDistanceFilterNone
        manager.activityType = CLActivityTypeFitness
        // standing still at a crossing must not end the recording
        manager.pausesLocationUpdatesAutomatically = false
    }

    /** Asks for location the first time (and for the exact one if only a rough one was allowed), then answers. */
    fun ask(answer: (LocationAnswer) -> Unit) {
        waiting = answer
        if (manager.authorizationStatus == kCLAuthorizationStatusNotDetermined) manager.requestWhenInUseAuthorization() else settle(manager.authorizationStatus)
    }

    private fun settle(status: CLAuthorizationStatus) {
        val answer = waiting ?: return
        if (status == kCLAuthorizationStatusNotDetermined) return   // still being asked
        waiting = null
        fun exact() = manager.accuracyAuthorization == CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy
        when {
            status != kCLAuthorizationStatusAuthorizedWhenInUse && status != kCLAuthorizationStatusAuthorizedAlways -> answer(LocationAnswer.NO)
            exact() -> answer(LocationAnswer.YES)
            else -> manager.requestTemporaryFullAccuracyAuthorizationWithPurposeKey("Run") { answer(if (exact()) LocationAnswer.YES else LocationAnswer.ONLY_ROUGH) }
        }
    }

    fun start() {
        manager.allowsBackgroundLocationUpdates = true
        manager.showsBackgroundLocationIndicator = true
        manager.startUpdatingLocation()
    }

    fun stop() {
        manager.stopUpdatingLocation()
        manager.allowsBackgroundLocationUpdates = false
    }

    override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) = settle(manager.authorizationStatus)

    override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
        for (l in didUpdateLocations) (l as? CLLocation)?.let { point(it) }?.let(onFix)
    }

    override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {}   // it keeps trying by itself

    /** Null for a reading that can't be used: no position, or an old one the phone had kept. */
    private fun point(l: CLLocation): TrackPoint? {
        val ageMs = (-l.timestamp.timeIntervalSinceNow * 1000).toLong()
        if (l.horizontalAccuracy < 0 || ageMs > 10_000) return null
        return l.coordinate.useContents {
            TrackPoint(
                tMs = steadyClockMs() - ageMs.coerceAtLeast(0),
                lat = latitude,
                lon = longitude,
                // the iPhone blends its barometer into this, so there is no separate barometer reading
                alt = l.altitude,
                acc = l.horizontalAccuracy.toFloat(),
                // from the GPS signal itself, as on Android; negative when there is none
                speed = if (l.speed >= 0) l.speed.toFloat() else Float.NaN,
                speedAcc = if (l.speedAccuracy >= 0) l.speedAccuracy.toFloat() else Float.NaN,
            )
        }
    }
}
