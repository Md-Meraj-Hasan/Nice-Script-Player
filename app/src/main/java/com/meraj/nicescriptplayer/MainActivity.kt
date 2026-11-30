package com.meraj.nicescriptplayer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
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
    private val txtFilePicker = 7102
    private var activeInputBridge: AndroidInputBridge? = null
    private var player: MediaPlayer? = null
    private var terminalDialog: AlertDialog? = null
    private var terminalText: TextView? = null
    private var terminalScroll: ScrollView? = null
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
            text = "Online: Edge TTS (Uzma / Asad). Offline: Piper; add .onnx and .json voice models under Assets/voices."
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
                    openScriptDialog(index)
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
        Python.getInstance()
            .getModule("android_piper")
            .callAttr("install", AndroidPiperBridge(applicationContext))
    }

    private fun generateAndPlayTts(phrase: String, online: Boolean, voice: String) {
        ttsStatus.text = if (online) "Generating Online TTS ($voice)…" else "Generating Offline Piper TTS…"
        Thread {
            try {
                val output = File(cacheDir, if (online) "tts_online.mp3" else "tts_piper.wav")
                val playbackFile: File
                if (online) {
                    ensurePythonRuntime()
                    val result = Python.getInstance().getModule("tts_service")
                        .callAttr("synthesize_online", phrase, voice, output.absolutePath)
                        .toBoolean()
                    if (!result) throw IllegalStateException("Edge TTS did not create an audio file")
                    playbackFile = output
                } else {
                    val treeUri = prefs.getString("assets_tree_uri", null)
                        ?: throw IllegalStateException("Connect the Assets folder first.")
                    val tree = DocumentFile.fromTreeUri(this, Uri.parse(treeUri))
                        ?: throw IllegalStateException("Cannot open selected storage folder.")
                    val assetsDoc = if (prefs.getBoolean("assets_is_root", false)) tree
                        else tree.findFile("Assets") ?: throw IllegalStateException("Assets folder not found.")
                    val workspace = File(filesDir, "script-work/piper-preview")
                    workspace.deleteRecursively()
                    workspace.mkdirs()
                    copyFromDocumentTree(assetsDoc, workspace)
                    val voices = File(workspace, "assets/voices")
                    val model = voices.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".onnx", true) }
                        ?: throw IllegalStateException("No Piper .onnx model found. Put a model and its .json config in Assets/voices.")
                    val config = File(model.absolutePath + ".json").takeIf { it.isFile }
                        ?: File(model.parentFile, model.nameWithoutExtension + ".json")
                    if (!config.isFile) throw IllegalStateException("Piper model config not found: ${config.name}")
                    val piper = AndroidPiperBridge(applicationContext)
                    if (!piper.synthesizeToFile(phrase, model.absolutePath, config.absolutePath,
                            output.absolutePath, 1.0f, 0.667f, 0.8f)) {
                        throw IllegalStateException(piper.getLastError())
                    }
                    val mp3 = File(cacheDir, "tts_piper.mp3")
                    val args = JSONArray().put("-y").put("-i").put(output.absolutePath)
                        .put("-codec:a").put("libmp3lame").put("-q:a").put("3").put(mp3.absolutePath)
                    val converted = JSONObject(AndroidFfmpegBridge().executeJson(args.toString()))
                    if (!converted.optBoolean("success") || !mp3.isFile || mp3.length() == 0L) {
                        throw IllegalStateException("Piper audio was generated, but MP3 conversion failed: ${converted.optString("stderr")}")
                    }
                    playbackFile = mp3
                }
                runOnUiThread {
                    ttsStatus.text = "TTS generated successfully. Playing audio…"
                    playAudio(playbackFile)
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
        if (requestCode == txtFilePicker) {
            activeInputBridge?.onTxtFilePicked(if (resultCode == RESULT_OK) data?.data else null)
            return
        }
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
        val root = saved?.let { DocumentFile.fromTreeUri(this, Uri.parse(it)) }
        val assets = root?.let { if (prefs.getBoolean("assets_is_root", false)) it else it.findFile("Assets") }
        folderStatus.text = if (assets == null) "Assets folder: Not connected"
            else "Assets folder: Connected: ${assets.name}"
    }

    private fun openScriptDialog(index: Int) {
        val ids = listOf("book_reader", "offline_script_mp3", "cartoon_talking", "auto_detect_script_mp3",
            "hindi_script_mp3", "pro_urdu_mp3", "male_female_mp3")
        val item = sections[index]
        AlertDialog.Builder(this)
            .setTitle(item.first)
            .setMessage("The original Python workflow will run. Whenever it needs information, an input dialog will appear. Keep the Assets folder connected and put your source files there.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Start") { _, _ -> executeScript(ids[index], item.first, "[]") }
            .show()
    }

    private fun executeScript(id: String, title: String, inputs: String) {
        folderStatus.text = "$title: Starting background processing…"
        showLiveTerminal(title)
        appendTerminal("\n[START] $title\n")
        try {
            ScriptProcessingService.start(this)
        } catch (e: Exception) {
            folderStatus.text = "$title: Background service failed"
            AlertDialog.Builder(this).setTitle("Background processing unavailable").setMessage(e.message ?: "Cannot start service").setPositiveButton("OK", null).show()
            return
        }
        Thread {
            var processingSuccess = false
            try {
                ScriptProcessingService.update(applicationContext, "$title: Preparing runtime…")
                ensurePythonRuntime()
                ScriptProcessingService.update(applicationContext, "$title: Reading Assets…")
                val treeUri = prefs.getString("assets_tree_uri", null) ?: error("Connect Assets folder first.")
                val tree = DocumentFile.fromTreeUri(this, Uri.parse(treeUri)) ?: error("Cannot open storage tree.")
                val assetsDoc = if (prefs.getBoolean("assets_is_root", false)) tree else
                    tree.findFile("Assets") ?: error("Assets folder missing.")
                val workspace = File(filesDir, "script-work/$id")
                workspace.deleteRecursively()
                workspace.mkdirs()
                val assetsDir = File(workspace, "assets").apply { mkdirs() }
                copyFromDocumentTree(assetsDoc, workspace)
                assetsDir.mkdirs()
                prepareBackgroundMusic(workspace)
                ScriptProcessingService.update(applicationContext, "$title: Generating audio…")
                val result = JSONObject(Python.getInstance().getModule("script_runner")
                    .callAttr("run_script", id, inputs, workspace.absolutePath,
                        AndroidInputBridge(this, workspace, {
                            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "text/plain"
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                            }
                            startActivityForResult(picker, txtFilePicker)
                        }, { chunk -> appendTerminal(chunk) }).also { activeInputBridge = it }).toString())
                activeInputBridge = null
                processingSuccess = result.optBoolean("success")
                val outputs = result.optJSONArray("outputs") ?: JSONArray()
                val outputDir = File(workspace, "outputs")
                if (result.optBoolean("success") && outputDir.exists()) {
                    ScriptProcessingService.update(applicationContext, "$title: Saving MP3 files…")
                    val target = assetsDoc.findFile("outputs")?.takeIf { it.isDirectory }
                        ?: assetsDoc.createDirectory("outputs") ?: error("Cannot create Assets/outputs")
                    outputDir.listFiles()?.filter { it.isFile }?.forEach { file ->
                        target.findFile(file.name)?.delete()
                        val doc = target.createFile("application/octet-stream", file.name) ?: error("Cannot create ${file.name}")
                        contentResolver.openOutputStream(doc.uri)?.use { out ->
                            FileInputStream(file).use { it.copyTo(out) }
                        } ?: error("Cannot write ${file.name}")
                    }
                }
                val message = buildString {
                    append(result.optString("stdout"))
                    if (!result.optBoolean("success")) append("\\nERROR: ").append(result.optString("error"))
                    if (outputs.length() > 0) {
                        append("\\n\\nSaved outputs:")
                        for (i in 0 until outputs.length()) append("\\n").append(outputs.optString(i))
                    }
                }
                runOnUiThread {
                    folderStatus.text = "$title: " + if (result.optBoolean("success")) "Finished" else "Failed"
                    showCopyableLog("$title Result", message.ifBlank { "No console output." })
                }
            } catch (e: Exception) {
                runOnUiThread {
                    folderStatus.text = "$title: Failed"
                    showCopyableLog("$title Error", e.stackTraceToString())
                }
            } finally {
                ScriptProcessingService.finish(applicationContext, processingSuccess)
            }
        }.start()
    }

    private fun showLiveTerminal(title: String) {
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 12, 20, 12)
            setBackgroundColor(0xFF101820.toInt())
        }
        val status = TextView(this).apply {
            text = "● RUNNING  |  $title"
            textSize = 13f
            setTextColor(0xFF7CFC9A.toInt())
            setPadding(0, 0, 0, 12)
        }
        terminalText = TextView(this).apply {
            text = "Nice Script Player Terminal\n> Initializing…\n"
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(0xFFE6EDF3.toInt())
            setTextIsSelectable(true)
            setPadding(12, 12, 12, 12)
        }
        terminalScroll = ScrollView(this).apply { addView(terminalText) }
        screen.addView(status)
        screen.addView(terminalScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        terminalDialog = AlertDialog.Builder(this)
            .setTitle("Live Processing")
            .setView(screen)
            .setNegativeButton("Hide", null)
            .create()
        terminalDialog?.show()
        terminalDialog?.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94).toInt(),
            (resources.displayMetrics.heightPixels * 0.78).toInt()
        )
    }

    private fun appendTerminal(text: String) {
        runOnUiThread {
            val view = terminalText ?: return@runOnUiThread
            view.append(text)
            if (view.length() > 120000) {
                view.text = view.text.subSequence(view.length() - 90000, view.length())
            }
            terminalScroll?.post { terminalScroll?.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    private fun showCopyableLog(title: String, logText: String) {
        val fullLog = logText.ifBlank { "No error details available." }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(fullLog)
            .setNeutralButton("Copy TXT") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("$title log", fullLog))
                android.widget.Toast.makeText(this, "Log copied. Paste it into a TXT file.", android.widget.Toast.LENGTH_LONG).show()
            }
            .setPositiveButton("OK", null)
            .show()
    }

    /**
     * Original Python scripts expect BGM under workspace/assets/bgm, while users
     * naturally place music in phone Assets/bgm. Normalize both layouts and
     * provide the two filenames used by the original scripts.
     */
    private fun prepareBackgroundMusic(workspace: File) {
        val canonical = File(workspace, "assets/bgm")
        canonical.mkdirs()
        val candidates = listOf(
            File(workspace, "bgm"),
            File(workspace, "BGM"),
            File(workspace, "assets/BGM"),
            File(workspace, "assets/bgm")
        )
        val musicFiles = candidates
            .filter { it.isDirectory }
            .flatMap { it.listFiles()?.filter { file ->
                file.isFile && file.extension.equals("mp3", ignoreCase = true)
            } ?: emptyList() }
            .distinctBy { it.absolutePath }
            .sortedBy { it.name.lowercase() }

        musicFiles.forEach { source ->
            val target = File(canonical, source.name)
            if (source.absolutePath != target.absolutePath) {
                source.copyTo(target, overwrite = true)
            }
        }

        val available = canonical.listFiles()?.filter {
            it.isFile && it.extension.equals("mp3", ignoreCase = true)
        }?.sortedBy { it.name.lowercase() }.orEmpty()
        val defaultMusic = available.firstOrNull()
        if (defaultMusic != null) {
            listOf("bg_music.mp3", "my_music.mp3").forEach { expectedName ->
                val expected = File(canonical, expectedName)
                if (!expected.isFile) defaultMusic.copyTo(expected, overwrite = false)
            }
        }
    }

    private fun copyFromDocumentTree(source: DocumentFile, destination: File) {
        destination.mkdirs()
        source.listFiles().forEach { child ->
            val name = child.name ?: return@forEach
            if (child.isDirectory) copyFromDocumentTree(child, File(destination, name))
            else if (child.isFile) contentResolver.openInputStream(child.uri)?.use { input ->
                FileOutputStream(File(destination, name)).use { output -> input.copyTo(output) }
            }
        }
    }


    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
