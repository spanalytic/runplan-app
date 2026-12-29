@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.applewatch

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSLog
import platform.HealthKit.HKHealthStore
import platform.HealthKit.HKLiveWorkoutBuilder
import platform.HealthKit.HKLiveWorkoutDataSource
import platform.HealthKit.HKObjectType
import platform.HealthKit.HKQuantityType
import platform.HealthKit.HKQuantityTypeIdentifierActiveEnergyBurned
import platform.HealthKit.HKQuantityTypeIdentifierDistanceWalkingRunning
import platform.HealthKit.HKWorkoutActivityTypeRunning
import platform.HealthKit.HKWorkoutConfiguration
import platform.HealthKit.HKWorkoutSession
import platform.HealthKit.HKWorkoutSessionLocationTypeOutdoor
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Tells the watch a workout is under way. That keeps the app running with the wrist down, brings it
 * back when the wrist is raised, and counts the run towards the Activity rings. RunPlan reads nothing
 * from Health, so no heart rate either. If any of it is refused the run is still recorded: the
 * location updates keep the app going by themselves.
 */
internal class WatchWorkout {
    private val health = HKHealthStore()
    private var session: HKWorkoutSession? = null
    private var builder: HKLiveWorkoutBuilder? = null

    /** Asks to save workouts the first time; [then] runs on the main thread whatever the answer. */
    fun ask(then: () -> Unit) {
        if (!HKHealthStore.isHealthDataAvailable()) { then(); return }
        val save = setOfNotNull(
            HKObjectType.workoutType(),
            HKQuantityType.quantityTypeForIdentifier(HKQuantityTypeIdentifierActiveEnergyBurned),
            HKQuantityType.quantityTypeForIdentifier(HKQuantityTypeIdentifierDistanceWalkingRunning),
        )
        health.requestAuthorizationToShareTypes(save, readTypes = null) { _, _ -> dispatch_async(dispatch_get_main_queue()) { then() } }
    }

    fun start() {
        val outdoors = HKWorkoutConfiguration().apply {
            activityType = HKWorkoutActivityTypeRunning
            locationType = HKWorkoutSessionLocationTypeOutdoor
        }
        val s = runCatching { HKWorkoutSession(healthStore = health, configuration = outdoors, error = null) }.getOrNull() ?: return
        val b = s.associatedWorkoutBuilder()
        b.dataSource = HKLiveWorkoutDataSource(healthStore = health, workoutConfiguration = outdoors)
        val now = NSDate()
        s.startActivityWithDate(now)
        b.beginCollectionWithStartDate(now) { _: Boolean, _: NSError? -> }
        session = s
        builder = b
    }

    fun pause() { session?.pause() }
    fun resume() { session?.resume() }

    /** The run is over. The app is kept going until [end], so the voice can finish. */
    fun stop(save: Boolean) {
        val now = NSDate()
        session?.stopActivityWithDate(now)
        val b = builder ?: return
        builder = null
        b.endCollectionWithEndDate(now) { _: Boolean, _: NSError? ->
            if (save) b.finishWorkoutWithCompletion { workout, error -> NSLog("RunPlan workout: saved ${workout != null}, error ${error?.code}") } else b.discardWorkout()
        }
    }

    fun end() {
        session?.end()
        session = null
    }
}
