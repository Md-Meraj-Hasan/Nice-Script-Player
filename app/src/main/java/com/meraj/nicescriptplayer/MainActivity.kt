package com.meraj.nicescriptplayer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.documentfile.provider.DocumentFile

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("nice_script_player", MODE_PRIVATE) }
    private lateinit var folderStatus: TextView
    private val folderPicker = 7101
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
            text = "Select the phone storage location. The app will create an Assets folder there, or use the selected folder if it is already named Assets."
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
        sections.forEachIndexed { index, item ->
            content.addView(Button(this).apply {
                text = "${index + 1}. ${item.first}"
                isAllCaps = false
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(item.first)
                        .setMessage("Source file: ${item.second}\n\nThis section is listed in the Android shell. Python execution is not connected yet; Android-compatible Python, FFmpeg and Piper runtimes must be integrated and tested before it can run.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 10
            })
        }
        content.addView(TextView(this).apply {
            text = "Setup stage: original Python sources are included. Runtime integration is pending."
            textSize = 12f
            setTextColor(0xFF6B7280.toInt())
            setPadding(0, 14, 0, 8)
        })
        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)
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
            prefs.edit().putString("assets_tree_uri", assetsFolder.uri.toString()).apply()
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
}
