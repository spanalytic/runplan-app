package dev.runplan.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.core.content.FileProvider
import dev.runplan.app.data.ExportFile
import dev.runplan.app.data.Strava
import dev.runplan.app.run.RunService
import dev.runplan.app.ui.home.AppUpdate
import dev.runplan.app.ui.PrivacyPolicy
import dev.runplan.app.ui.ReportProblem
import dev.runplan.app.ui.Watch
import dev.runplan.app.ui.WidgetGallery
import java.io.File

/** Android's side of the shared screens. */
class AndroidPhone(private val ctx: Context) : Phone {

    override fun control(action: RunAction) = RunService.send(
        ctx,
        when (action) {
            RunAction.START -> RunService.ACTION_START
            RunAction.PAUSE -> RunService.ACTION_PAUSE
            RunAction.RESUME -> RunService.ACTION_RESUME
            RunAction.SKIP -> RunService.ACTION_SKIP
            RunAction.FINISH -> RunService.ACTION_FINISH
            RunAction.DISCARD -> RunService.ACTION_DISCARD
        },
    )

    override fun say(message: String) = Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()

    override fun share(files: List<ExportFile>, title: String) {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val uris = files.map { f ->
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(dir, f.name).apply { writeText(f.text) })
        }
        val send = if (files.size == 1) Intent(Intent.ACTION_SEND).setType(files.single().mime).putExtra(Intent.EXTRA_STREAM, uris.single())
            else Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Saves the file to Downloads and opens Strava's uploader in the browser. */
    override fun sendToStrava(file: ExportFile): String {
        val bytes = file.text.toByteArray()
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, file.mime)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Couldn't save to Downloads.")
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Couldn't save to Downloads.")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            // Android 8-9: app-specific Downloads folder, visible in the file picker under the app's folder
            val dir = ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
            File(dir, file.name).writeBytes(bytes)
        }
        openUploader()
        return "Saved ${file.name} to Downloads. On the Strava page, choose it as the file to upload. If you see Strava's mobile page instead, switch your browser to Desktop site."
    }

    /** Opens the uploader in a browser, not the Strava app (the app can't import files). */
    private fun openUploader() {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(Strava.UPLOAD_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val browser = ctx.packageManager
            .resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it != "android" && it != "com.strava" }
        if (browser != null) view.setPackage(browser)
        runCatching { ctx.startActivity(view) }.onFailure { ctx.startActivity(view.setPackage(null)) }
    }

    override val stravaHelp = "Open a run and tap Upload to Strava. RunPlan saves it to Downloads as a TCX, with each step as a lap, " +
        "and opens Strava's uploader: choose the file there. No Strava subscription needed."

    override val hasWatch = true

    @Composable override fun WidgetSettings() = WidgetGallery()

    @Composable override fun WatchSettings() = Watch()

    @Composable override fun AppSettings() {
        AppUpdate()
        ReportProblem()
        PrivacyPolicy()
    }
}
