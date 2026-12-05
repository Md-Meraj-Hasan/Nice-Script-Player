import os
import re
import json
import asyncio
import unicodedata
import subprocess
from pathlib import Path
import wave
import math
from PIL import Image, ImageDraw, ImageFont, ImageFilter
import edge_tts

# -------------------------------------------------------------
# DIRECTORY SETUP
# -------------------------------------------------------------
BASE_DIR = Path(os.environ.get("NICE_SCRIPT_WORKDIR", Path(__file__).resolve().parent)).resolve()
TEMP_DIR = BASE_DIR / "temp"
OUTPUT_DIR = BASE_DIR / "outputs"

# Resolve media assets from either the connected Assets root or assets subfolder.
_REQUIRED_IMAGES = ("male_1.png", "male_2.png", "female_1.png", "female_2.png", "background.png")
_ASSET_CANDIDATES = [BASE_DIR / "assets", BASE_DIR / "Assets", BASE_DIR]
def _asset_match_count(folder: Path) -> int:
    try:
        names = {p.name.casefold() for p in folder.iterdir() if p.is_file()}
        return sum(name.casefold() in names for name in _REQUIRED_IMAGES)
    except OSError:
        return 0

ASSETS_DIR = max(_ASSET_CANDIDATES, key=_asset_match_count)
if _asset_match_count(ASSETS_DIR) == 0:
    ASSETS_DIR = BASE_DIR / "assets"

def asset_path(name: str) -> Path:
    direct = ASSETS_DIR / name
    if direct.exists():
        return direct
    try:
        wanted = name.casefold()
        for item in ASSETS_DIR.iterdir():
            if item.name.casefold() == wanted:
                return item
    except OSError:
        pass
    return direct

BGM_DIR = asset_path("bgm")
SCENES_DIR = asset_path("scenes")
JSON_FILE = BASE_DIR / "urdu_fixes.json"

for d in [TEMP_DIR, OUTPUT_DIR, ASSETS_DIR, BGM_DIR, SCENES_DIR]:
    d.mkdir(parents=True, exist_ok=True)

print(f"[ASSETS] Image folder: {ASSETS_DIR}")
_missing_images = [name for name in _REQUIRED_IMAGES if not asset_path(name).is_file()]
if _missing_images:
    print("[ASSETS WARNING] Missing image files: " + ", ".join(_missing_images))

WIDTH, HEIGHT = 1080, 1920
SAMPLE_RATE = 24000
FPS = 25

# Keep Edge-TTS requests spaced out; transient service throttling is handled
# by retrying only the failed segment (never replaying completed lines).
TTS_REQUEST_COUNT = 0
TTS_MAX_ATTEMPTS = 3
TTS_REQUEST_TIMEOUT = 45

VOICE_PROFILES = {
    "urdu": {
        "asad": {"ur": "ur-PK-AsadNeural", "ar": "ar-SA-HamedNeural", "ur_rate": "-12%", "ar_rate": "-20%", "pitch": "+0Hz", "vol": "+100%"},
        "uzma": {"ur": "ur-PK-UzmaNeural", "ar": "ar-SA-ZariyahNeural", "ur_rate": "-10%", "ar_rate": "-20%", "pitch": "+0Hz", "vol": "+100%"}
    },
    "hindi": {
        "asad": {"ur": "hi-IN-MadhurNeural", "ar": "hi-IN-MadhurNeural", "ur_rate": "-12%", "ar_rate": "+0%", "pitch": "+0Hz", "vol": "+100%"},
        "uzma": {"ur": "hi-IN-SwaraNeural", "ar": "hi-IN-SwaraNeural", "ur_rate": "-10%", "ar_rate": "+0%", "pitch": "+0Hz", "vol": "+100%"}
    }
}

ALL_DIACRITICS = re.compile(r'[\u064B-\u065F\u0670\u06D6-\u06ED\u200c\u200d\u200e\u200f\ufeff]')

# -------------------------------------------------------------
# TEXT PROCESSING & FONTS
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
    cleaned = re.sub(r'[ \t]+', ' ', cleaned).strip()
    return cleaned

def split_into_safe_tts_chunks(text: str, max_chars: int = 1200):
    """Keep each Edge-TTS WebSocket request safely below long-text limits."""
    text = text.strip()
    if not text:
        return []
    chunks = []
    current = ""
    # Prefer sentence boundaries, then word boundaries for oversized sentences.
    pieces = re.split(r'(?<=[۔؟!。.!?])\s+|\n+', text)
    for piece in pieces:
        piece = piece.strip()
        if not piece:
            continue
        if len(piece) > max_chars:
            words = piece.split()
            for word in words:
                candidate = (current + " " + word).strip()
                if len(candidate) > max_chars and current:
                    chunks.append(current)
                    current = word
                else:
                    current = candidate
        else:
            candidate = (current + " " + piece).strip()
            if len(candidate) > max_chars and current:
                chunks.append(current)
                current = piece
            else:
                current = candidate
    if current:
        chunks.append(current)
    return chunks


def split_into_bracket_segments(text: str):
    parts = re.split(r'(\{.*?\})', text, flags=re.DOTALL)
    segments = []
    for part in parts:
        cleaned = part.strip()
        if not cleaned:
            continue
        if cleaned.startswith("{") and cleaned.endswith("}"):
            body, lang = cleaned[1:-1].strip(), "ar"
        else:
            body, lang = cleaned, "ur"
        for chunk in split_into_safe_tts_chunks(body, max_chars=1200):
            if chunk:
                segments.append((chunk, lang))
    return segments

def wrap_text_by_pixels(text: str, font: ImageFont.FreeTypeFont, max_pixel_width: int) -> list:
    words = text.strip().split()
    if not words:
        return []
    lines = []
    current_line = []
    
    dummy_img = Image.new("RGBA", (1, 1))
    draw = ImageDraw.Draw(dummy_img)

    for word in words:
        test_line = " ".join(current_line + [word])
        bbox = draw.textbbox((0, 0), test_line, font=font)
        w = bbox[2] - bbox[0]
        if w <= max_pixel_width or not current_line:
            current_line.append(word)
        else:
            lines.append(" ".join(current_line))
            current_line = [word]

    if current_line:
        lines.append(" ".join(current_line))
    return lines

def get_font(size: int):
    candidates = [
        str(asset_path("fonts") / "hindi.ttf"),
        str(asset_path("fonts") / "urdu.ttf"),
        "/usr/share/fonts/truetype/noto/NotoSansDevanagari-Bold.ttf",
        "/usr/share/fonts/truetype/noto/NotoSansDevanagari-Regular.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/system/fonts/NotoSansDevanagari-Bold.ttf",
        "/system/fonts/Roboto-Regular.ttf"
    ]
    for p in candidates:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                continue
    return ImageFont.load_default()

def get_audio_duration(file_path: Path) -> float:
    cmd = ["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "default=noprint_wrappers=1:nokey=1", str(file_path)]
    res = subprocess.run(cmd, capture_output=True, text=True)
    try: 
        return float(res.stdout.strip())
    except ValueError: 
        return 0.0

def read_lines_from_file(f_input: str) -> list:
    f_path = Path(f_input)
    if not f_path.is_absolute():
        f_path = BASE_DIR / f_input
    if not f_path.exists():
        if (BASE_DIR / f"{f_input}.txt").exists(): 
            f_path = BASE_DIR / f"{f_input}.txt"
        else: 
            return None
    raw_text = f_path.read_text(encoding="utf-8")
    return [l.strip() for l in raw_text.splitlines() if l.strip()]

# -------------------------------------------------------------
# AUTO SCENE IMAGE FINDER
# -------------------------------------------------------------
def get_scene_image_for_line(line_idx: int) -> Path:
    exts = [".png", ".jpg", ".jpeg", ".webp"]
    patterns = [
        f"{line_idx}",
        f"{line_idx:02d}",
        f"{line_idx:03d}",
        f"scene_{line_idx}",
        f"scene_{line_idx:02d}",
        f"img{line_idx}",
        f"img{line_idx:02d}",
        f"img{line_idx:03d}",
    ]
    
    for p in patterns:
        for ext in exts:
            check_path = SCENES_DIR / f"{p}{ext}"
            if check_path.exists():
                return check_path
    return None

# -------------------------------------------------------------
# AUDIO SYNTHESIS & MASTERING (PAUSES FOR BOTH M/F)
# -------------------------------------------------------------
async def synthesize_segment(text: str, voice_code: str, rate: str, pitch: str, volume: str, out_path: str) -> bool:
    """Synthesize one segment; retry only this segment on transient Edge-TTS failures."""
    global TTS_REQUEST_COUNT
    padded_text = text.strip()
    if not padded_text:
        return False

    target = Path(out_path)
    last_error = None
    for attempt in range(1, TTS_MAX_ATTEMPTS + 1):
        # A little more spacing avoids sending a burst of WebSocket requests.
        if TTS_REQUEST_COUNT:
            await asyncio.sleep(2.0)
        TTS_REQUEST_COUNT += 1
        target.unlink(missing_ok=True)
        try:
            print(
                f"[TTS REQUEST] attempt={attempt}/{TTS_MAX_ATTEMPTS} "
                f"voice={voice_code} chars={len(padded_text)}"
            )
            comm = edge_tts.Communicate(
                padded_text, voice_code, rate=rate, pitch=pitch, volume=volume
            )
            await asyncio.wait_for(comm.save(str(target)), timeout=TTS_REQUEST_TIMEOUT)
            if target.exists() and target.stat().st_size > 300:
                print(f"[TTS OK] voice={voice_code} bytes={target.stat().st_size}")
                return True
            size = target.stat().st_size if target.exists() else 0
            last_error = RuntimeError(f"empty audio response ({size} bytes)")
        except Exception as exc:
            last_error = exc
            print(
                f"[TTS ERROR] attempt={attempt}/{TTS_MAX_ATTEMPTS} "
                f"voice={voice_code} | {type(exc).__name__}: {exc}"
            )

        target.unlink(missing_ok=True)
        if attempt < TTS_MAX_ATTEMPTS:
            delay = 2.0 * attempt
            print(f"[TTS RETRY] retrying this segment only after {delay:.0f}s")
            await asyncio.sleep(delay)

    print(f"[TTS FAILED] segment stopped after {TTS_MAX_ATTEMPTS} attempts: {last_error}")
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

        if not f_text.strip():
            continue

        print(f"[TTS] segment={idx + 1}/{len(segments)} lang={lang} voice={target_voice}")
        ok = await synthesize_segment(f_text, target_voice, target_rate, voice_cfg["pitch"], voice_cfg["vol"], str(chunk_mp3))
        if ok:
            # Keep Edge-TTS MP3 chunks compressed; decode only once during final concat.
            temp_chunks.append(chunk_mp3)
        else:
            for p in temp_chunks:
                p.unlink(missing_ok=True)
            return False

    if not temp_chunks:
        return False

    raw_wav = TEMP_DIR / f"raw_line_{os.getpid()}.wav"
    concat_txt = TEMP_DIR / f"concat_{os.getpid()}.txt"
    concat_txt.write_text("\n".join([f"file '{p.resolve()}'" for p in temp_chunks]), encoding="utf-8")

    subprocess.run([
        "ffmpeg", "-y", "-f", "concat", "-safe", "0", "-i", str(concat_txt),
        "-c:a", "pcm_s16le", "-ar", str(SAMPLE_RATE), "-ac", "1", str(raw_wav)
    ], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    for p in temp_chunks:
        p.unlink(missing_ok=True)
    concat_txt.unlink(missing_ok=True)

    # Both voices ke pauses clear rehne ke liye relaxed silence removal threshold
    voice_filter = (
        "highpass=f=75,lowpass=f=10500,"
        "acompressor=threshold=-18dB:ratio=3:attack=10:release=100:makeup=3dB,"
        "silenceremove=stop_periods=-1:stop_duration=0.35:stop_threshold=-40dB,"
        "apad=pad_dur=0.2,"
        "volume=2.5"
    )

    subprocess.run([
        "ffmpeg", "-y", "-i", str(raw_wav),
        "-af", voice_filter,
        "-ar", str(SAMPLE_RATE), "-ac", "1", "-c:a", "pcm_s16le",
        str(out_final_wav)
    ], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    raw_wav.unlink(missing_ok=True)
    return out_final_wav.exists() and out_final_wav.stat().st_size > 0

# -------------------------------------------------------------
# GRAPHICS ENGINE
# -------------------------------------------------------------
def load_and_scale(image_path: Path, target_height: int = 980) -> Image.Image:
    if not image_path.exists():
        return Image.new("RGBA", (300, target_height), (0, 0, 0, 0))
    img = Image.open(image_path).convert("RGBA")
    aspect = img.width / img.height
    target_width = int(target_height * aspect)
    return img.resize((target_width, target_height), Image.Resampling.LANCZOS)

def get_single_speaker_frame(gender: str, mouth_open: bool, target_height: int = 980) -> Image.Image:
    if gender == "M":
        base = load_and_scale(asset_path("male_1.png"), target_height=target_height)
        if not mouth_open:
            return base

        open_img = load_and_scale(asset_path("male_2.png"), target_height=target_height)
        
        if base.size != open_img.size:
            open_img = open_img.resize(base.size, Image.Resampling.LANCZOS)
            
        w, h = base.size
        lx1, ly1 = int(w * 0.450), int(h * 0.205)
        lx2, ly2 = int(w * 0.550), int(h * 0.245)
        
        patch = open_img.crop((lx1, ly1, lx2, ly2))
        result = base.copy()
        result.paste(patch, (lx1, ly1), patch)
        return result
    else:
        base = load_and_scale(asset_path("female_1.png"), target_height=target_height)
        if not mouth_open:
            return base

        open_img = load_and_scale(asset_path("female_2.png"), target_height=target_height)
        
        if base.size != open_img.size:
            open_img = open_img.resize(base.size, Image.Resampling.LANCZOS)

        w, h = base.size
        # Keep the animated patch tightly around the lips. The previous
        # rectangle extended down into the book area, making the book appear
        # to move whenever the mouth switched between closed/open frames.
        lx1, ly1 = int(w * 0.455), int(h * 0.153)
        lx2, ly2 = int(w * 0.548), int(h * 0.190)
        patch = open_img.crop((lx1, ly1, lx2, ly2))

        # Elliptical mask confines the replacement to the mouth itself;
        # everything outside this small oval (book, hands, hijab) stays
        # pixel-identical to the closed-mouth base image.
        mask = Image.new("L", patch.size, 0)
        mask_draw = ImageDraw.Draw(mask)
        mask_draw.ellipse(
            (1, 1, max(1, patch.width - 2), max(1, patch.height - 2)),
            fill=255
        )
        mask = mask.filter(ImageFilter.GaussianBlur(radius=1.2))

        result = base.copy()
        result.paste(patch, (lx1, ly1), mask)
        return result

def build_scene_frame(gender: str, mouth_open: bool, line_idx: int, subtitle_text: str, out_path: Path):
    bg_file = asset_path("background.png")
    if bg_file.exists():
        bg = Image.open(bg_file).convert("RGBA")
        if bg.size != (WIDTH, HEIGHT):
            bg = bg.resize((WIDTH, HEIGHT), Image.Resampling.LANCZOS)
    else:
        bg = Image.new("RGBA", (WIDTH, HEIGHT), (240, 235, 225, 255))

    char_height = 980
    base_floor_y = 1780

    speaker_img = get_single_speaker_frame(gender=gender, mouth_open=mouth_open, target_height=char_height)
    
    pos_x = (WIDTH - speaker_img.width) // 2
    pos_y = base_floor_y - speaker_img.height

    bg.paste(speaker_img, (pos_x, pos_y), speaker_img)

    sub_card_top = 80
    speaker_border = (40, 190, 255) if gender == "M" else (255, 105, 180)

    scene_img_path = get_scene_image_for_line(line_idx)

    if scene_img_path:
        try:
            with Image.open(scene_img_path) as sc_img:
                sc_img = sc_img.convert("RGBA")
                orig_w, orig_h = sc_img.size

                max_w = WIDTH - 80
                scale_ratio = max_w / float(orig_w)
                new_w = max_w
                new_h = int(orig_h * scale_ratio)

                resized_sc = sc_img.resize((new_w, new_h), Image.Resampling.LANCZOS)

                mask = Image.new("L", (new_w, new_h), 0)
                mask_draw = ImageDraw.Draw(mask)
                mask_draw.rounded_rectangle([0, 0, new_w, new_h], radius=22, fill=255)

                pos_x_sc = (WIDTH - new_w) // 2
                pos_y_sc = sub_card_top

                bg.paste(resized_sc, (pos_x_sc, pos_y_sc), mask)

                draw = ImageDraw.Draw(bg)
                draw.rounded_rectangle(
                    [pos_x_sc, pos_y_sc, pos_x_sc + new_w, pos_y_sc + new_h],
                    radius=22, outline=speaker_border, width=5
                )
        except Exception:
            pass
    else:
        val = str(subtitle_text).strip() if subtitle_text is not None else ""
        is_blank = (val.lower() in ["none", "blank", "-", "nil", "empty", "no"]) or (len(val) == 0)

        if not is_blank:
            draw = ImageDraw.Draw(bg)
            font_sub = get_font(48)
            box_width = WIDTH - 80
            box_left = 40
            max_sub_w = WIDTH - 160
            sub_lines = wrap_text_by_pixels(val, font_sub, max_sub_w)
            
            if sub_lines:
                line_h = 70
                total_sub_h = len(sub_lines) * line_h

                draw.rounded_rectangle(
                    [box_left, sub_card_top - 15, box_left + box_width, sub_card_top + total_sub_h + 18],
                    radius=22, fill=(15, 20, 28, 235), outline=speaker_border, width=4
                )

                curr_y = sub_card_top
                for s_line in sub_lines:
                    bbox = draw.textbbox((0, 0), s_line, font=font_sub)
                    w = bbox[2] - bbox[0]
                    x_pos_txt = (WIDTH - w) // 2
                    draw.text((x_pos_txt, curr_y), s_line, font=font_sub, fill=(255, 255, 255), stroke_width=3, stroke_fill=(0, 0, 0))
                    curr_y += line_h

    bg.convert("RGB").save(out_path)

# -------------------------------------------------------------
# LIP-SYNC ENGINE (TUNED FOR FEMALE + MALE PAUSES)
# -------------------------------------------------------------
def analyze_voice_for_lipsync(wav_path, fps=25, gender="M"):
    try:
        with wave.open(str(wav_path), "rb") as wf:
            channels = wf.getnchannels()
            sample_rate = wf.getframerate()
            sample_width = wf.getsampwidth()
            frame_count = wf.getnframes()
            raw = wf.readframes(frame_count)

        if sample_width != 2:
            return []

        samples = [int.from_bytes(raw[i:i + 2], byteorder="little", signed=True) for i in range(0, len(raw), 2)]
        if channels > 1:
            samples = [sum(samples[i:i + channels]) / channels for i in range(0, len(samples), channels)]

        duration = len(samples) / float(sample_rate)
        total_frames = max(1, math.ceil(duration * fps))
        window_samples = max(1, int(sample_rate * 0.040))
        half_window = window_samples // 2

        energies = []
        for frame_no in range(total_frames):
            center = int(frame_no * sample_rate / fps)
            start = max(0, center - half_window)
            end = min(len(samples), center + half_window)
            if end <= start:
                rms = 0.0
            else:
                chunk = samples[start:end]
                mean_square = sum(float(x) * float(x) for x in chunk) / len(chunk)
                rms = math.sqrt(mean_square)
            energies.append(rms)

        if not energies:
            return []

        db_values = []
        for rms in energies:
            if rms <= 1.0:
                db = -80.0
            else:
                db = 20.0 * math.log10(rms / 32768.0)
                db = max(-80.0, min(0.0, db))
            db_values.append(db)

        sorted_db = sorted(db_values)
        n = len(sorted_db)

        p25 = sorted_db[int((n - 1) * 0.25)]
        p70 = sorted_db[int((n - 1) * 0.70)]
        silence_threshold = min(max(-50.0, p25 + 3.0), -30.0)
        if gender == "F":
            # Use the actual level of this voice recording. The previous
            # fixed high threshold (-14 to -8.5 dB) was too strict for normal
            # female Urdu/Arabic TTS and could leave the mouth closed for an
            # entire sentence. Keep hysteresis so the mouth does not flicker.
            open_threshold = max(
                -42.0,
                min(silence_threshold + 4.0, p70 - 3.0, -18.0)
            )
            close_threshold = open_threshold - 3.5
            states = []
            is_open = False
            for db in db_values:
                if not is_open and db >= open_threshold:
                    is_open = True
                elif is_open and db < close_threshold:
                    is_open = False
                states.append(1 if is_open else 0)

            # Remove isolated one-frame changes while retaining short syllables.
            for i in range(1, len(states) - 1):
                if states[i - 1] == states[i + 1] and states[i] != states[i - 1]:
                    states[i] = states[i - 1]
        else:
            # Preserve the existing male lip-sync response.
            open_threshold = min(max(silence_threshold + 3.0, p70 - 2.0), -16.0)
            raw_states = [0 if db < open_threshold else 1 for db in db_values]
            states = raw_states[:]
            for i in range(1, len(states) - 1):
                if states[i - 1] == states[i + 1] and states[i] != states[i - 1]:
                    states[i] = states[i - 1]

        for k in range(max(0, len(states) - 10), len(states)):
            states[k] = 0

        return states
    except Exception:
        return []

def create_scene_video_fast(speech_wav, frame_closed, frame_open, speech_dur, out_video, gender="M"):
    states = analyze_voice_for_lipsync(speech_wav, fps=FPS, gender=gender)
    if not states:
        return False

    timeline_file = TEMP_DIR / f"lip_{os.getpid()}_{Path(out_video).stem}.txt"
    frame_files = {0: Path(frame_closed), 1: Path(frame_open)}

    lines = []
    current, count = states[0], 1
    for state in states[1:]:
        if state == current:
            count += 1
        else:
            duration = count / float(FPS)
            lines.append(f"file '{frame_files[current].resolve()}'")
            lines.append(f"duration {duration:.6f}")
            current, count = state, 1

    duration = count / float(FPS)
    lines.append(f"file '{frame_files[current].resolve()}'")
    lines.append(f"duration {duration:.6f}")
    
    lines.append(f"file '{frame_files[0].resolve()}'")
    lines.append("duration 0.100000")
    lines.append(f"file '{frame_files[0].resolve()}'")

    timeline_file.write_text("\n".join(lines), encoding="utf-8")

    cmd = [
        "ffmpeg", "-y",
        "-f", "concat", "-safe", "0", "-i", str(timeline_file),
        "-i", str(speech_wav),
        # Android FFmpeg has no libx264/preset support; use native MPEG-4.
        "-c:v", "mpeg4",
        "-q:v", "5",
        "-pix_fmt", "yuv420p",
        "-c:a", "aac",
        "-b:a", "192k",
        "-shortest",
        "-r", str(FPS),
        "-threads", "0",
        str(out_video)
    ]

    res = subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    timeline_file.unlink(missing_ok=True)
    return res.returncode == 0 and out_video.exists()

# -------------------------------------------------------------
# MAIN PIPELINE
# -------------------------------------------------------------
def main():
    print("\n" + "-->" * 11)
    print("***SINGLE SPEAKER SHORTS CREATOR*** ")
    print("-->" * 11)

    lang_choice = input("Select Language [1=Hindi, 2=Urdu]: ").strip() or "2"
    lang_key = "urdu" if lang_choice == "2" else "hindi"
    selected_voices = VOICE_PROFILES[lang_key]

    gender_choice = input("Select Narrator Gender [1=Male, 2=Female]: ").strip() or "1"
    speaker_gender = "M" if gender_choice != "2" else "F"
    v_cfg = selected_voices["asad"] if speaker_gender == "M" else selected_voices["uzma"]

    f_speech = input("Enter Voice Script: ").strip()
    speech_lines = read_lines_from_file(f_speech)
    if not speech_lines:
        print(f"[x] File Missing ya empty --> '{f_speech}'")
        return

    f_sub = input("Enter Subtitles File: ").strip()
    subtitle_lines = []
    if f_sub:
        raw_v = read_lines_from_file(f_sub)
        if raw_v:
            subtitle_lines = raw_v

    final_subtitles = []
    for idx, s_text in enumerate(speech_lines):
        if idx < len(subtitle_lines) and subtitle_lines[idx].strip():
            final_subtitles.append(subtitle_lines[idx].strip())
        else:
            # No subtitle supplied for this line: do not draw a fallback speech-text box.
            final_subtitles.append("")

    default_out = f"{Path(f_speech).stem}_single.mp4"
    out_name = input(f"Output Video     ({default_out}): ").strip() or default_out
    out_final = OUTPUT_DIR / (Path(out_name).stem + ".mp4")

    print(f"\n[1/2] Processing {len(speech_lines)} Lines (Narrator: {'Male' if speaker_gender == 'M' else 'Female'})...")

    async def process_all_lines():
        scene_videos = []
        for i, (s_line, sub_text) in enumerate(zip(speech_lines, final_subtitles), 1):
            c_audio = TEMP_DIR / f"speech_{i:03d}.wav"
            ok = await generate_dialogue_audio(s_line, v_cfg, c_audio)
            if not ok:
                print(f"[x] Voice synthesis failed at line {i}")
                return None

            speech_dur = get_audio_duration(c_audio)
            if speech_dur <= 0:
                print(f"[x] Invalid audio duration at line {i}")
                return None

            f_closed = TEMP_DIR / f"frame_{i}_0.png"
            f_open = TEMP_DIR / f"frame_{i}_1.png"
            build_scene_frame(speaker_gender, mouth_open=False, line_idx=i, subtitle_text=sub_text, out_path=f_closed)
            build_scene_frame(speaker_gender, mouth_open=True, line_idx=i, subtitle_text=sub_text, out_path=f_open)

            seg_vid = TEMP_DIR / f"scene_{i}.mp4"
            ok = create_scene_video_fast(c_audio, f_closed, f_open, speech_dur, seg_vid, gender=speaker_gender)
            f_closed.unlink(missing_ok=True)
            f_open.unlink(missing_ok=True)
            c_audio.unlink(missing_ok=True)

            if not ok:
                print(f"[x] Scene creation failed at line {i}")
                return None

            scene_videos.append(seg_vid)
            matched_img = get_scene_image_for_line(i)
            sub_clean = (sub_text or "").strip().lower()
            if matched_img:
                vis_type = f"Scene Img ({matched_img.name})"
            elif sub_clean in ["none", "blank", "-", "nil", "empty", "no"] or not sub_clean:
                vis_type = "Blank (Clean)"
            else:
                vis_type = "Subtitle (Text)"
            print(f"  [{i:02d}/{len(speech_lines):02d}] {'Male' if speaker_gender == 'M' else 'Female':<6} | {vis_type:<22} -> Dur: {speech_dur:.2f}s | Done")
        return scene_videos

    # IMPORTANT: keep one asyncio event loop alive for the whole 13-line job.
    # The old code called asyncio.run() once per line, repeatedly tearing down
    # the loop/session lifecycle used by aiohttp/websockets.
    scene_videos = asyncio.run(process_all_lines())
    if not scene_videos or len(scene_videos) != len(speech_lines):
        return

    print("\n[2/2] Stitching All Synchronized Scenes...")
    video_concat_txt = TEMP_DIR / "video_list.txt"
    video_concat_txt.write_text("\n".join([f"file '{p.resolve()}'" for p in scene_videos]), encoding="utf-8")

    bgm_file = BGM_DIR / "my_music.mp3"
    if bgm_file.exists():
        print(f"  [+] Mixing Background Music: {bgm_file.name}")
        cmd_final = [
            "ffmpeg", "-y",
            "-f", "concat", "-safe", "0", "-i", str(video_concat_txt),
            "-stream_loop", "-1", "-i", str(bgm_file),
            "-filter_complex",
            "[1:a]volume=0.20[bg];[0:a][bg]amix=inputs=2:duration=first:dropout_transition=0:weights='1 1':normalize=0[aout]",
            "-map", "0:v",
            "-map", "[aout]",
            "-c:v", "copy",
            "-c:a", "aac",
            "-b:a", "192k",
            "-shortest",
            str(out_final)
        ]
    else:
        cmd_final = [
            "ffmpeg", "-y",
            "-f", "concat", "-safe", "0", "-i", str(video_concat_txt),
            "-c", "copy",
            str(out_final)
        ]
    
    subprocess.run(cmd_final, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    for p in scene_videos:
        p.unlink(missing_ok=True)
    video_concat_txt.unlink(missing_ok=True)

    if out_final.exists() and out_final.stat().st_size > 0:
        mb = out_final.stat().st_size / (1024 * 1024)
        print(f"\n[✓] Render Successful: {out_final.name} ({mb:.2f} MB)")
        print(f"Location: {out_final}\n")
    else:
        print("\n[x] Rendering failed.")

if __name__ == "__main__":
    main()

