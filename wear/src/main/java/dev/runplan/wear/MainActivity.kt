package dev.runplan.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.wear.ambient.AmbientLifecycleObserver
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import dev.runplan.core.Day
import dev.runplan.core.PaceStatus
import dev.runplan.core.RecordPhase
import dev.runplan.core.RunState
import dev.runplan.core.WearPaths
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * The watch app. It records runs itself ([RecordService]), and while the phone is recording one it
 * shows that instead: [RunState] arrives once a second, and pause/next/start go back to the phone.
 */
class MainActivity : ComponentActivity() {
    private val state = mutableStateOf(RunState.IDLE)
    private val lastMessageMs = mutableLongStateOf(0L)
    private val today = mutableLongStateOf(Day.today().epochDay)
    private val ambient = mutableStateOf(false)
    private val location = mutableStateOf(AskLocation.NO)
    private var lastStatus = PaceStatus.NONE
    private var lastStep = -1
    private var lastFinished = false
    private var lastLabel = ""
    private var lastBuzzMs = 0L
    /** The session to get ready once location is allowed. */
    private var pending: String? = null

    private val recording get() = Recording.view.value.let { it != null && it.phase != RecordPhase.DONE }

    private val messages = MessageClient.OnMessageReceivedListener { ev ->
        if (ev.path != WearPaths.STATE) return@OnMessageReceivedListener
        val s = RunState.decode(ev.data) ?: return@OnMessageReceivedListener
        runOnUiThread { onState(s) }
    }

    private val changes = DataClient.OnDataChangedListener { events ->
        val plan = events.any { it.dataItem.uri.path == WearPaths.PLAN }
        if (plan) lifecycleScope.launch { PhoneLink.sync(applicationContext, WatchApp.store) }
    }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            location.value = AskLocation.NO
            RecordService.send(this, RecordService.PREPARE, pending)
        } else location.value = AskLocation.REFUSED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(
            AmbientLifecycleObserver(this, object : AmbientLifecycleObserver.AmbientLifecycleCallback {
                override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
                    // a run stays on the dimmed screen; anything else gives way to the watch face
                    if (recording) ambient.value = true else moveTaskToBack(true)
                }
                override fun onExitAmbient() { ambient.value = false }
            }),
        )
        setContent {
            val record by Recording.view.collectAsStateWithLifecycle()
            val plan by WatchApp.store.plan.collectAsStateWithLifecycle()
            val waiting by WatchApp.store.waiting.collectAsStateWithLifecycle()
            WearRoot(
                record = record, plan = plan, waiting = waiting, today = today.longValue, ambient = ambient.value,
                mirror = state.value, lastMessageMs = lastMessageMs.longValue, location = location.value,
                actions = WatchActions(
                    prepare = ::prepare,
                    record = { RecordService.send(this, it) },
                    phone = ::send,
                    closeMirror = { state.value = RunState.IDLE; lastMessageMs.longValue = 0L },
                    closeRun = { Recording.close() },
                    askLocation = ::askLocation,
                    openSettings = ::openSettings,
                    closeLocation = { location.value = AskLocation.NO },
                    leave = { finish() },
                ),
            )
        }
    }

    private fun prepare(id: String?) {
        fun ok(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
        if (ok(Manifest.permission.ACCESS_FINE_LOCATION)) { RecordService.send(this, RecordService.PREPARE, id); return }
        // Google Play's rule: say what location is for before Android asks
        pending = id
        location.value = AskLocation.EXPLAIN
    }

    private fun askLocation() {
        permissions.launch(
            listOfNotNull(
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= 33 },
            ).toTypedArray(),
        )
    }

    /** Android stops asking after two refusals, so the way back is its settings page for the app. */
    private fun openSettings() {
        location.value = AskLocation.NO
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    }

    override fun onResume() {
        super.onResume()
        today.longValue = Day.today().epochDay
        runCatching { Wearable.getMessageClient(this).addListener(messages) }
        runCatching { Wearable.getDataClient(this).addListener(changes, Uri.parse("wear://*${WearPaths.PLAN}"), DataClient.FILTER_LITERAL) }
        lifecycleScope.launch {
            PhoneLink.sync(applicationContext, WatchApp.store)
            PhoneLink.hello(applicationContext)
        }
    }

    override fun onPause() {
        runCatching { Wearable.getMessageClient(this).removeListener(messages) }
        runCatching { Wearable.getDataClient(this).removeListener(changes) }
        super.onPause()
    }

    // ---- a run recorded on the phone --------------------------------------------------------

    private fun onState(s: RunState) {
        // the watch is recording a run of its own: that comes first
        if (recording) return
        state.value = s
        lastMessageMs.longValue = SystemClock.elapsedRealtime()
        val counting = s.stepLabel.startsWith("Starting in ")
        val running = s.stepCount > 0 && !s.finished && !s.paused && s.stepLabel != "Ready" && s.stepLabel != "Finding GPS" && !counting
        if (counting && s.stepLabel != lastLabel) buzz(longArrayOf(0, 60))   // tick each second of the start countdown
        lastLabel = s.stepLabel

        // keep the display on only while a run is live
        if (s.stepCount > 0 && !s.finished) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (running && lastStep != -1 && s.stepIndex != lastStep) buzz(longArrayOf(0, 180, 100, 180, 100, 180))
        if (s.finished && !lastFinished) buzz(longArrayOf(0, 600))
        val now = SystemClock.elapsedRealtime()
        if (running && s.status != lastStatus && now - lastBuzzMs > 10_000) {
            when (s.status) {
                PaceStatus.SLOW -> { buzz(longArrayOf(0, 90, 90, 90)); lastBuzzMs = now }   // two taps: speed up
                PaceStatus.FAST -> { buzz(longArrayOf(0, 400)); lastBuzzMs = now }          // one long: ease off
                else -> {}
            }
        }
        lastStep = s.stepIndex
        lastStatus = s.status
        lastFinished = s.finished
    }

    private fun buzz(pattern: LongArray) {
        runCatching { getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(pattern, -1)) }
    }

    private fun send(cmd: String) {
        lifecycleScope.launch {
            runCatching {
                val nodes = Wearable.getNodeClient(this@MainActivity).connectedNodes.await()
                nodes.forEach { Wearable.getMessageClient(this@MainActivity).sendMessage(it.id, WearPaths.COMMAND, cmd.toByteArray()).await() }
            }
        }
        buzz(longArrayOf(0, 40))
    }
}
