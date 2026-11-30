package com.meraj.nicescriptplayer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.documentfile.provider.DocumentFile
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("nice_script_player", MODE_PRIVATE) }
    private lateinit var folderStatus: TextView
    private lateinit var ttsStatus: TextView
    private val folderPicker = 7101
    private var player: MediaPlayer? = null
    private val sections = listOf(
        "Book Reader" to "book_read1.py",
        "Offline Script MP3" to "offline_script_mp3.py",
        "Cartoon Talking" to "cartoon_talking.py",
        "Auto Detect Script MP3" to "auto_detect_script_mp3.py",
        "Hindi Script MP3" to "hindi_script_mp3.py",
        "Pro Urdu MP3" to "pro_urdu_script_mp3.py",
        "Male Female MP3" to "male_female_mp3.py"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        refreshFolderStatus()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 24)
            setBackgroundColor(0xFFF5F6FA.toInt())
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 24)
        }
        content.addView(TextView(this).apply {
            text = "Nice Script Player"
            textSize = 26f
            setTextColor(0xFF172033.toInt())
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 18)
        })
        content.addView(TextView(this).apply {
            text = "Connect phone storage. The app creates an Assets folder, or uses the selected folder if it is already named Assets."
            textSize = 14f
            setTextColor(0xFF455066.toInt())
            setPadding(0, 0, 0, 12)
        })
        content.addView(Button(this).apply {
            text = "Create / Connect Assets Folder"
            setOnClickListener { openFolderPicker() }
        })
        folderStatus = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFF26354D.toInt())
            setPadding(0, 8, 0, 18)
        }
        content.addView(folderStatus)

        content.addView(TextView(this).apply {
            text = "Text-to-Speech"
            textSize = 20f
            setTextColor(0xFF172033.toInt())
            setPadding(0, 12, 0, 6)
        })
        content.addView(Button(this).apply {
            text = "Test Online / Offline TTS"
            isAllCaps = false
            setOnClickListener { showTtsDialog() }
        })
        ttsStatus = TextView(this).apply {
            text = "Online: Edge TTS (Uzma / Asad). Offline: Android system TTS; compatible Urdu voice data must be installed."
            textSize = 12f
            setTextColor(0xFF455066.toInt())
            setPadding(0, 8, 0, 16)
        }
        content.addView(ttsStatus)

        content.addView(TextView(this).apply {
            text = "Script Sections"
            textSize = 20f
            setTextColor(0xFF172033.toInt())
            setPadding(0, 8, 0, 8)
        })
        sections.forEachIndexed { index, item ->
            content.addView(Button(this).apply {
                text = "${index + 1}. ${item.first}"
                isAllCaps = false
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(item.first)
                        .setMessage("Source file: ${item.second}\n\nThis section is listed, but the full interactive script workflow is not connected yet. The TTS test above is a separate working integration check.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 10
            })
        }
        content.addView(TextView(this).apply {
            text = "Runtime integration is in progress. Original Python source files are preserved."
            textSize = 12f
            setTextColor(0xFF6B7280.toInt())
            setPadding(0, 14, 0, 8)
        })
        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)
    }

    private fun showTtsDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 12, 36, 4)
        }
        val textInput = EditText(this).apply {
            hint = "Type Urdu text to test"
            setText("السلام علیکم، یہ ٹیکسٹ ٹو اسپیچ ٹیسٹ ہے۔")
            minLines = 2
        }
        panel.addView(textInput)
        panel.addView(TextView(this).apply { text = "Engine" })
        val engineGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        val online = RadioButton(this).apply { text = "Online"; id = 1; isChecked = true }
        val offline = RadioButton(this).apply { text = "Offline"; id = 2 }
        engineGroup.addView(online)
        engineGroup.addView(offline)
        panel.addView(engineGroup)
        panel.addView(TextView(this).apply { text = "Online voice" })
        val voiceGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        voiceGroup.addView(RadioButton(this).apply { text = "Uzma (Female)"; id = 11; isChecked = true })
        voiceGroup.addView(RadioButton(this).apply { text = "Asad (Male)"; id = 12 })
        panel.addView(voiceGroup)

        AlertDialog.Builder(this)
            .setTitle("TTS Test")
            .setView(panel)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Generate & Play", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val phrase = textInput.text.toString().trim()
                        if (phrase.isEmpty()) {
                            textInput.error = "Enter text first"
                            return@setOnClickListener
                        }
                        val isOnline = engineGroup.checkedRadioButtonId == 1
                        val voice = if (voiceGroup.checkedRadioButtonId == 12) "asad" else "uzma"
                        dialog.dismiss()
                        generateAndPlayTts(phrase, isOnline, voice)
                    }
                }
                dialog.show()
            }
    }


    /**
     * Starts Chaquopy once and installs the FFmpeg subprocess adapter before
     * any Python feature is called.
     */
    private fun ensurePythonRuntime() {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(applicationContext))
        }
        Python.getInstance()
            .getModule("android_ffmpeg")
            .callAttr("install", AndroidFfmpegBridge())
    }

    private fun generateAndPlayTts(phrase: String, online: Boolean, voice: String) {
        ttsStatus.text = if (online) "Generating Online TTS ($voice)…" else "Generating Offline Android TTS…"
        Thread {
            try {
                val output = File(cacheDir, if (online) "tts_online.mp3" else "tts_offline.wav")
                if (online) {
                    ensurePythonRuntime()
                    val result = Python.getInstance().getModule("tts_service")
                        .callAttr("synthesize_online", phrase, voice, output.absolutePath)
                        .toBoolean()
                    if (!result) throw IllegalStateException("Edge TTS did not create an audio file")
                } else {
                    val bridge = AndroidTtsBridge(this)
                    try {
                        if (!bridge.synthesizeToFile(phrase, output.absolutePath, "ur-PK")) {
                            throw IllegalStateException(bridge.getLastError())
                        }
                    } finally {
                        bridge.shutdown()
                    }
                }
                runOnUiThread {
                    ttsStatus.text = "TTS generated successfully. Playing audio…"
                    playAudio(output)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    ttsStatus.text = "TTS failed: ${error.message ?: error.javaClass.simpleName}"
                }
            }
        }.start()
    }

    private fun playAudio(file: File) {
        try {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, Uri.fromFile(file))
                setOnCompletionListener {
                    it.release()
                    if (player === it) player = null
                    ttsStatus.text = "TTS test complete."
                }
                setOnErrorListener { mp, what, extra ->
                    mp.release()
                    player = null
                    ttsStatus.text = "Audio playback failed ($what/$extra)"
                    true
                }
                prepare()
                start()
            }
        } catch (error: Exception) {
            ttsStatus.text = "Playback failed: ${error.message}"
        }
    }

    private fun openFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, folderPicker)
    }

    @Deprecated("Deprecated by platform API; retained for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != folderPicker || resultCode != RESULT_OK) return
        val parentUri: Uri = data?.data ?: return
        val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            contentResolver.takePersistableUriPermission(parentUri, flags)
            val selected = DocumentFile.fromTreeUri(this, parentUri)
                ?: throw IllegalStateException("Selected folder cannot be opened")
            val assetsFolder = if (selected.name.equals("Assets", ignoreCase = true)) {
                selected
            } else {
                selected.findFile("Assets")?.takeIf { it.isDirectory }
                    ?: selected.createDirectory("Assets")
                    ?: throw IllegalStateException("Could not create Assets folder in selected location")
            }
            prefs.edit()
                .putString("assets_tree_uri", parentUri.toString())
                .putBoolean("assets_is_root", selected.name.equals("Assets", ignoreCase = true))
                .apply()
            refreshFolderStatus()
        } catch (e: Exception) {
            folderStatus.text = "Assets folder setup failed: ${e.message}"
        }
    }

    private fun refreshFolderStatus() {
        val saved = prefs.getString("assets_tree_uri", null)
        folderStatus.text = if (saved.isNullOrBlank()) {
            "Assets folder: Not connected"
        } else {
            "Assets folder: Connected (permission saved)\n$saved"
        }
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
