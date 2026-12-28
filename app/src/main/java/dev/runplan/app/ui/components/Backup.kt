package dev.runplan.app.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.runplan.app.RunPlanApp
import dev.runplan.app.run.RunPhase
import dev.runplan.app.run.RunSession
import dev.runplan.core.BackupException
import dev.runplan.core.BackupFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Any file: phones don't know the backup's type, and some hide files of a type they don't know. */
private const val ANY = "*/*"

/** Asks where to save a backup of the plan and runs, then saves it. */
@Composable
fun rememberBackupSaver(): () -> Unit {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) RunPlanApp.scope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: error("no file")
                    out.bufferedWriter().use { w -> RunPlanApp.store.writeBackup { w.write(it); w.write("\n") } }
                }.fold({ n -> "Backup saved: your plan and ${runs(n)}." }, { "Couldn't save the backup. Try saving it somewhere else." })
            }
            Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
        }
    }
    return { pick.launch(BackupFile.fileName(LocalDate.now().toString())) }
}

/**
 * Asks for a backup file and brings it in. If there is already a plan here, it asks first, as the
 * backup's plan takes its place. [onRestored] is called once it's all in.
 */
@Composable
fun rememberBackupRestorer(onRestored: () -> Unit = {}): () -> Unit {
    val ctx = LocalContext.current
    var chosen by remember { mutableStateOf<Uri?>(null) }

    fun restore(uri: Uri) {
        RunPlanApp.scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val input = ctx.contentResolver.openInputStream(uri) ?: error("no file")
                    val n = input.bufferedReader().use { RunPlanApp.store.readBackup(it.lineSequence()) }
                    runCatching { RunPlanApp.store.backfillAnalytics() }
                    n
                }
            }
            val message = result.fold(
                { n -> "Backup restored: your plan and ${runs(n)}." },
                { e -> (e as? BackupException)?.message ?: "Couldn't read that file." },
            )
            Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
            if (result.isSuccess) onRestored()
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { if (RunPlanApp.store.state.value.profile == null) restore(uri) else chosen = uri }
    }
    chosen?.let { uri ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text("Restore this backup?") },
            text = { Text("The plan and settings in the backup will replace the ones here. Its runs are added, and the runs already here stay.") },
            confirmButton = { TextButton(onClick = { chosen = null; restore(uri) }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { chosen = null }) { Text("Cancel") } },
        )
    }
    return {
        if (RunSession.view.value.phase in setOf(RunPhase.READY, RunPhase.RUNNING, RunPhase.PAUSED)) {
            Toast.makeText(ctx, "Finish your run first.", Toast.LENGTH_LONG).show()
        } else {
            pick.launch(arrayOf(ANY))
        }
    }
}

private fun runs(n: Int) = if (n == 1) "1 run" else "$n runs"
