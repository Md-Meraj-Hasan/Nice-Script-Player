import os
import re
import json
import shutil
import subprocess
from pathlib import Path

BASE_DIR = Path(os.environ.get("NICE_SCRIPT_WORKDIR", Path(__file__).resolve().parent)).resolve()
TEMP_DIR = BASE_DIR / "temp"
BGM_DIR = BASE_DIR / "assets" / "bgm"
OUTPUT_DIR = BASE_DIR / "outputs"
VOICES_DIR = BASE_DIR / "assets" / "voices"

for d in [TEMP_DIR, BGM_DIR, OUTPUT_DIR, VOICES_DIR]:
    d.mkdir(parents=True, exist_ok=True)

# Uzma PK Style Customization Presets for Piper Aegis Female
# Values: (Name, length_scale, noise_scale, noise_w, ffmpeg_filters)
UZMA_PRESETS = {
    "1": (
        "Story Telling (Uzma Deep Studio)",
        1.16, 0.42, 0.60,
        "asetrate=22050*0.952,aresample=22050,"
        "equalizer=f=220:width_type=q:width=1.2:g=4.2,"
        "equalizer=f=850:width_type=q:width=1.0:g=-2.0,"
        "equalizer=f=4200:width_type=q:width=1.5:g=-3.5,"
        "equalizer=f=9500:width_type=q:width=1.0:g=1.5,"
        "acompressor=threshold=-19dB:ratio=3.2:attack=12:release=140:makeup=5.2dB"
    ),
    "2": (
        "Lecture (Clear & Composed)",
        1.05, 0.45, 0.60,
        "asetrate=22050*0.97,aresample=22050,"
        "equalizer=f=250:width_type=h:width=100:g=2.5,"
        "equalizer=f=4000:width_type=h:width=800:g=1.5,"
        "acompressor=threshold=-15dB:ratio=4:attack=5:release=80:makeup=5dB"
    ),
    "3": (
        "Sayri (Deep & Slow)",
        1.22, 0.55, 0.70,
        "asetrate=22050*0.94,aresample=22050,"
        "equalizer=f=180:width_type=h:width=140:g=4.5,"
        "equalizer=f=3000:width_type=h:width=1000:g=-3.0,"
        "aecho=0.8:0.88:40:0.25,"
        "acompressor=threshold=-20dB:ratio=3:attack=15:release=200:makeup=5dB"
    ),
    "4": (
        "Emotional (Tender & Heavy)",
        1.18, 0.60, 0.75,
        "asetrate=22050*0.95,aresample=22050,"
        "equalizer=f=200:width_type=h:width=130:g=4.0,"
        "equalizer=f=5000:width_type=h:width=1200:g=-3.5,"
        "acompressor=threshold=-22dB:ratio=2.8:attack=20:release=250:makeup=6dB"
    ),
    "5": (
        "Comedy (Peppy & Expressive)",
        0.98, 0.65, 0.85,
        "asetrate=22050*0.99,aresample=22050,"
        "equalizer=f=280:width_type=h:width=100:g=1.5,"
        "equalizer=f=3200:width_type=h:width=800:g=2.0,"
        "acompressor=threshold=-14dB:ratio=5:attack=3:release=60:makeup=4dB"
    ),
    "6": (
        "Soft Soulful Story Telling (Uzma Intimate Air)",
        1.18, 0.38, 0.58,
        "asetrate=22050*0.948,aresample=22050,"
        "equalizer=f=200:width_type=q:width=1.1:g=4.8,"
        "equalizer=f=750:width_type=q:width=1.2:g=-2.5,"
        "equalizer=f=4000:width_type=q:width=1.8:g=-4.0,"
        "equalizer=f=10000:width_type=q:width=0.8:g=2.8,"
        "aecho=0.8:0.75:32:0.12,"
        "acompressor=threshold=-21dB:ratio=2.6:attack=18:release=220:makeup=5.5dB"
    ),
}

def load_urdu_rules() -> dict:
    rule_file = BASE_DIR / "urdu.json"
    if rule_file.exists():
        try:
            return json.loads(rule_file.read_text(encoding="utf-8"))
        except Exception:
            return {}
    return {}

def clean_urdu_pronunciation(raw_text: str, rules: dict) -> str:
    cleaned = raw_text
    for pattern in sorted(rules.keys(), key=len, reverse=True):
        replacement = rules[pattern]
        cleaned = re.sub(rf"\b{re.escape(pattern)}\b", replacement, cleaned)
    return cleaned

def get_aegis_model():
    candidates = list(VOICES_DIR.glob("*aegis*.onnx")) or list(VOICES_DIR.glob("*.onnx"))
    for onnx in candidates:
        json_f = onnx.with_name(onnx.name + ".json")
        if not json_f.exists():
            json_f = onnx.with_suffix(".json")
        if json_f.exists():
            return onnx, json_f
    return None, None

def run_piper(text: str, onnx_p: Path, json_p: Path, out_path: str, l_scale: float, n_scale: float, n_w: float) -> bool:
    piper_bin = shutil.which("piper")
    base_args = [
        "-m", str(onnx_p),
        "-c", str(json_p),
        "--length_scale", str(l_scale),
        "--noise_scale", str(n_scale),
        "--noise_w", str(n_w),
        "-f", str(out_path)
    ]
    
    if piper_bin:
        cmd = [piper_bin] + base_args
    else:
        cmd = ["python", "-m", "piper"] + base_args

    try:
        res = subprocess.run(cmd, input=text, text=True, capture_output=True, timeout=180)
        return res.returncode == 0 and Path(out_path).exists() and Path(out_path).stat().st_size > 0
    except Exception:
        return False

def split_text(text: str, max_len: int = 1200):
    paragraphs = text.split("\n")
    chunks, curr = [], ""
    for p in paragraphs:
        if len(curr) + len(p) > max_len:
            if curr.strip(): chunks.append(curr.strip())
            curr = p + "\n"
        else:
            curr += p + "\n"
    if curr.strip(): chunks.append(curr.strip())
    return chunks

def main():
    print("\n" + "=" * 48)
    print("   AEGIS FEMALE -> UZMA PK AUDIO WORKSTATION   ")
    print("=" * 48)

    onnx_path, json_path = get_aegis_model()
    if not onnx_path:
        print("[x] Aegis female model nahi mila assets/voices/ me!")
        print("    Ensure ur_PK-aegis_female-medium.onnx & .json are present.")
        return
    print(f"[*] Voice Loaded: {onnx_path.name}")

    f_name = input("\nScript Name (story): ").strip() or "story"
    f_path = BASE_DIR / (f_name if f_name.endswith(".txt") else f"{f_name}.txt")
    if not f_path.exists():
        print(f"[x] '{f_path.name}' nahi mila!")
        return

    text = f_path.read_text(encoding="utf-8").strip()
    if not text:
        print("[x] Script file empty hai!")
        return

    print("\nSelect Mode:")
    for k, (name, _, _, _, _) in UZMA_PRESETS.items():
        print(f" {k}. {name}")
    mode_idx = input("Select [1-6] (1): ").strip() or "1"
    
    mode_data = UZMA_PRESETS.get(mode_idx, UZMA_PRESETS["1"])
    mode_name, l_scale, n_scale, n_w, mode_fx = mode_data
    print(f"-> Selected Preset: {mode_name}")

    out_name = input(f"\nOutput Name ({f_path.stem}.mp3): ").strip() or f"{f_path.stem}.mp3"
    out_path = OUTPUT_DIR / (Path(out_name).stem + ".mp3")

    rules = load_urdu_rules()
    if rules:
        text = clean_urdu_pronunciation(text, rules)

    chunks = split_text(text)
    print(f"\nGenerating {len(chunks)} audio segments...")

    chunk_files = []
    for i, c in enumerate(chunks, 1):
        c_path = TEMP_DIR / f"chunk_{i}.wav"
        ok = run_piper(c, onnx_path, json_path, str(c_path), l_scale, n_scale, n_w)
        if not ok:
            print(f"[x] Error at segment {i}")
            return
        print(f"  [{i}/{len(chunks)}] Synthesized")
        chunk_files.append(c_path)

    print("\nConcatenating & applying Uzma acoustic signature...")
    concat_txt = TEMP_DIR / "list.txt"
    concat_txt.write_text("\n".join([f"file '{p.resolve()}'" for p in chunk_files]), encoding="utf-8")

    raw_voice = TEMP_DIR / "raw_concat.wav"
    subprocess.run(
        ["ffmpeg", "-y", "-f", "concat", "-safe", "0", "-i", str(concat_txt), "-c:a", "pcm_s16le", str(raw_voice)],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
    )

    for p in chunk_files:
        if p.exists(): p.unlink()
    if concat_txt.exists(): concat_txt.unlink()

    master_fx = (
        f"highpass=f=75,{mode_fx},"
        "volume=1.8,alimiter=limit=0.96"
    )

    bgm = BGM_DIR / "bg_music.mp3"
    if bgm.exists():
        cmd = [
            "ffmpeg", "-y", "-i", str(raw_voice), "-i", str(bgm),
            "-filter_complex",
            f"[0:a]{master_fx}[voice];"
            f"[1:a]aloop=loop=-1:size=2e+09,volume=0.20[bg];"
            f"[voice][bg]amix=inputs=2:duration=first:dropout_transition=1[out]",
            "-map", "[out]", "-c:a", "libmp3lame", "-b:a", "192k", str(out_path)
        ]
    else:
        cmd = [
            "ffmpeg", "-y", "-i", str(raw_voice),
            "-af", master_fx,
            "-c:a", "libmp3lame", "-b:a", "192k", str(out_path)
        ]

    subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    if raw_voice.exists(): raw_voice.unlink()

    if out_path.exists() and out_path.stat().st_size > 0:
        mb = out_path.stat().st_size / (1024 * 1024)
        print(f"\n[✓] Render Complete: {out_path.name} ({mb:.2f} MB)")
        print(f"Path: {out_path}\n")
    else:
        print("\n[x] FFmpeg post-processing failed.")

if __name__ == "__main__":
    main()
