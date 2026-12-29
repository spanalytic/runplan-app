@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.app.ui

import androidx.compose.runtime.Composable
import dev.runplan.app.RunPlan
import dev.runplan.app.data.toByteArray
import dev.runplan.app.data.toNSData
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToFile
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject

/** The iPhone's Files page, for saving to or choosing from. */
private object FilesPage {
    /** Kept here while it's open: the page only holds it weakly. */
    private var answer: Answer? = null

    private class Answer(val picked: (NSURL) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
            answer = null
            (didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.let(picked)
        }
        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) { answer = null }
    }

    fun open(page: UIDocumentPickerViewController, picked: (NSURL) -> Unit) {
        answer = Answer(picked).also { page.delegate = it }
        Alerts.top()?.presentViewController(page, animated = true, completion = null)
    }
}

/** Written first, then moved to where they choose: the iPhone does it that way round. */
@Composable
actual fun rememberFileSaver(): (name: String, write: (line: (String) -> Unit) -> Unit, done: (Boolean) -> Unit) -> Unit = { name, write, done ->
    RunPlan.scope.launch {
        val path = NSTemporaryDirectory().trimEnd('/') + "/" + name
        val ok = withContext(Dispatchers.IO) {
            runCatching { buildString { write { append(it).append('\n') } }.encodeToByteArray().toNSData().writeToFile(path, atomically = true) }.getOrDefault(false)
        }
        if (ok) FilesPage.open(UIDocumentPickerViewController(forExportingURLs = listOf(NSURL.fileURLWithPath(path)), asCopy = true)) { done(true) }
        else done(false)
    }
}

@Composable
actual fun rememberFileChooser(chosen: (ChosenFile) -> Unit): () -> Unit = {
    // any file: the iPhone doesn't know the backup's type
    FilesPage.open(UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem), asCopy = true)) { url ->
        chosen { use ->
            val data = NSData.dataWithContentsOfURL(url) ?: error("no file")
            use(data.toByteArray().decodeToString().lineSequence())
        }
    }
}
