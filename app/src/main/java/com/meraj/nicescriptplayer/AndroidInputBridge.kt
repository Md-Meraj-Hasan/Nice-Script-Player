package com.meraj.nicescriptplayer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.widget.EditText
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import android.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Synchronous input() bridge. Python calls this from its worker thread;
 * prompts are displayed as native Android dialogs on the UI thread.
 * Script-name prompts also offer a TXT document picker.
 */
class AndroidInputBridge(
    private val activity: Activity,
    private val workspace: File,
    private val requestTxtPicker: () -> Unit,
    private val onConsoleOutput: (String) -> Unit = {},
    private val externalAssets: DocumentFile? = null
) {
    fun onConsoleOutput(text: String) {
        activity.runOnUiThread { onConsoleOutput.invoke(text) }
    }

    private var pendingLatch: CountDownLatch? = null
    private var pendingAnswer: AtomicReference<String?>? = null
    private var pendingFailure: AtomicReference<String?>? = null

    fun readInput(prompt: String, previousOutput: String = ""): String {
        val latch = CountDownLatch(1)
        val answer = AtomicReference<String?>(null)
        val failure = AtomicReference<String?>(null)
        val promptLower = prompt.lowercase()
        // Offer the document picker for every source-file prompt, but not output names.
        val canPickTxt = !promptLower.contains("output") &&
            listOf("script", "subtitle", "text file", "file", "pdf").any { promptLower.contains(it) }

        pendingLatch = latch
        pendingAnswer = answer
        pendingFailure = failure

        activity.runOnUiThread {
            try {
                val field = EditText(activity).apply {
                    hint = if (canPickTxt) "TXT filename (or choose a file)" else "Enter value"
                    setSingleLine(true)
                }
                val builder = AlertDialog.Builder(activity)
                    .setTitle("Script input")
                    .setMessage(
                        (previousOutput.trim() +
                            (if (previousOutput.isNotBlank()) "\n\n" else "") +
                            prompt.ifBlank { "Enter value" }).takeLast(6000)
                    )
                    .setView(field)
                    .setPositiveButton("Continue", null)
                    .setNegativeButton("Cancel") { _, _ ->
                        failure.set("Input cancelled by user")
                        latch.countDown()
                    }
                if (canPickTxt) {
                    builder.setNeutralButton("Choose TXT", null)
                }
                val dialog = builder.create()
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        answer.set(field.text.toString().trim())
                        latch.countDown()
                        dialog.dismiss()
                    }
                    if (canPickTxt) {
                        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                            dialog.dismiss()
                            requestTxtPicker()
                        }
                    }
                }
                dialog.setOnCancelListener {
                    failure.set("Input cancelled by user")
                    latch.countDown()
                }
                dialog.show()
            } catch (error: Exception) {
                failure.set(error.message ?: error.javaClass.simpleName)
                latch.countDown()
            }
        }

        if (!latch.await(30, TimeUnit.MINUTES)) {
            clearPending()
            throw IllegalStateException("Timed out waiting for script input")
        }
        clearPending()
        failure.get()?.let { throw IllegalStateException(it) }
        return answer.get() ?: ""
    }

    fun onTxtFilePicked(uri: Uri?) {
        val latch = pendingLatch ?: return
        try {
            if (uri == null) throw IllegalStateException("No TXT file was selected")
            val picked = DocumentFile.fromSingleUri(activity, uri)
            val originalName = picked?.name?.takeIf { it.isNotBlank() } ?: "selected_script.txt"
            if (!originalName.endsWith(".txt", ignoreCase = true)) {
                throw IllegalArgumentException("Please select a .txt file")
            }
            val safeName = originalName.replace(Regex("[^A-Za-z0-9._ -]"), "_")
            val target = File(workspace, safeName)
            activity.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Cannot read selected TXT file")
            pendingAnswer?.set(target.name)
        } catch (error: Exception) {
            pendingFailure?.set(error.message ?: error.javaClass.simpleName)
        } finally {
            latch.countDown()
        }
    }


    // Pro Urdu chunks are streamed directly into the connected SAF Assets folder.
    private var activeProUrduName: String? = null
    private var activeProUrduStream: OutputStream? = null
    private var activeProUrduFile: DocumentFile? = null

    private fun proUrduCacheFolder(): DocumentFile {
        val root = externalAssets ?: throw IllegalStateException(
            "Connect the external Assets folder before generating Pro Urdu MP3."
        )
        val temp = root.findFile("temp")?.takeIf { it.isDirectory }
            ?: root.createDirectory("temp")
            ?: throw IllegalStateException("Cannot create Assets/temp.")
        return temp.findFile("Pro Urdu MP3")?.takeIf { it.isDirectory }
            ?: temp.createDirectory("Pro Urdu MP3")
            ?: throw IllegalStateException("Cannot create Assets/temp/Pro Urdu MP3.")
    }

    private fun safeProUrduName(name: String): String {
        val safe = name.substringAfterLast('/').substringAfterLast('\\')
        require(safe.matches(Regex("""seg_[A-Za-z0-9_.-]+\.mp3"""))) {
            "Invalid Pro Urdu cache filename"
        }
        return safe
    }

    @Synchronized
    fun hasProUrduSegment(name: String): Boolean {
        val file = proUrduCacheFolder().findFile(safeProUrduName(name)) ?: return false
        return file.isFile && file.length() > 500L
    }

    @Synchronized
    fun beginProUrduSegment(name: String): Boolean {
        abortProUrduSegment()
        val safe = safeProUrduName(name)
        val folder = proUrduCacheFolder()
        folder.findFile(safe)?.delete()
        val file = folder.createFile("audio/mpeg", safe)
            ?: throw IllegalStateException("Cannot create external chunk: $safe")
        val stream = activity.contentResolver.openOutputStream(file.uri, "w")
            ?: throw IllegalStateException("Cannot open external chunk output stream.")
        activeProUrduName = safe
        activeProUrduFile = file
        activeProUrduStream = stream
        return true
    }

    @Synchronized
    fun appendProUrduSegment(name: String, base64Data: String): Boolean {
        val safe = safeProUrduName(name)
        if (activeProUrduName != safe || activeProUrduStream == null) {
            throw IllegalStateException("Chunk write session is not open: $safe")
        }
        activeProUrduStream!!.write(Base64.decode(base64Data, Base64.DEFAULT))
        return true
    }

    @Synchronized
    fun finishProUrduSegment(name: String): Boolean {
        val safe = safeProUrduName(name)
        if (activeProUrduName != safe) return false
        try {
            activeProUrduStream?.flush()
            activeProUrduStream?.close()
        } finally {
            activeProUrduStream = null
            activeProUrduName = null
        }
        val file = activeProUrduFile
        activeProUrduFile = null
        val valid = file?.isFile == true && (file?.length() ?: 0L) > 500L
        if (!valid) file?.delete()
        return valid
    }

    @Synchronized
    fun abortProUrduSegment() {
        try { activeProUrduStream?.close() } catch (_: Exception) { }
        activeProUrduStream = null
        activeProUrduName = null
        activeProUrduFile?.delete()
        activeProUrduFile = null
    }

    @Synchronized
    fun copyProUrduSegmentToFile(name: String, destinationPath: String): Boolean {
        val file = proUrduCacheFolder().findFile(safeProUrduName(name)) ?: return false
        if (!file.isFile || file.length() <= 500L) return false
        val destination = File(destinationPath)
        destination.parentFile?.mkdirs()
        if (destination.exists()) destination.delete()
        activity.contentResolver.openInputStream(file.uri)?.use { input ->
            FileOutputStream(destination).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Cannot read external chunk: $name")
        return destination.isFile && destination.length() > 500L
    }

    private fun clearPending() {
        pendingLatch = null
        pendingAnswer = null
        pendingFailure = null
    }
}
