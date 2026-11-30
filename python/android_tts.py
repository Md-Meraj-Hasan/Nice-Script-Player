"""Offline Android TTS helper for Python code running inside Nice Script Player.

Usage from a Python entry point after receiving an Android Context:
    from android_tts import synthesize
    ok = synthesize(context, "नमस्ते", output_path, "hi-IN")
The device must have a compatible Android TTS voice installed.
"""
from com.meraj.nicescriptplayer import AndroidTtsBridge


def synthesize(context, text, output_path, language_tag="en-US",
               rate=1.0, pitch=1.0, timeout_seconds=120):
    bridge = AndroidTtsBridge(context)
    try:
        return bool(bridge.synthesizeToFile(
            str(text), str(output_path), str(language_tag),
            float(rate), float(pitch), int(timeout_seconds)
        ))
    finally:
        bridge.shutdown()
