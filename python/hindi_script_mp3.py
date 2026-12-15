import os
import asyncio
import subprocess
from pathlib import Path
import edge_tts

BASE_DIR = Path(os.environ.get("NICE_SCRIPT_WORKDIR", Path(__file__).resolve().parent)).resolve()
TEMP_DIR = BASE_DIR / "temp"
BGM_DIR = BASE_DIR / "assets" / "bgm"
OUTPUT_DIR = BASE_DIR / "outputs"

for d in [TEMP_DIR, BGM_DIR, OUTPUT_DIR]:
    d.mkdir(parents=True, exist_ok=True)

# Tone Presets: (Label, Voice Code, Default Pitch)
EDGE_VOICES = {
    "1": ("Male Lecture (Hindi)",        "hi-IN-MadhurNeural", "-1Hz"),
    "2": ("Female Lecture (Hindi)",      "hi-IN-SwaraNeural",  "+1Hz"),
    "3": ("Male Speech (Hindi)",         "hi-IN-MadhurNeural", "+2Hz"),
    "4": ("Female Speech (Hindi)",       "hi-IN-SwaraNeural",  "+3Hz"),
    "5": ("Male Explanation (Hindi)",    "hi-IN-MadhurNeural", "+0Hz"),
    "6": ("Female Explanation (Hindi)",  "hi-IN-SwaraNeural",  "+0Hz"),
    "7": ("Male Story Telling (Hindi)",  "hi-IN-MadhurNeural", "-3Hz"),
    "8": ("Female Story Telling (Hindi)","hi-IN-SwaraNeural",  "-2Hz"),
}

# Speed Options
SPEED_OPTIONS = {
    "1": ("Slow",         "-15%"),
    "2": ("Normal",       "+0%"),
    "3": ("Medium Speed", "+8%"),
    "4": ("Fast",         "+20%")
}

# Background Music Volume Options
BGM_VOL_OPTIONS = {
    "1": ("Normal (Subtle)", "0.15"),
    "2": ("Medium",          "0.25"),
    "3": ("High",            "0.40")
}

# Echo Presets (delay in ms | decay feedback)
ECHO_OPTIONS = {
    "1": ("None / Off", ""),
    "2": ("Normal",     ",aecho=0.8:0.88:60:0.25"),
    "3": ("Medium",     ",aecho=0.8:0.88:90|180:0.35|0.25"),
    "4": ("High",       ",aecho=0.8:0.9:120|250:0.5|0.35")
}

async def run_edge(text: str, code: str, rate: str, pitch: str, out_path: str) -> bool:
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

def split_text(text: str, max_len: int = 1500):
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
    print("\n[ TTS STUDIO - HINDI SCRIPT MP3 ]")
    
    # Script file selection
    f_name = input("Script Name (story): ").strip() or "story"
    f_path = BASE_DIR / (f_name if f_name.endswith(".txt") else f"{f_name}.txt")
    
    if not f_path.exists():
        print(f"[x] '{f_path.name}' nahi mila!")
        return

    text = f_path.read_text(encoding="utf-8").strip()
    if not text:
        print("[x] Script file empty hai!")
        return

    print("\n--- Hindi Voice Options ---")
    for k, (name, _, _) in EDGE_VOICES.items():
        print(f" {k}. {name}")
    v_idx = input("Select Voice Style [1-8] (1): ").strip() or "1"
    voice_info = EDGE_VOICES.get(v_idx, EDGE_VOICES["1"])

    print("\n--- Speed Options ---")
    for k, (s_name, _) in SPEED_OPTIONS.items():
        print(f" {k}. {s_name}")
    s_idx = input("Select Speed [1-4] (2): ").strip() or "2"
    speed_info = SPEED_OPTIONS.get(s_idx, SPEED_OPTIONS["2"])

    selected_voice = voice_info
    selected_rate = speed_info[1]
    selected_pitch = voice_info[2]

    print(f"-> Selected Voice: {voice_info[0]} | Speed: {speed_info[0]}")

    # Echo Selection
    print("\n--- Echo Effect Options ---")
    for k, (e_name, _) in ECHO_OPTIONS.items():
        print(f" {k}. {e_name}")
    e_idx = input("Select Echo [1-4] (1): ").strip() or "1"
    echo_filter = ECHO_OPTIONS.get(e_idx, ECHO_OPTIONS["1"])[1]

    # BGM Selection
    bgm = BGM_DIR / "bg_music.mp3"
    bgm_gain = "0.20"
    if bgm.exists():
        print("\n--- Background Music Volume ---")
        for k, (b_name, _) in BGM_VOL_OPTIONS.items():
            print(f" {k}. {b_name}")
        b_idx = input("Select BGM Volume [1-3] (1): ").strip() or "1"
        bgm_gain = BGM_VOL_OPTIONS.get(b_idx, BGM_VOL_OPTIONS["1"])[1]

    out_name = input(f"\nOutput Name ({f_path.stem}.mp3): ").strip() or f"{f_path.stem}.mp3"
    out_path = OUTPUT_DIR / (Path(out_name).stem + ".mp3")

    # Processing
    chunks = split_text(text)
    print(f"\nProcessing {len(chunks)} chunks...")

    chunk_files = [TEMP_DIR / f"c_{i}.wav" for i in range(1, len(chunks) + 1)]

    _, code, _ = selected_voice

    async def generate_online_chunks():
        for i, (chunk, c_path) in enumerate(zip(chunks, chunk_files), 1):
            if not await run_edge(chunk, code, selected_rate, selected_pitch, str(c_path)):
                print(f"[x] Error in Part {i}")
                return False
            print(f"✓ Part {i}/{len(chunks)}")
        return True

    # Keep one event loop alive for the complete script instead of recreating it per chunk.
    if not asyncio.run(generate_online_chunks()):
        return

    # Audio Concat & FX
    print("Merging & Applying FX...")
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

    # Voice FX chain with Dynamic Echo
    base_voice_fx = (
        "highpass=f=80,lowpass=f=11000,"
        "acompressor=threshold=-16dB:ratio=4:attack=5:release=80:makeup=6dB,"
        "volume=5.0,alimiter=limit=0.95"
    )
    voice_fx = f"{base_voice_fx}{echo_filter}"

    if bgm.exists():
        cmd = [
            "ffmpeg", "-y", "-i", str(raw_voice), "-stream_loop", "-1", "-i", str(bgm),
            "-filter_complex",
            f"[0:a]{voice_fx}[v];[1:a]volume={bgm_gain}[bg];[v][bg]amix=inputs=2:duration=first:dropout_transition=0[out]",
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
        print(f"\n[✓] Done: {out_path.name} ({mb:.2f} MB)")
        print(f"Path: {out_path}")
    else:
        print("\n[x] Merge failed.")

if __name__ == "__main__":
    main()
