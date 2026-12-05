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
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0B1220.toInt())
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(30))
        }

        // App hero
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(22))
            background = rounded(0xFF172943.toInt(), 24f, 0xFF294568.toInt())
        }
        hero.addView(TextView(this).apply {
            text = "NICE SCRIPT PLAYER"
            textSize = 11f
            letterSpacing = 0.16f
            setTextColor(0xFF65D6C4.toInt())
        })
        hero.addView(TextView(this).apply {
            text = "Create. Speak. Share."
            textSize = 27f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFF5F8FF.toInt())
            setPadding(0, dp(8), 0, dp(5))
        })
        hero.addView(TextView(this).apply {
            text = "Your complete script-to-audio studio"
            textSize = 14f
            setTextColor(0xFFB8C7DA.toInt())
        })
        content.addView(hero, matchWrap())

        // Storage card
        val storage = cardContainer()
        storage.addView(sectionEyebrow("WORKSPACE"))
        storage.addView(TextView(this).apply {
            text = "Phone storage"
            textSize = 19f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFF1F5FC.toInt())
            setPadding(0, dp(5), 0, dp(4))
        })
        storage.addView(TextView(this).apply {
            text = "Connect your Assets folder to access scripts, voice models and music."
            textSize = 13f
            setTextColor(0xFFAAB8CC.toInt())
        })
        val connect = Button(this).apply {
            text = "＋  CONNECT ASSETS FOLDER"
            isAllCaps = false
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF071923.toInt())
            background = rounded(0xFF65D6C4.toInt(), 14f)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setOnClickListener { openFolderPicker() }
        }
        storage.addView(connect, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(14) })
        folderStatus = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF65D6C4.toInt())
            setPadding(0, dp(11), 0, 0)
        }
        storage.addView(folderStatus)
        content.addView(storage, spacedParams(14))

        // TTS card
        val tts = cardContainer()
        tts.addView(sectionEyebrow("VOICE ENGINE"))
        tts.addView(TextView(this).apply {
            text = "Text-to-Speech"
            textSize = 20f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFF1F5FC.toInt())
            setPadding(0, dp(5), 0, dp(4))
        })
        tts.addView(TextView(this).apply {
            text = "Online Edge TTS  •  Uzma / Asad\nOffline Piper  •  Your local voice model"
            textSize = 13f
            setTextColor(0xFFAAB8CC.toInt())
        })
        val test = Button(this).apply {
            text = "♫   TEST ONLINE / OFFLINE TTS"
            isAllCaps = false
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFF4F7FC.toInt())
            background = rounded(0xFF263B59.toInt(), 14f, 0xFF3B587D.toInt())
            setOnClickListener { showTtsDialog() }
        }
        tts.addView(test, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(14) })
        ttsStatus = TextView(this).apply {
            text = "Ready to test your voice engine"
            textSize = 12f
            setTextColor(0xFF91A4BD.toInt())
            setPadding(0, dp(10), 0, 0)
        }
        tts.addView(ttsStatus)
        content.addView(tts, spacedParams(14))

        // Script tools
        content.addView(TextView(this).apply {
            text = "SCRIPT STUDIO"
            textSize = 11f
            letterSpacing = 0.16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF65D6C4.toInt())
            setPadding(dp(2), dp(12), 0, dp(6))
        })
        content.addView(TextView(this).apply {
            text = "Choose a tool"
            textSize = 23f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFF1F5FC.toInt())
            setPadding(0, 0, 0, dp(5))
        })
        content.addView(TextView(this).apply {
            text = "Select a workflow to start creating your audio."
            textSize = 13f
            setTextColor(0xFFAAB8CC.toInt())
            setPadding(0, 0, 0, dp(12))
        })

        val icons = listOf("📖", "🎧", "🎭", "🔎", "🇮🇳", "🎙️", "👥")
        val descriptions = listOf(
            "Read books and create narration",
            "Generate audio with offline voice",
            "Create talking cartoon scenes",
            "Detect script language automatically",
            "Convert Hindi scripts to MP3",
            "Professional Urdu audio creation",
            "Create dialogue with male and female voices"
        )
        sections.forEachIndexed { index, item ->
            val tool = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(15), dp(13), dp(14), dp(13))
                background = rounded(0xFF151F32.toInt(), 18f, 0xFF253650.toInt())
                isClickable = true
                isFocusable = true
                setOnClickListener { openScriptDialog(index) }
            }
            val icon = TextView(this).apply {
                text = icons[index]
                textSize = 24f
                gravity = Gravity.CENTER
                background = rounded(0xFF22334D.toInt(), 14f)
            }
            tool.addView(icon, LinearLayout.LayoutParams(dp(50), dp(50)))
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(13), 0, dp(5), 0)
            }
            labels.addView(TextView(this).apply {
                text = item.first
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(0xFFF1F5FC.toInt())
            })
            labels.addView(TextView(this).apply {
                text = descriptions[index]
                textSize = 11f
                setTextColor(0xFF91A4BD.toInt())
                setPadding(0, dp(3), 0, 0)
            })
            tool.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            tool.addView(TextView(this).apply {
                text = "›"
                textSize = 27f
                setTextColor(0xFF65D6C4.toInt())
            })
            content.addView(tool, spacedParams(10))
        }

        content.addView(TextView(this).apply {
            text = "NICE SCRIPT PLAYER  •  Made for your creative workflow"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(0xFF71829A.toInt())
            setPadding(0, dp(22), 0, dp(8))
        })
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        setContentView(page)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(color: Int, radius: Float, stroke: Int? = null): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius.toInt()).toFloat()
            stroke?.let { setStroke(dp(1), it) }
        }

    private fun cardContainer() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(17), dp(17), dp(17), dp(16))
        background = rounded(0xFF151F32.toInt(), 20f, 0xFF253650.toInt())
    }

    private fun sectionEyebrow(value: String) = TextView(this).apply {
        text = value
        textSize = 10f
        letterSpacing = 0.15f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(0xFF65D6C4.toInt())
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)

    private fun spacedParams(bottom: Int) = LinearLayout.LayoutParams(-1, -2).apply {
        bottomMargin = dp(bottom)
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
                    copyBundledAssetsIfMissing(workspace)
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
                val bundledAssetCount = copyBundledAssetsIfMissing(workspace)
                appendTerminal("[BUILT-IN ASSETS] Added $bundledAssetCount missing APK asset(s); external files kept when present.\\n")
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
                val savedMedia = arrayListOf<Pair<String, Uri>>()
                if (result.optBoolean("success") && outputDir.exists()) {
                    ScriptProcessingService.update(applicationContext, "$title: Saving output files…")
                    val target = assetsDoc.findFile("outputs")?.takeIf { it.isDirectory }
                        ?: assetsDoc.createDirectory("outputs") ?: error("Cannot create Assets/outputs")
                    outputDir.listFiles()?.filter { it.isFile }?.forEach { file ->
                        target.findFile(file.name)?.delete()
                        val mime = mediaMimeType(file.name)
                        val doc = target.createFile(mime, file.name) ?: error("Cannot create ${file.name}")
                        contentResolver.openOutputStream(doc.uri)?.use { out ->
                            FileInputStream(file).use { it.copyTo(out) }
                        } ?: error("Cannot write ${file.name}")
                        savedMedia.add(file.name to doc.uri)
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
                    if (result.optBoolean("success") && savedMedia.isNotEmpty()) {
                        showMediaOutputsDialog("$title Complete", savedMedia, message)
                    } else {
                        showCopyableLog("$title Result", message.ifBlank { "No console output." })
                    }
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

    private fun mediaMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "avi" -> "video/x-msvideo"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        else -> "*/*"
    }

    private fun showMediaOutputsDialog(
        title: String,
        files: List<Pair<String, Uri>>,
        logText: String
    ) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            setBackgroundColor(0xFF101827.toInt())
        }
        panel.addView(TextView(this).apply {
            text = "Your files are ready. Tap a file to open it in a compatible player."
            textSize = 14f
            setTextColor(0xFFE6EDF7.toInt())
            setPadding(0, 0, 0, dp(12))
        })
        files.forEach { (name, uri) ->
            val mime = mediaMimeType(name)
            val action = when {
                mime.startsWith("audio/") -> "▶  PLAY AUDIO"
                mime.startsWith("video/") -> "▶  PLAY VIDEO"
                else -> "↗  OPEN FILE"
            }
            panel.addView(Button(this).apply {
                text = "$action\n$name"
                isAllCaps = false
                textSize = 13f
                setTextColor(0xFFF4F7FC.toInt())
                background = rounded(0xFF263B59.toInt(), 13f, 0xFF3B587D.toInt())
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener { openGeneratedFile(uri, mime) }
            }, LinearLayout.LayoutParams(-1, dp(58)).apply {
                bottomMargin = dp(9)
            })
        }
        AlertDialog.Builder(this)
            .setTitle("✓  $title")
            .setView(panel)
            .setNeutralButton("VIEW LOG") { _, _ ->
                showCopyableLog("$title Log", logText.ifBlank { "No console output." })
            }
            .setPositiveButton("DONE", null)
            .show()
    }

    private fun openGeneratedFile(uri: Uri, mime: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Open with"))
        } catch (error: Exception) {
            AlertDialog.Builder(this)
                .setTitle("No compatible app found")
                .setMessage("Install a media player that supports this file type.\n\n${error.message ?: ""}")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun showLiveTerminal(title: String) {
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            setBackgroundColor(0xFF0B111B.toInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        heading.addView(TextView(this).apply {
            text = "LIVE PROCESSING"
            textSize = 11f
            letterSpacing = 0.14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF65D6C4.toInt())
        })
        heading.addView(TextView(this).apply {
            text = title
            textSize = 19f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFF1F5FC.toInt())
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        val hide = Button(this).apply {
            text = "HIDE"
            isAllCaps = false
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF65D6C4.toInt())
            background = rounded(0xFF1B2A3E.toInt(), 12f)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { terminalDialog?.dismiss() }
        }
        header.addView(hide, LinearLayout.LayoutParams(-2, dp(42)))
        screen.addView(header)

        val status = TextView(this).apply {
            text = "● RUNNING  |  Preparing…"
            textSize = 12f
            setTextColor(0xFF7CFC9A.toInt())
            setPadding(0, dp(12), 0, dp(10))
        }
        screen.addView(status)

        terminalText = TextView(this).apply {
            text = "Nice Script Player Terminal\n> Initializing…\n"
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(0xFFE6EDF3.toInt())
            setTextIsSelectable(true)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(0xFF111C2B.toInt(), 14f, 0xFF253650.toInt())
        }
        terminalScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(terminalText, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        screen.addView(terminalScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = dp(4) })

        terminalDialog = AlertDialog.Builder(this)
            .setView(screen)
            .create()
        terminalDialog?.setOnShowListener {
            terminalDialog?.window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                setDimAmount(0.72f)
                setLayout(
                    (resources.displayMetrics.widthPixels * 0.94).toInt(),
                    (resources.displayMetrics.heightPixels * 0.78).toInt()
                )
            }
        }
        terminalDialog?.show()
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

    /**
     * Copy APK-packaged files into the script workspace only when the external
     * Assets tree did not provide a usable file at the same relative path.
     * Files in app/src/main/assets stay at the Assets root (no extra folder).
     */
    private fun copyBundledAssetsIfMissing(destination: File): Int {
        fun copyPath(assetPath: String): Int {
            val children = assets.list(assetPath) ?: emptyArray()
            if (children.isNotEmpty()) {
                File(destination, assetPath).mkdirs()
                return children.sumOf { child ->
                    copyPath(if (assetPath.isEmpty()) child else "$assetPath/$child")
                }
            }

            val target = File(destination, assetPath)
            if (target.isFile && target.length() > 0L) return 0

            return try {
                target.parentFile?.mkdirs()
                assets.open(assetPath).use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
                1
            } catch (_: java.io.IOException) {
                target.mkdirs()
                0
            }
        }

        return (assets.list("") ?: emptyArray()).sumOf { copyPath(it) }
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
