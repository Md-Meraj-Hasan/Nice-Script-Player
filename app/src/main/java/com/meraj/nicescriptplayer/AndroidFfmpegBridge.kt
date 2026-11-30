package com.meraj.nicescriptplayer

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Executes FFmpeg/FFprobe commands from Chaquopy Python.
 * Arguments are transported as JSON arrays to preserve spaces and quoting.
 */
class AndroidFfmpegBridge {
    fun executeJson(argumentsJson: String, probe: Boolean = false): String {
        return try {
            val json = JSONArray(argumentsJson)
            val args = Array(json.length()) { index -> json.getString(index) }
            if (args.isEmpty()) throw IllegalArgumentException("Empty FFmpeg command")

            val session = if (probe) {
                FFprobeKit.executeWithArguments(args)
            } else {
                FFmpegKit.executeWithArguments(args)
            }
            val code = session.returnCode?.value ?: 1
            JSONObject()
                .put("returncode", code)
                .put("stdout", session.output ?: "")
                .put("stderr", buildString {
                    append(session.allLogsAsString ?: "")
                    session.failStackTrace?.takeIf { it.isNotBlank() }?.let {
                        if (isNotEmpty()) append("\n")
                        append(it)
                    }
                })
                .put("success", if (probe) com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode)
                    else com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode))
                .toString()
        } catch (error: Exception) {
            JSONObject()
                .put("returncode", 1)
                .put("stdout", "")
                .put("stderr", error.message ?: error.javaClass.simpleName)
                .put("success", false)
                .toString()
        }
    }
}
