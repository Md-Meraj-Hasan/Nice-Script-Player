import os
import re
import json
import asyncio
import unicodedata
import subprocess
from pathlib import Path
import edge_tts
from pypdf import PdfReader

# -------------------------------------------------------------
# DIRECTORY SETUP
# -------------------------------------------------------------
BASE_DIR = Path(os.environ.get("NICE_SCRIPT_WORKDIR", Path(__file__).resolve().parent)).resolve()
TEMP_DIR = BASE_DIR / "temp"
OUTPUT_DIR = BASE_DIR / "outputs"
BGM_DIR = BASE_DIR / "assets" / "bgm"
JSON_FILE = BASE_DIR / "urdu_fixes.json"

for d in [TEMP_DIR, OUTPUT_DIR, BGM_DIR]:
    d.mkdir(parents=True, exist_ok=True)

SAMPLE_RATE = 24000

# Same Preset Voice Profiles from alratv_video
VOICE_PROFILES = {
    "urdu": {
        "asad": {"ur": "ur-PK-AsadNeural", "ar": "ar-SA-HamedNeural", "ur_rate": "+0%", "ar_rate": "-20%", "pitch": "+0Hz", "vol": "+100%"},
        "uzma": {"ur": "ur-PK-UzmaNeural", "ar": "ar-SA-ZariyahNeural", "ur_rate": "+0%", "ar_rate": "-20%", "pitch": "+0Hz", "vol": "+100%"}
    },
    "hindi": {
        "asad": {"ur": "hi-IN-MadhurNeural", "ar": "hi-IN-MadhurNeural", "ur_rate": "+0%", "ar_rate": "+0%", "pitch": "+0Hz", "vol": "+100%"},
        "uzma": {"ur": "hi-IN-SwaraNeural", "ar": "hi-IN-SwaraNeural", "ur_rate": "+0%", "ar_rate": "+0%", "pitch": "+0Hz", "vol": "+100%"}
    }
}

ALL_DIACRITICS = re.compile(r'[\u064B-\u065F\u0670\u06D6-\u06ED\u200c\u200d\u200e\u200f\ufeff]')

# -------------------------------------------------------------
# PHONETIC FIXES & TEXT CLEANING
# -------------------------------------------------------------
def load_fixes():
    if JSON_FILE.exists():
        try:
            with open(JSON_FILE, "r", encoding="utf-8") as f:
                return json.load(f)
        except Exception:
            return {}
    return {}

PHONETIC_FIXES = load_fixes()

def clean_urdu_pronunciation(raw_text: str) -> str:
    cleaned = raw_text
    for pattern in sorted(PHONETIC_FIXES.keys(), key=len, reverse=True):
        cleaned = cleaned.replace(pattern, PHONETIC_FIXES[pattern])
    cleaned = ALL_DIACRITICS.sub('', cleaned)
    cleaned = unicodedata.normalize('NFC', cleaned)
    return re.sub(r'[ \t]+', ' ', cleaned).strip()

def split_into_bracket_segments(text: str):
    parts = re.split(r'(\{.*?\})', text, flags=re.DOTALL)
    segments = []
    for part in parts:
        cleaned = part.strip()
        if not cleaned:
            continue
        if cleaned.startswith("{") and cleaned.endswith("}"):
            arabic_content = cleaned[1:-1].strip()
            if arabic_content:
                segments.append((arabic_content, "ar"))
        else:
            segments.append((cleaned, "ur"))
    return segments

def read_lines_from_file(f_input: str) -> list:
    f_path = BASE_DIR / f_input
    if not f_path.exists():
        if (BASE_DIR / f"{f_input}.txt").exists(): 
            f_path = BASE_DIR / f"{f_input}.txt"
        elif (BASE_DIR / f"{f_input}.pdf").exists(): 
            f_path = BASE_DIR / f"{f_input}.pdf"
        else: 
            return None
    
    if f_path.suffix.lower() == ".pdf":
        reader = PdfReader(str(f_path))
        raw_text = "\n".join([page.extract_text() or "" for page in reader.pages]).strip()
    else:
        raw_text = f_path.read_text(encoding="utf-8").strip()
        
    return [l.strip() for l in raw_text.split("\n") if l.strip()]

# -------------------------------------------------------------
# AUDIO SYNTHESIS & PRO MASTERING (EXACT ALRATV PIPELINE)
# -------------------------------------------------------------
async def synthesize_segment(text: str, voice_code: str, rate: str, pitch: str, volume: str, out_path: str) -> bool:
    for attempt in range(3):
        try:
            comm = edge_tts.Communicate(text, voice_code, rate=rate, pitch=pitch, volume=volume)
            await comm.save(out_path)
            if Path(out_path).exists() and Path(out_path).stat().st_size > 300:
                return True
        except Exception:
            if Path(out_path).exists():
                try: Path(out_path).unlink()
                except OSError: pass
            await asyncio.sleep(0.5)
    return False

async def generate_dialogue_audio(text: str, voice_cfg: dict, out_final_wav: Path) -> bool:
    segments = split_into_bracket_segments(text)
    temp_chunks = []
    
    for idx, (seg_text, lang) in enumerate(segments):
        chunk_mp3 = TEMP_DIR / f"seg_part_{os.getpid()}_{idx}.mp3"
        if lang == "ar":
            target_voice = voice_cfg["ar"]
            target_rate = voice_cfg["ar_rate"]
            f_text = seg_text
        else:
            target_voice = voice_cfg["ur"]
            target_rate = voice_cfg["ur_rate"]
            f_text = clean_urdu_pronunciation(seg_text)

        ok = await synthesize_segment(f_text, target_voice, target_rate, voice_cfg["pitch"], voice_cfg["vol"], str(chunk_mp3))
        if ok:
            temp_chunks.append(chunk_mp3)
        else:
            for p in temp_chunks:
                if p.exists(): p.unlink()
            return False

    raw_wav = TEMP_DIR / f"raw_line_{os.getpid()}.wav"
    concat_txt = TEMP_DIR / f"concat_{os.getpid()}.txt"
    concat_txt.write_text("\n".join([f"file '{p.resolve()}'" for p in temp_chunks]), encoding="utf-8")

    subprocess.run([
        "ffmpeg", "-y", "-f", "concat", "-safe", "0", "-i", str(concat_txt),
        "-c:a", "pcm_s16le", "-ar", str(SAMPLE_RATE), "-ac", "1", str(raw_wav)
    ], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    for p in temp_chunks:
        if p.exists(): p.unlink()
    if concat_txt.exists(): concat_txt.unlink()

    # Exact Studio Voice Filter from alratv_video (Echo, Highpass, Compressor)
    voice_filter = (
        "highpass=f=75,lowpass=f=10500,"
        "acompressor=threshold=-18dB:ratio=3:attack=10:release=100:makeup=4dB,"
        "aecho=0.8:0.88:80|160:0.08|0.04,"
        "volume=2.8"
    )

    subprocess.run([
        "ffmpeg", "-y", "-i", str(raw_wav),
        "-af", voice_filter,
        "-ar", str(SAMPLE_RATE), "-ac", "1", "-c:a", "pcm_s16le",
        str(out_final_wav)
    ], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    if raw_wav.exists(): raw_wav.unlink()
    return out_final_wav.exists() and out_final_wav.stat().st_size > 0

# -------------------------------------------------------------
# MAIN PIPELINE
# -------------------------------------------------------------
def main():
    print("\n" + "=" * 54)
    print("      MALE-FEMALE MP3 GENERATOR (ALRATV AUDIO)      ")
    print("=" * 54)

    lang_choice = input("Select Language [1=Hindi (Madhur/Swara), 2=Urdu (Asad/Uzma)] (2): ").strip() or "2"
    lang_key = "urdu" if lang_choice == "2" else "hindi"
    selected_voices = VOICE_PROFILES[lang_key]

    start_choice = input("Start Voice     [1=Male, 2=Female] (1): ").strip() or "1"
    start_with_male = (start_choice != "2")

    default_speech = "story"
    f_speech = input(f"Voice Script    ({default_speech}.txt): ").strip() or default_speech
    speech_lines = read_lines_from_file(f_speech)
    if not speech_lines:
        print(f"[x] Script file '{f_speech}' nahi mili!")
        return

    out_name = input(f"Output MP3      ({Path(f_speech).stem}.mp3): ").strip() or f"{Path(f_speech).stem}.mp3"
    out_final = OUTPUT_DIR / (Path(out_name).stem + ".mp3")

    print(f"\nProcessing {len(speech_lines)} dialogue lines...")
    audio_chunks = []

    for i, s_line in enumerate(speech_lines, 1):
        if start_with_male:
            v_cfg = selected_voices["asad"] if i % 2 != 0 else selected_voices["uzma"]
            spk_name = "MALE" if i % 2 != 0 else "FEMALE"
        else:
            v_cfg = selected_voices["uzma"] if i % 2 != 0 else selected_voices["asad"]
            spk_name = "FEMALE" if i % 2 != 0 else "MALE"

        c_audio = TEMP_DIR / f"speech_{i:03d}.wav"
        ok = asyncio.run(generate_dialogue_audio(s_line, v_cfg, c_audio))
        if not ok:
            print(f"[x] Synthesis failed at line {i}")
            return

        audio_chunks.append(c_audio)
        print(f"  [{i:02d}/{len(speech_lines):02d}] {spk_name:<6} | {s_line[:35]}...")

    print("\nMerging Master Audio...")
    audio_concat_txt = TEMP_DIR / "audio_list.txt"
    audio_concat_txt.write_text("\n".join([f"file '{p.resolve()}'" for p in audio_chunks]), encoding="utf-8")
    master_audio = TEMP_DIR / "master_audio.wav"

    subprocess.run([
        "ffmpeg", "-y", "-f", "concat", "-safe", "0", "-i", str(audio_concat_txt),
        "-c:a", "pcm_s16le", str(master_audio)
    ], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    # Background Music (assets/bgm/my_music.mp3 at 0.20 volume)
    bgm_file = BGM_DIR / "my_music.mp3"
    if bgm_file.exists():
        print(f"  [+] Mixing Background Music: {bgm_file.name}")
        cmd_final = [
            "ffmpeg", "-y",
            "-i", str(master_audio),
            "-stream_loop", "-1",
            "-i", str(bgm_file),
            "-filter_complex",
            "[1:a]volume=0.20[bg];[0:a][bg]amix=inputs=2:duration=first:dropout_transition=0:weights='1 1':normalize=0[aout]",
            "-map", "[aout]",
            "-c:a", "libmp3lame",
            "-b:a", "192k",
            str(out_final)
        ]
    else:
        cmd_final = [
            "ffmpeg", "-y",
            "-i", str(master_audio),
            "-c:a", "libmp3lame",
            "-b:a", "192k",
            str(out_final)
        ]

    subprocess.run(cmd_final, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    # Cleanup
    for p in audio_chunks:
        if p.exists(): p.unlink()
    if audio_concat_txt.exists(): audio_concat_txt.unlink()
    if master_audio.exists(): master_audio.unlink()

    if out_final.exists() and out_final.stat().st_size > 0:
        mb = out_final.stat().st_size / (1024 * 1024)
        print(f"\n[✓] Audio Export Complete: {out_final.name} ({mb:.2f} MB)")
        print(f"Location: {out_final}\n")
    else:
        print("\n[x] Export failed.")

if __name__ == "__main__":
    main()
