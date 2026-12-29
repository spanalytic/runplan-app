package dev.runplan.app.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.runplan.app.RunPlan
import dev.runplan.app.run.RunPhase
import dev.runplan.app.run.RunSession
import dev.runplan.app.ui.ChosenFile
import dev.runplan.app.ui.rememberFileChooser
import dev.runplan.app.ui.rememberFileSaver
import dev.runplan.core.BackupException
import dev.runplan.core.BackupFile
import dev.runplan.core.Day
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Asks where to save a backup of the plan and runs, then saves it. The same file works on Android and iPhone. */
@Composable
fun rememberBackupSaver(): () -> Unit {
    val save = rememberFileSaver()
    return {
        var n = 0
        save(BackupFile.fileName(Day.today().toString()), { line -> n = RunPlan.store.writeBackup(line) }) { ok ->
            RunPlan.phone.say(if (ok) "Backup saved: your plan and ${runs(n)}." else "Couldn't save the backup. Try saving it somewhere else.")
        }
    }
}

/**
 * Asks for a backup file and brings it in. If there is already a plan here, it asks first, as the
 * backup's plan takes its place. [onRestored] is called once it's all in.
 */
@Composable
fun rememberBackupRestorer(onRestored: () -> Unit = {}): () -> Unit {
    var chosen by remember { mutableStateOf<ChosenFile?>(null) }

    fun restore(file: ChosenFile) {
        RunPlan.scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    var n = 0
                    file.read { n = RunPlan.store.readBackup(it) }
                    runCatching { RunPlan.store.backfillAnalytics() }
                    n
                }
            }
            RunPlan.phone.say(
                result.fold(
                    { n -> if (n == 0) "Backup restored: your plan. No new runs in it." else "Backup restored: your plan and ${runs(n)}." },
                    { e -> (e as? BackupException)?.message ?: "Couldn't read that file." },
                ),
            )
            if (result.isSuccess) onRestored()
        }
    }

    val pick = rememberFileChooser { if (RunPlan.store.state.value.profile == null) restore(it) else chosen = it }
    chosen?.let { file ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text("Restore this backup?") },
            text = { Text("The plan and settings in the backup will replace the ones here. Its runs are added, and the runs already here stay.") },
            confirmButton = { TextButton(onClick = { chosen = null; restore(file) }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { chosen = null }) { Text("Cancel") } },
        )
    }
    return {
        if (RunSession.view.value.phase in setOf(RunPhase.READY, RunPhase.RUNNING, RunPhase.PAUSED)) RunPlan.phone.say("Finish your run first.")
        else pick()
    }
}

private fun runs(n: Int) = if (n == 1) "1 run" else "$n runs"
