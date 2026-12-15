import os
import re
import json
import hashlib
import unicodedata
import asyncio
import subprocess
from pathlib import Path
import edge_tts

BASE_DIR = Path(os.environ.get("NICE_SCRIPT_WORKDIR", Path(__file__).resolve().parent)).resolve()
TEMP_DIR = BASE_DIR / "temp"
BGM_DIR = BASE_DIR / "assets" / "bgm"
OUTPUT_DIR = BASE_DIR / "outputs"
JSON_FILE = BASE_DIR / "urdu_fixes.json"

for d in [TEMP_DIR, BGM_DIR, OUTPUT_DIR]:
    d.mkdir(parents=True, exist_ok=True)

# Dono voices ke rate ko original default speed (+0%) par rakha gaya hai
VOICE_PROFILES = {
    "1": ("Female (Uzma PK + Zariyah SA)", "ur-PK-UzmaNeural", "ar-SA-ZariyahNeural", "+0%", "-20%", "+0Hz", "+100%"),
    "2": ("Male (Asad PK + Hamed SA)",     "ur-PK-AsadNeural", "ar-SA-HamedNeural",   "+0%", "-20%", "+0Hz", "+100%")
}

# All Arabic/Urdu Diacritics
ALL_DIACRITICS = re.compile(r'[\u064B-\u065F\u0670\u06D6-\u06ED\u200c\u200d\u200e\u200f\ufeff]')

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
    
    # 1. JSON fixes apply karein
    for pattern in sorted(PHONETIC_FIXES.keys(), key=len, reverse=True):
        cleaned = cleaned.replace(pattern, PHONETIC_FIXES[pattern])
        
    # 2. Saare A'raab / Sukun / Tashdeed strip karein
    cleaned = ALL_DIACRITICS.sub('', cleaned)
    
    # 3. Text ko NFC normalize karein
    cleaned = unicodedata.normalize('NFC', cleaned)
    
    # 4. Extra spaces clean karein
    cleaned = re.sub(r'[ \t]+', ' ', cleaned)
    return cleaned.strip()

def split_into_safe_batches(text: str, max_chars=1200):
    paragraphs = [p.strip() for p in text.split('\n') if p.strip()]
    batches = []
    current_chunk = ""

    for p in paragraphs:
        if len(current_chunk) + len(p) + 1 <= max_chars:
            current_chunk += ("\n" if current_chunk else "") + p
        else:
            if current_chunk:
                batches.append(current_chunk)
            if len(p) > max_chars:
                sentences = re.split(r'([۔؟!.\n])', p)
                sub_chunk = ""
                for s in sentences:
                    if len(sub_chunk) + len(s) <= max_chars:
                        sub_chunk += s
                    else:
                        if sub_chunk.strip():
                            batches.append(sub_chunk.strip())
                        sub_chunk = s
                if sub_chunk.strip():
                    current_chunk = sub_chunk.strip()
                else:
                    current_chunk = ""
            else:
                current_chunk = p

    if current_chunk.strip():
        batches.append(current_chunk.strip())

    return batches

def split_into_bracket_segments(text: str):
    parts = re.split(r'(\{.*?\})', text, flags=re.DOTALL)
    segments = []
    
    for part in parts:
        cleaned = part.strip()
        if not cleaned or not re.search(r'\w', cleaned):
            continue
        if cleaned.startswith("{") and cleaned.endswith("}"):
            arabic_content = cleaned[1:-1].strip()
            if arabic_content and re.search(r'\w', arabic_content):
                segments.append((arabic_content, "ar"))
        else:
            sub_batches = split_into_safe_batches(cleaned, max_chars=1200)
            for batch in sub_batches:
                if batch and re.search(r'\w', batch):
                    segments.append((batch, "ur"))
            
    return segments

async def synthesize_edge(text: str, voice_code: str, rate: str, pitch: str, volume: str, out_path: str) -> bool:
    # edge-tts 7.4.1 handles short WebSocket drops internally before audio
    # starts. The outer retries below recover a whole segment if a transfer
    # still fails or the resulting audio is incomplete.
    retry_delays = [5, 12, 25]
    for attempt in range(len(retry_delays) + 1):
        try:
            target = Path(out_path)
            if target.exists():
                target.unlink()
            comm = edge_tts.Communicate(
                text, voice_code, rate=rate, pitch=pitch, volume=volume,
                connect_timeout=20, receive_timeout=120,
                max_retries=3, retry_delay=1.0
            )
            await asyncio.wait_for(comm.save(out_path), timeout=120)
            if target.exists() and target.stat().st_size > 500:
                return True
            raise RuntimeError("TTS returned an empty or incomplete audio segment")
        except Exception as exc:
            target = Path(out_path)
            if target.exists():
                try:
                    target.unlink()
                except OSError:
                    pass
            if attempt >= len(retry_delays):
                print(f"      [TTS] All retries failed: {type(exc).__name__}: {exc}")
                return False
            delay = retry_delays[attempt]
            print(f"      [TTS] Attempt {attempt + 1} failed ({type(exc).__name__}); retrying in {delay}s...")
            await asyncio.sleep(delay)
    return False

def main():
    print("\n" + "=" * 54)
    print("   URDU + ARABIC DUAL-ENGINE TTS WORKSTATION   ")
    print("=" * 54)

    f_name = input("Script Name (story): ").strip() or "story"
    f_path = BASE_DIR / (f_name if f_name.endswith(".txt") else f"{f_name}.txt")
    if not f_path.exists():
        print(f"[x] '{f_path.name}' nahi mila!")
        return

    text = f_path.read_text(encoding="utf-8").strip()
    if not text:
        print("[x] Script khali hai!")
        return

    print("\nSelect Voice Mode:")
    print(" 1. Female (Uzma PK + Zariyah SA)")
    print(" 2. Male (Asad PK + Hamed SA)")
    v_idx = input("Select [1-2] (1): ").strip() or "1"

    profile = VOICE_PROFILES.get(v_idx, VOICE_PROFILES["1"])
    v_label, ur_voice, ar_voice, ur_rate, ar_rate, pitch, volume = profile
    print(f"-> Selected: {v_label}")

    out_name = input(f"\nOutput Name ({f_path.stem}.mp3): ").strip() or f"{f_path.stem}.mp3"
    out_path = OUTPUT_DIR / (Path(out_name).stem + ".mp3")

    segments = split_into_bracket_segments(text)
    print(f"\nProcessing {len(segments)} segments...")

    chunk_files = []

    async def generate_all_segments():
        # Keep one event loop alive for the whole script, as in the smoother
        # Termux-style workflow. Reuse completed cache files and retry only
        # the segment whose network request failed.
        for idx, (seg_text, lang) in enumerate(segments, 1):
            if lang == "ar":
                target_voice = ar_voice
                rate_to_use = ar_rate
                final_text = seg_text
                preview = final_text.replace('\n', ' ')[:30]
                print(f"  [{idx}/{len(segments)}] [ARABIC] -> {preview}...")
            else:
                target_voice = ur_voice
                rate_to_use = ur_rate
                final_text = clean_urdu_pronunciation(seg_text)
                preview = final_text.replace('\n', ' ')[:30]
                print(f"  [{idx}/{len(segments)}] [URDU]   -> {preview}...")

            cache_key = hashlib.sha256(
                f"{lang}|{final_text}|{target_voice}|{rate_to_use}|{pitch}|{volume}".encode("utf-8")
            ).hexdigest()[:16]
            c_path = TEMP_DIR / f"seg_{idx}_{cache_key}.mp3"

            if c_path.exists() and c_path.stat().st_size > 500:
                print("      [CACHE] Previously completed segment reused.")
            else:
                ok = await synthesize_edge(
                    final_text, target_voice, rate_to_use, pitch, volume, str(c_path)
                )
                if not ok:
                    print(f"[x] Synthesis failed at segment {idx}. Completed segments are saved; run again to resume.")
                    return False

            chunk_files.append(c_path)
        return True

    if not asyncio.run(generate_all_segments()):
        return

    print("\nMerging chunks & mastering audio...")
    concat_txt = TEMP_DIR / "list.txt"
    concat_txt.write_text("\n".join([f"file '{p.resolve()}'" for p in chunk_files]), encoding="utf-8")

    raw_voice = TEMP_DIR / "raw_concat.wav"
    merge_result = subprocess.run(
        ["ffmpeg", "-y", "-f", "concat", "-safe", "0", "-i", str(concat_txt), "-c:a", "pcm_s16le", str(raw_voice)],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
    )
    if merge_result.returncode != 0 or not raw_voice.exists() or raw_voice.stat().st_size == 0:
        print("\n[x] Chunk merging failed. Original chunks are kept in temp for diagnosis.")
        return

    for p in chunk_files:
        if p.exists(): p.unlink()
    if concat_txt.exists(): concat_txt.unlink()

    # Aapka original mastering filter (echo, loud volume 2.8, compressor waise hi intact hai)
    voice_filter = (
        "highpass=f=75,lowpass=f=10500,"
        "acompressor=threshold=-18dB:ratio=3:attack=10:release=100:makeup=4dB,"
        "aecho=0.8:0.88:80|160:0.08|0.04,"
        "volume=2.8"
    )

    bgm = BGM_DIR / "bg_music.mp3"
    if bgm.exists():
        cmd = [
            "ffmpeg", "-y",
            "-i", str(raw_voice),
            "-stream_loop", "-1",
            "-i", str(bgm),
            "-filter_complex",
            (
                f"[0:a]{voice_filter}[v];"
                f"[1:a]volume=0.35[bg];"
                f"[v][bg]amix=inputs=2:duration=first:dropout_transition=0:weights='1 1':normalize=0[out]"
            ),
            "-map", "[out]",
            "-c:a", "libmp3lame",
            "-b:a", "192k",
            str(out_path)
        ]
    else:
        cmd = [
            "ffmpeg", "-y",
            "-i", str(raw_voice),
            "-af", voice_filter,
            "-c:a", "libmp3lame",
            "-b:a", "192k",
            str(out_path)
        ]

    if out_path.exists():
        out_path.unlink()
    master_result = subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    if raw_voice.exists():
        raw_voice.unlink()

    if master_result.returncode == 0 and out_path.exists() and out_path.stat().st_size > 0:
        mb = out_path.stat().st_size / (1024 * 1024)
        print(f"\n[✓] Finished: {out_path.name} ({mb:.2f} MB)")
        print(f"File Path: {out_path}\n")
    else:
        print("\n[x] Mastering failed.")

if __name__ == "__main__":
    main()
