package dev.runplan.wear

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import dev.runplan.core.Buzz
import dev.runplan.core.Coach
import dev.runplan.core.CoachSettings
import dev.runplan.core.Cue
import dev.runplan.core.Day
import dev.runplan.core.RecordEvent
import dev.runplan.core.RecordPhase
import dev.runplan.core.Recorder
import dev.runplan.core.RunState
import dev.runplan.core.TrackPoint
import dev.runplan.core.WatchRun
import dev.runplan.core.WatchSession
import dev.runplan.voice.Speaker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The run the watch is recording, as the screen shows it. */
data class RecordView(
    val phase: RecordPhase,
    val session: WatchSession,
    val state: RunState,
    val countdown: Int = 0,
    /** Location is switched off in the watch's settings. */
    val locationOff: Boolean = false,
    /** The finished run. */
    val run: WatchRun? = null,
)

/** Bridge between [RecordService] and the screen. Null when nothing is being recorded. */
object Recording {
    private val _view = MutableStateFlow<RecordView?>(null)
    val view: StateFlow<RecordView?> = _view.asStateFlow()
    internal fun set(v: RecordView?) { _view.value = v }
    /** The finished run has been seen. */
    fun close() { if (_view.value?.phase == RecordPhase.DONE) _view.value = null }
}

/**
 * Records a run on the watch by itself: the watch's own GPS, the shared [Recorder] and [Coach], a buzz
 * for every change, and the phone's spoken coaching when headphones are connected to the watch.
 *
 * It reads GPS directly rather than through Health Services, which saves up readings while the screen is
 * off: steps that end by distance, and pace alerts, would come late.
 */
class RecordService : LifecycleService() {
    private val store get() = WatchApp.store
    private var rec: Recorder? = null
    private lateinit var speaker: Speaker
    private lateinit var coach: Coach
    private var settings = CoachSettings()
    private var wakeLock: PowerManager.WakeLock? = null
    private var locations: LocationManager? = null
    private var sensors: SensorManager? = null
    private var lastSaveMs = 0L
    private var savedPoints = -1

    /** Air pressure, lightly smoothed, for climb: far steadier than GPS height. */
    private var pressureHpa = Float.NaN
    private val pressure = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val v = e.values.firstOrNull() ?: return
            pressureHpa = if (pressureHpa.isNaN()) v else pressureHpa + 0.3f * (v - pressureHpa)
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val fixes = LocationListener { loc: Location ->
        rec?.fix(
            TrackPoint(
                tMs = loc.elapsedRealtimeNanos / 1_000_000,
                lat = loc.latitude, lon = loc.longitude, alt = loc.altitude, acc = loc.accuracy,
                speed = if (loc.hasSpeed()) loc.speed else Float.NaN,
                speedAcc = if (loc.hasSpeedAccuracy()) loc.speedAccuracyMetersPerSecond else Float.NaN,
                baroAlt = if (pressureHpa.isFinite()) SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, pressureHpa).toDouble() else Double.NaN,
            ),
        )
    }

    override fun onCreate() {
        super.onCreate()
        speaker = Speaker(this)
        coach = Coach({ settings }, { if (headphones()) speaker else null }, ::buzz)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val r = rec
        when (intent?.action) {
            PREPARE -> prepare(intent.getStringExtra(SESSION))
            START -> if (r != null) { coach.handle(r.start()); publish() }
            PAUSE -> if (r?.phase == RecordPhase.RUNNING) { r.pause(); coach.paused(); save(); notifyRun(); publish() }
            RESUME -> if (r?.phase == RecordPhase.PAUSED) { r.resume(); coach.resumed(); notifyRun(); publish() }
            SKIP -> if (r != null) after(r.skip())
            FINISH -> if (r != null) after(r.finish())
            DISCARD -> discard()
            // restarted by the system after being closed mid-run: the run was kept when the app started
            null -> if (r == null) stopSelf(startId)
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun prepare(id: String?) {
        if (rec != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { stopSelf(); return }
        val plan = store.plan.value
        val session = id?.let { i -> plan?.sessions?.firstOrNull { it.id == i } } ?: WatchSession.free(Day.today().epochDay)
        settings = plan?.coach ?: CoachSettings()
        savedPoints = -1
        lastSaveMs = 0
        val r = Recorder(session, { SystemClock.elapsedRealtime() }, { System.currentTimeMillis() })
        rec = r
        ServiceCompat.startForeground(this, NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RunPlan:record").apply { acquire(8 * 60 * 60 * 1000L) }
        sensors = getSystemService(SensorManager::class.java)?.also { sm ->
            sm.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let { sm.registerListener(pressure, it, 1_000_000) }
        }
        locations = getSystemService(LocationManager::class.java).also {
            runCatching { it.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, fixes, Looper.getMainLooper()) }
        }
        publish()
        lifecycleScope.launch {
            var shown = 0L
            while (isActive && rec === r && r.phase != RecordPhase.DONE) {
                val before = r.phase
                val events = r.tick()
                val now = SystemClock.elapsedRealtime()
                if (events.isNotEmpty() || r.phase != before) { after(events); shown = now }
                else if (now - shown >= 1000) { publish(); shown = now }
                if (before == RecordPhase.COUNTDOWN && r.phase == RecordPhase.RUNNING) { notifyRun(); save() }
                if (r.live && now - lastSaveMs >= SAVE_MS) save()
                delay(250)
            }
        }
    }

    /** Speak and buzz what just happened, show it, and wrap up if the run is over. */
    private fun after(events: List<RecordEvent>) {
        coach.handle(events)
        publish()
        if (events.any { it is RecordEvent.Say && it.cue is Cue.Finished }) finished()
    }

    private fun finished() {
        val run = rec?.run() ?: return
        // outlives this service: the run is saved and handed over even as it shuts down
        WatchApp.scope.launch {
            store.finish(run)
            PhoneLink.sync(applicationContext, store)
        }
        stopEverything()
    }

    private fun discard() {
        val r = rec
        if (r == null) { stopSelf(); return }
        if (r.phase == RecordPhase.DONE) return
        rec = null
        Recording.set(null)
        WatchApp.scope.launch { store.discard() }
        stopEverything()
    }

    /** Save the run so far, so a flat battery or a crash loses at most a few seconds. */
    private fun save() {
        val r = rec ?: return
        if (!r.live) return
        lastSaveMs = SystemClock.elapsedRealtime()
        val first = savedPoints < 0
        val from = savedPoints.coerceAtLeast(0)
        val added = r.points.subList(from, r.points.size).toList()
        savedPoints = r.points.size
        val run = r.run(withTrack = false)
        WatchApp.scope.launch { store.saveProgress(run, added, first) }
    }

    private fun publish() {
        val r = rec ?: return
        Recording.set(
            RecordView(
                r.phase, r.session, r.state(), r.countdown,
                locationOff = r.phase == RecordPhase.READY && locations?.isProviderEnabled(LocationManager.GPS_PROVIDER) == false,
                run = if (r.phase == RecordPhase.DONE) r.run(withTrack = false) else null,
            ),
        )
    }

    private fun stopEverything() {
        runCatching { locations?.removeUpdates(fixes) }
        runCatching { sensors?.unregisterListener(pressure) }
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        // stopped by the system mid-run: save it as it stands
        rec?.let { if (it.live) { it.finish(); publish(); finished() } }
        speaker.shutdownWhenQuiet()
        super.onDestroy()
    }

    // ---- feedback -------------------------------------------------------------------------

    /** Speak only into headphones: nobody wants their wrist talking out loud on a run. */
    private fun headphones(): Boolean = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONES }

    private fun buzz(b: Buzz) {
        val pattern = when (b) {
            Buzz.COUNT -> longArrayOf(0, 60)
            Buzz.NEARLY -> longArrayOf(0, 60, 80, 60)
            Buzz.STEP -> longArrayOf(0, 180, 100, 180, 100, 180)
            Buzz.SPEED_UP -> longArrayOf(0, 90, 90, 90, 90, 90, 90, 90)
            Buzz.EASE_OFF -> longArrayOf(0, 500)
            Buzz.DONE -> longArrayOf(0, 700)
        }
        // as an alarm, so it is felt even with notifications silenced
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        @Suppress("DEPRECATION")
        runCatching { getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(pattern, -1), attrs) }
    }

    /** Keeps the recording going, and puts an icon on the watch face that leads back to it. */
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val r = rec
        val builder = NotificationCompat.Builder(this, WatchApp.CHANNEL_RUN)
            .setSmallIcon(R.drawable.ic_run)
            .setContentTitle(r?.session?.title ?: "Run")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        val status = Status.Builder().apply {
            if (r == null || !r.live) addTemplate("Ready to run")
            else {
                addTemplate("#time#")
                val now = SystemClock.elapsedRealtime()
                val active = (r.state().elapsedSec * 1000).toLong()
                addPart("time", if (r.phase == RecordPhase.PAUSED) Status.StopwatchPart(now - active, now) else Status.StopwatchPart(now - active))
            }
        }.build()
        OngoingActivity.Builder(applicationContext, NOTIFICATION, builder)
            .setStaticIcon(R.drawable.ic_run).setTouchIntent(open).setStatus(status).build().apply(applicationContext)
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    private fun notifyRun() {
        runCatching { androidx.core.app.NotificationManagerCompat.from(this).notify(NOTIFICATION, notification()) }
    }

    companion object {
        private const val NOTIFICATION = 7
        private const val SAVE_MS = 15_000L
        const val PREPARE = "prepare"
        const val START = "start"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val SKIP = "skip"
        const val FINISH = "finish"
        const val DISCARD = "discard"
        private const val SESSION = "session"

        private val HEADPHONES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
        )

        /** [session] is a plan session's id, or null for a free run (only read by [PREPARE]). */
        fun send(ctx: Context, action: String, session: String? = null) {
            val i = Intent(ctx, RecordService::class.java).setAction(action)
            session?.let { i.putExtra(SESSION, it) }
            if (action == PREPARE) ContextCompat.startForegroundService(ctx, i) else ctx.startService(i)
        }
    }
}
