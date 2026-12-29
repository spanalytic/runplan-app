package dev.runplan.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.runplan.app.RunPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Saving(val write: ((String) -> Unit) -> Unit, val done: (Boolean) -> Unit)

@Composable
actual fun rememberFileSaver(): (name: String, write: (line: (String) -> Unit) -> Unit, done: (Boolean) -> Unit) -> Unit {
    val ctx = LocalContext.current.applicationContext
    var saving by remember { mutableStateOf<Saving?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val s = saving
        saving = null
        if (uri != null && s != null) RunPlan.scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: error("no file")
                    out.bufferedWriter().use { w -> s.write { w.write(it); w.write("\n") } }
                }.isSuccess
            }
            s.done(ok)
        }
    }
    return { name, write, done -> saving = Saving(write, done); pick.launch(name) }
}

@Composable
actual fun rememberFileChooser(chosen: (ChosenFile) -> Unit): () -> Unit {
    val ctx = LocalContext.current.applicationContext
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) chosen { use ->
            val input = ctx.contentResolver.openInputStream(uri) ?: error("no file")
            input.bufferedReader().use { use(it.lineSequence()) }
        }
    }
    // any file: phones don't know the backup's type, and some hide files of a type they don't know
    return { pick.launch(arrayOf("*/*")) }
}
