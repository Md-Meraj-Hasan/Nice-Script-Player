import os
import re
import asyncio
import shutil
import subprocess
from pathlib import Path
import edge_tts
from pypdf import PdfReader

# Directory Setup
BASE_DIR = Path(os.environ.get("NICE_SCRIPT_WORKDIR", Path(__file__).resolve().parent)).resolve()
TEMP_DIR = BASE_DIR / "temp"
BGM_DIR = BASE_DIR / "assets" / "bgm"
OUTPUT_DIR = BASE_DIR / "outputs"
VOICES_DIR = BASE_DIR / "assets" / "voices"

for directory in [TEMP_DIR, BGM_DIR, OUTPUT_DIR, VOICES_DIR]:
    directory.mkdir(parents=True, exist_ok=True)

# 4-Language Voice Configuration
EDGE_VOICES = {
    "arabic":  ("ar-SA-HamedNeural",       "-18%", "-1Hz"),  # Arabic Male (Slow/Calm)
    "urdu":    ("ur-PK-UzmaNeural",        "-4%",  "+0Hz"),  # Urdu Female (Sweet)
    "hindi":   ("hi-IN-SwaraNeural",       "-4%",  "+1Hz"),  # Hindi Female (Soft)
    "english": ("en-US-ChristopherNeural", "-3%",  "-2Hz"),  # English Male (Deep)
}

PIPER_PATTERNS = {
    "arabic":  ["kareem", "ar_JO", "arabic"],
    "urdu":    ["aegis", "ur_PK", "urdu"],
    "hindi":   ["priyamvada", "swara", "hi_IN", "hindi"],
    "english": ["ryan", "danny", "en_US"],
}

def detect_language(text: str) -> str:
    """Auto-detects Arabic, Urdu, Hindi, or English per line"""
    clean = text.strip()

    # 1. Hindi (Devanagari)
    if len(re.findall(r'[\u0900-\u097F]', clean)) > 0:
        return "hindi"

    # 2. English (Latin Characters)
    lat_count = len(re.findall(r'[a-zA-Z]', clean))
    arab_count = len(re.findall(r'[\u0600-\u06FF\u0750-\u077F\uFB50-\uFDFF\uFE70-\uFEFF]', clean))
    if lat_count > arab_count:
        return "english"

    # 3. Urdu Specific (Alphabets & Common Functional Words)
    if re.search(r'[ٹڈڑںےہھچپگ]', clean):
        return "urdu"
    if re.search(r'\b(ہے|ہیں|تھا|تھی|تھے|کا|کی|کے|کو|سے|میں|پر|اور|نے|نہ|یہ|وہ|کہ|آپ|ہم)\b', clean):
        return "urdu"

    # 4. Arabic Fallback (Default for Quranic/Classical Arabic & Harakat)
    return "arabic"

def get_piper_model(lang_key: str):
    patterns = PIPER_PATTERNS.get(lang_key, [])
    for onnx in VOICES_DIR.glob("*.onnx"):
        name = onnx.stem.lower()
        if any(p.lower() in name for p in patterns):
            json_file = onnx.with_name(onnx.name + ".json")
            if not json_file.exists():
                json_file = onnx.with_suffix(".json")
            if json_file.exists():
                return onnx, json_file
    return None, None

def extract_text(file_path: Path) -> str:
    if file_path.suffix.lower() == ".pdf":
        reader = PdfReader(str(file_path))
        return "\n".join([page.extract_text() or "" for page in reader.pages]).strip()
    return file_path.read_text(encoding="utf-8").strip()

def run_piper(text: str, onnx_path: Path, json_path: Path, out_path: str, is_arabic: bool = False) -> bool:
    scale = "1.30" if is_arabic else "1.0"
    
    cmd_py = [
        "python", "-m", "piper",
        "-m", str(onnx_path),
        "-c", str(json_path),
        "-f", str(out_path),
        "--length-scale", scale
    ]
    try:
        res = subprocess.run(cmd_py, input=text, text=True, capture_output=True, timeout=120)
        if res.returncode == 0 and Path(out_path).exists() and Path(out_path).stat().st_size > 0:
            return True
    except Exception:
        pass

    piper_bin = shutil.which("piper") or "piper"
    cmd_bin = [
        piper_bin,
        "--model", str(onnx_path),
        "--config", str(json_path),
        "--output_file", str(out_path),
        "--length-scale", scale
    ]
    try:
        res = subprocess.run(cmd_bin, input=text, text=True, capture_output=True, timeout=120)
        return res.returncode == 0 and Path(out_path).exists() and Path(out_path).stat().st_size > 0
    except Exception:
        return False

async def run_edge(text: str, lang_key: str, out_path: str) -> bool:
    code, rate, pitch = EDGE_VOICES[lang_key]
    for _ in range(2):
        try:
            comm = edge_tts.Communicate(text, code, rate=rate, pitch=pitch, volume="+100%")
            await comm.save(out_path)
            if Path(out_path).exists() and Path(out_path).stat().st_size > 0:
                return True
        except Exception:
            if Path(out_path).exists():
                try: Path(out_path).unlink()
                except OSError: pass
            await asyncio.sleep(0.5)
    return False

def main():
    print("\n=== UNIVERSAL 4-LANG AUTO TTS ===")

    mode = input("Engine [1=Online, 2=Offline] (1): ").strip() or "1"
    is_offline = (mode == "2")

    f_input = input("File   (story): ").strip() or "story"
    f_path = BASE_DIR / f_input
    if not f_path.exists():
        if (BASE_DIR / f"{f_input}.txt").exists():
            f_path = BASE_DIR / f"{f_input}.txt"
        elif (BASE_DIR / f"{f_input}.pdf").exists():
            f_path = BASE_DIR / f"{f_input}.pdf"
        else:
            print(f"[x] File '{f_input}' nahi mili.")
            return

    raw_text = extract_text(f_path)
    lines = [l.strip() for l in raw_text.split("\n") if l.strip()]
    if not lines:
        print("[x] File khali hai.")
        return

    out_name = input(f"Output ({f_path.stem}.mp3): ").strip() or f"{f_path.stem}.mp3"
    out_path = OUTPUT_DIR / (Path(out_name).stem + ".mp3")

    print(f"\nProcessing {len(lines)} lines (Auto-Detecting Language)...")
    detected = [(line, detect_language(line)) for line in lines]
    chunk_files = [TEMP_DIR / f"chunk_{i}.wav" for i in range(1, len(lines) + 1)]

    for i, (line, lang) in enumerate(detected, 1):
        gender = "M" if lang in ["arabic", "english"] else "F"
        print(f"[{i:02d}/{len(lines):02d}] {lang.upper():<7} ({gender}) | {line[:28]}...")

    if is_offline:
        for i, ((line, lang), c_path) in enumerate(zip(detected, chunk_files), 1):
            onnx_path, json_path = get_piper_model(lang)
            if not onnx_path:
                print(f"[x] Offline model for '{lang}' missing in assets/voices/")
                return
            if not run_piper(line, onnx_path, json_path, str(c_path), is_arabic=(lang == "arabic")):
                print(f"[x] Error generating line {i}")
                return
    else:
        async def generate_online_lines():
            for i, ((line, lang), c_path) in enumerate(zip(detected, chunk_files), 1):
                if not await run_edge(line, lang, str(c_path)):
                    print(f"[x] Error generating line {i}")
                    return False
            return True

        # One persistent event loop for all detected-language TTS requests.
        if not asyncio.run(generate_online_lines()):
            return

    print("\nMerging & Applying Audio Acoustics...")
    concat_txt = TEMP_DIR / "list.txt"
    concat_txt.write_text("\n".join([f"file '{p.resolve()}'" for p in chunk_files]), encoding="utf-8")

    raw_voice = TEMP_DIR / "raw.wav"
    subprocess.run(
        ["ffmpeg", "-y", "-f", "concat", "-safe", "0", "-i", str(concat_txt), "-c:a", "pcm_s16le", str(raw_voice)],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
    )

    for p in chunk_files:
        if p.exists(): p.unlink()
    if concat_txt.exists(): concat_txt.unlink()

    bgm = BGM_DIR / "bg_music.mp3"
    voice_fx = (
        "equalizer=f=260:t=q:w=1:g=2.2,"
        "equalizer=f=3600:t=q:w=1:g=-2.5,"
        "acompressor=threshold=-16dB:ratio=3.5:attack=10:release=90:makeup=5dB,"
        "volume=4.5,alimiter=limit=0.95"
    )

    if bgm.exists():
        cmd = [
            "ffmpeg", "-y", "-i", str(raw_voice), "-i", str(bgm),
            "-filter_complex",
            f"[0:a]{voice_fx}[v];[1:a]aloop=loop=-1:size=2e+09,volume=0.18[bg];[v][bg]amix=inputs=2:duration=first:dropout_transition=0[out]",
            "-map", "[out]", "-c:a", "libmp3lame", "-b:a", "192k", str(out_path)
        ]
    else:
        cmd = [
            "ffmpeg", "-y", "-i", str(raw_voice),
            "-af", voice_fx,
            "-c:a", "libmp3lame", "-b:a", "192k", str(out_path)
        ]

    subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    if raw_voice.exists(): raw_voice.unlink()

    if out_path.exists() and out_path.stat().st_size > 0:
        mb = out_path.stat().st_size / (1024 * 1024)
        print(f"\n[✓] Generated: {out_path.name} ({mb:.2f} MB)")
        print(f"Path: {out_path}\n")
    else:
        print("\n[x] Export failed.")

if __name__ == "__main__":
    main()
