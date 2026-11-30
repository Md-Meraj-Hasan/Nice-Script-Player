package com.meraj.nicescriptplayer

import android.app.Activity
import android.app.AlertDialog
import android.widget.EditText
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Synchronous input() bridge. Python calls this from its worker thread;
 * each console prompt is displayed as a native Android dialog on the UI thread.
 */
class AndroidInputBridge(private val activity: Activity) {
    fun readInput(prompt: String): String {
        val latch = CountDownLatch(1)
        val answer = AtomicReference<String?>(null)
        val failure = AtomicReference<String?>(null)

        activity.runOnUiThread {
            try {
                val field = EditText(activity).apply {
                    hint = "Enter value"
                    setSingleLine(true)
                }
                val dialog = AlertDialog.Builder(activity)
                    .setTitle("Script input")
                    .setMessage(prompt.ifBlank { "Enter value" })
                    .setView(field)
                    .setPositiveButton("Continue", null)
                    .setNegativeButton("Cancel") { _, _ ->
                        failure.set("Input cancelled by user")
                        latch.countDown()
                    }
                    .create()
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        answer.set(field.text.toString())
                        latch.countDown()
                        dialog.dismiss()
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
            throw IllegalStateException("Timed out waiting for script input")
        }
        failure.get()?.let { throw IllegalStateException(it) }
        return answer.get() ?: ""
    }
}
