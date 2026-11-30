"""Online Edge TTS service callable from the Android app through Chaquopy."""
import asyncio
from pathlib import Path
import edge_tts

VOICE_IDS = {
    "uzma": "ur-PK-UzmaNeural",
    "asad": "ur-PK-AsadNeural",
}

async def _save(text, voice_id, output_path):
    voice = VOICE_IDS.get(str(voice_id).lower())
    if not voice:
        raise ValueError("Unknown voice. Choose Uzma or Asad.")
    target = Path(output_path)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.unlink(missing_ok=True)
    await edge_tts.Communicate(
        str(text), voice, rate="+0%", pitch="+0Hz", volume="+0%"
    ).save(str(target))
    return target.exists() and target.stat().st_size > 300

def synthesize_online(text, voice_id, output_path):
    """Synchronous entry point for Kotlin; network is required."""
    if not str(text).strip():
        raise ValueError("Text is empty.")
    return bool(asyncio.run(_save(text, voice_id, output_path)))
