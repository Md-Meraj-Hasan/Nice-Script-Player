package com.meraj.nicescriptplayer

import android.content.Context
import dev.ihorshevchuk.piper.engine.PiperCreateOptions
import dev.ihorshevchuk.piper.engine.PiperEngine
import dev.ihorshevchuk.piper.engine.PiperSynthesizeOptions
import java.io.File

/**
 * Native on-device Piper bridge. Voice models stay in the user's Assets folder;
 * espeak-ng phoneme data is staged privately from the APK on first use.
 */
class AndroidPiperBridge(private val context: Context) {
    @Volatile private var lastError: String = ""

    fun synthesizeToFile(
        text: String,
        modelPath: String,
        configPath: String,
        outputPath: String,
        lengthScale: Float,
        noiseScale: Float,
        noiseWScale: Float
    ): Boolean {
        return try {
            require(text.isNotBlank()) { "Piper input text is empty" }
            val model = File(modelPath)
            require(model.isFile) { "Piper model not found: $modelPath" }
            val config = File(configPath)
            require(config.isFile) { "Piper model config not found: $configPath" }
            val espeak = ensureEspeakData()
            val options = PiperCreateOptions(
                modelPath = model.absolutePath,
                configPath = config.absolutePath,
                espeakDataPath = espeak.absolutePath
            )
            val synth = PiperSynthesizeOptions(
                lengthScale = lengthScale,
                noiseScale = noiseScale,
                noiseWScale = noiseWScale
            )
            PiperEngine(options, appFilesDir = context.filesDir).use { engine ->
                engine.synthesizeToFile(text, outputPath, synth)
            }
            val output = File(outputPath)
            require(output.isFile && output.length() > 44) { "Piper did not create a valid WAV file" }
            lastError = ""
            true
        } catch (error: Exception) {
            lastError = error.message ?: error.javaClass.simpleName
            false
        }
    }

    fun getLastError(): String = lastError

    @Synchronized
    private fun ensureEspeakData(): File {
        val target = File(context.filesDir, "espeak-ng-data")
        if (File(target, "phondata").isFile && File(target, "lang").isDirectory) return target
        target.deleteRecursively()
        target.mkdirs()
        copyAssetTree("espeak-ng-data", target)
        require(File(target, "phondata").isFile) {
            "Piper espeak-ng-data is missing from APK assets"
        }
        return target
    }

    private fun copyAssetTree(assetPath: String, destination: File) {
        val children = context.assets.list(assetPath) ?: emptyArray()
        if (children.isEmpty()) {
            destination.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
            return
        }
        destination.mkdirs()
        for (child in children) {
            copyAssetTree("$assetPath/$child", File(destination, child))
        }
    }
}
