import os
import re
import json
import asyncio
import unicodedata
import subprocess
from pathlib import Path
import wave
import math
from PIL import Image, ImageDraw, ImageFont
import arabic_reshaper
from bidi.algorithm import get_display
import edge_tts

# -------------------------------------------------------------
# DIRECTORY SETUP
# -------------------------------------------------------------
BASE_DIR = Path(os.environ.get("NICE_SCRIPT_WORKDIR", Path(__file__).resolve().parent)).resolve()
TEMP_DIR = BASE_DIR / "temp"
OUTPUT_DIR = BASE_DIR / "outputs"

# Android copies the connected phone Assets folder into BASE_DIR. Depending
# on the user's folder layout, images may be directly in BASE_DIR, in
# BASE_DIR/assets, or in BASE_DIR/Assets. Pick the directory containing the
# actual character artwork instead of silently rendering blank characters.
_REQUIRED_CHARACTER_IMAGES = (
    "m_speaking_1.png", "m_speaking_2.png", "m_listening.png",
    "f_speaking_1.png", "f_speaking_2.png", "f_listening.png",
    "background.png",
)
_ASSET_CANDIDATES = [BASE_DIR / "assets", BASE_DIR / "Assets", BASE_DIR]
def _image_match_count(folder: Path) -> int:
    try:
        names = {p.name.casefold() for p in folder.iterdir() if p.is_file()}
        return sum(name.casefold() in names for name in _REQUIRED_CHARACTER_IMAGES)
    except OSError:
        return 0

ASSETS_DIR = max(_ASSET_CANDIDATES, key=_image_match_count)
if _image_match_count(ASSETS_DIR) == 0:
    ASSETS_DIR = BASE_DIR / "assets"

def asset_path(name: str) -> Path:
    direct = ASSETS_DIR / name
    if direct.is_file():
        return direct
    try:
        wanted = name.casefold()
        for item in ASSETS_DIR.iterdir():
            if item.is_file() and item.name.casefold() == wanted:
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
_missing_character_images = [name for name in _REQUIRED_CHARACTER_IMAGES if not asset_path(name).is_file()]
if _missing_character_images:
    print("[ASSETS WARNING] Missing image files: " + ", ".join(_missing_character_images))
else:
    print("[ASSETS] All 7 character/background images found.")

WIDTH, HEIGHT = 1080, 1920
SAMPLE_RATE = 24000
FPS = 25

VOICE_PROFILES = {
    "urdu": {
        "asad": {"ur": "ur-PK-AsadNeural", "ar": "ar-SA-HamedNeural", "ur_rate": "-5%", "ar_rate": "-20%", "pitch": "+0Hz", "vol": "+100%"},
        "uzma": {"ur": "ur-PK-UzmaNeural", "ar": "ar-SA-ZariyahNeural", "ur_rate": "-5%", "ar_rate": "-20%", "pitch": "+0Hz", "vol": "+100%"}
    },
    "hindi": {
        "asad": {"ur": "hi-IN-MadhurNeural", "ar": "hi-IN-MadhurNeural", "ur_rate": "-5%", "ar_rate": "+0%", "pitch": "+0Hz", "vol": "+100%"},
        "uzma": {"ur": "hi-IN-SwaraNeural", "ar": "hi-IN-SwaraNeural", "ur_rate": "-5%", "ar_rate": "+0%", "pitch": "+0Hz", "vol": "+100%"}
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
    if cleaned and cleaned[-1] not in ['.', '!', '?', '۔', '।']:
        cleaned += ' ۔'
    return cleaned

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

def is_urdu_text(text: str) -> bool:
    return any("\\u0600" <= ch <= "\\u06FF" or "\\u0750" <= ch <= "\\u077F" or "\\u08A0" <= ch <= "\\u08FF" for ch in text)


def shape_subtitle_text(text: str) -> str:
    """Shape Urdu/Arabic glyphs and reorder them for Pillow's left-to-right drawing."""
    if not is_urdu_text(text):
        return text
    try:
        return get_display(arabic_reshaper.reshape(text))
    except Exception as exc:
        print(f"[SUBTITLE WARNING] Urdu shaping failed: {exc}")
        return text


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
        rendered = shape_subtitle_text(test_line)
        bbox = draw.textbbox((0, 0), rendered, font=font)
        width = bbox[2] - bbox[0]
        if width <= max_pixel_width or not current_line:
            current_line.append(word)
        else:
            lines.append(" ".join(current_line))
            current_line = [word]

    if current_line:
        lines.append(" ".join(current_line))
    return lines


def get_font(size: int, text: str):
    if is_urdu_text(text):
        candidates = [
            str(asset_path("fonts") / "urdu.ttf"),
            "/system/fonts/NotoNaskhArabic-Regular.ttf",
            "/system/fonts/NotoSansArabic-Regular.ttf",
        ]
    else:
        candidates = [
            str(asset_path("fonts") / "hindi.ttf"),
            "/system/fonts/NotoSansDevanagari-Regular.ttf",
            "/system/fonts/Roboto-Regular.ttf",
        ]

    for p in candidates:
        if os.path.isfile(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception as exc:
                print(f"[FONT WARNING] Could not load {p}: {exc}")
    print("[FONT WARNING] No matching subtitle font found; using Pillow default.")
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
# AUDIO SYNTHESIS & MASTERING
# -------------------------------------------------------------
async def synthesize_segment(text: str, voice_code: str, rate: str, pitch: str, volume: str, out_path: str) -> bool:
    for attempt in range(3):
        try:
            # FIX 1: Explicit Urdu sentence closure add ki gayi hai taaki engine aakhri words drop na kare
            stripped = text.strip()
            punct = "۔ " if not stripped.endswith(('.', '!', '?', '۔', '।')) else " "
            padded_text = f"{stripped}{punct} "
            
            comm = edge_tts.Communicate(padded_text, voice_code, rate=rate, pitch=pitch, volume=volume)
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

        if not f_text.strip():
            continue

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

    # FIX 2: Buffer audio padding ko 0.6s se badha kar 1.0s kiya gaya hai taaki trailing syllables na katein
    voice_filter = (
        "highpass=f=75,lowpass=f=10500,"
        "acompressor=threshold=-18dB:ratio=3:attack=10:release=100:makeup=3dB,"
        "apad=pad_dur=1.0,"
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
# GRAPHICS ENGINE (PRIMARY IMAGE OVER SUBTITLE)
# -------------------------------------------------------------
def load_and_scale(image_path: Path, target_height: int = 860, flip: bool = False) -> Image.Image:
    if not image_path.exists():
        return Image.new("RGBA", (300, target_height), (0, 0, 0, 0))
    img = Image.open(image_path).convert("RGBA")
    aspect = img.width / img.height
    target_width = int(target_height * aspect)
    resized = img.resize((target_width, target_height), Image.Resampling.LANCZOS)
    if flip:
        resized = resized.transpose(Image.FLIP_LEFT_RIGHT)
    return resized

def get_strict_speaker_frame(speaker: str, mouth_open: bool, target_height: int = 860) -> Image.Image:
    if speaker == "M":
        base = load_and_scale(asset_path("m_speaking_1.png"), target_height=target_height, flip=False)
        if mouth_open:
            return base

        closed_img = load_and_scale(asset_path("m_speaking_2.png"), target_height=target_height, flip=False)
        w, h = base.size
        lx1, ly1, lx2, ly2 = int(w * 0.44), int(h * 0.208), int(w * 0.54), int(h * 0.252)
        patch = closed_img.crop((lx1, ly1, lx2, ly2))
        
        result = base.copy()
        result.paste(patch, (lx1, ly1), patch)
        return result
    else:
        base = load_and_scale(asset_path("f_speaking_1.png"), target_height=target_height, flip=False)
        if mouth_open:
            return base

        closed_img = load_and_scale(asset_path("f_speaking_2.png"), target_height=target_height, flip=False)
        w, h = base.size
        lx1, ly1, lx2, ly2 = int(w * 0.48), int(h * 0.178), int(w * 0.60), int(h * 0.222)
        patch = closed_img.crop((lx1, ly1, lx2, ly2))

        result = base.copy()
        result.paste(patch, (lx1, ly1), patch)
        return result

def build_scene_frame(speaker: str, mouth_open: bool, line_idx: int, subtitle_text: str, out_path: Path):
    bg_file = asset_path("background.png")
    if bg_file.exists():
        bg = Image.open(bg_file).convert("RGBA")
        if bg.size != (WIDTH, HEIGHT):
            bg = bg.resize((WIDTH, HEIGHT), Image.Resampling.LANCZOS)
    else:
        bg = Image.new("RGBA", (WIDTH, HEIGHT), (240, 235, 225, 255))

    char_height = 860
    base_floor_y = 1720

    if speaker == "M":
        m_img = get_strict_speaker_frame(speaker="M", mouth_open=mouth_open, target_height=char_height)
        f_img = load_and_scale(asset_path("f_listening.png"), target_height=char_height, flip=False)
    else:
        m_img = load_and_scale(asset_path("m_listening.png"), target_height=char_height, flip=False)
        f_img = get_strict_speaker_frame(speaker="F", mouth_open=mouth_open, target_height=char_height)

    m_pos_x = 25
    m_pos_y = base_floor_y - m_img.height

    f_pos_x = WIDTH - f_img.width - 25
    f_pos_y = base_floor_y - f_img.height

    bg.paste(m_img, (m_pos_x, m_pos_y), m_img)
    bg.paste(f_img, (f_pos_x, f_pos_y), f_img)

    sub_card_top = 80
    speaker_border = (40, 190, 255) if speaker == "M" else (255, 105, 180)

    # 1. Primary: Scene Image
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

                pos_x = (WIDTH - new_w) // 2
                pos_y = sub_card_top

                bg.paste(resized_sc, (pos_x, pos_y), mask)

                draw = ImageDraw.Draw(bg)
                draw.rounded_rectangle(
                    [pos_x, pos_y, pos_x + new_w, pos_y + new_h],
                    radius=22, outline=speaker_border, width=5
                )
        except Exception:
            pass
    else:
        # 2. Secondary: Subtitle display
        val = str(subtitle_text).strip() if subtitle_text is not None else ""
        is_blank = (val.lower() in ["none", "blank", "-", "nil", "empty", "no"]) or (len(val) == 0)

        if not is_blank:
            draw = ImageDraw.Draw(bg)
            font_sub = get_font(48, val)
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
                    render_line = shape_subtitle_text(s_line)
                    bbox = draw.textbbox((0, 0), render_line, font=font_sub)
                    w = bbox[2] - bbox[0]
                    x_pos = (WIDTH - w) // 2
                    draw.text((x_pos, curr_y), render_line, font=font_sub, fill=(255, 255, 255), stroke_width=3, stroke_fill=(0, 0, 0))
                    curr_y += line_h

    bg.convert("RGB").save(out_path)

# -------------------------------------------------------------
# LIP-SYNC & SCENE VIDEO GENERATION
# -------------------------------------------------------------
def analyze_voice_for_lipsync(wav_path, fps=25):
    """Original responsive amplitude-based lip-sync used in the supplied script."""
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
        window_samples = max(1, int(sample_rate * 0.030))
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

        silence_threshold = min(max(-48.0, p25 + 4.0), -28.0)
        open_threshold = min(max(silence_threshold + 3.0, p70 - 3.0), -15.0)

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

def create_scene_video_fast(speech_wav, frame_closed, frame_open, speech_dur, out_video):
    # Original responsive mouth-state timing; keep the complete audio track.
    states = analyze_voice_for_lipsync(speech_wav, fps=FPS)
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
    
    # Extra 0.6s hold closed frame to ensure audio plays out completely before scene ends
    lines.append(f"file '{frame_files[0].resolve()}'")
    lines.append("duration 0.600000")
    lines.append(f"file '{frame_files[0].resolve()}'")

    timeline_file.write_text("\n".join(lines), encoding="utf-8")

    cmd = [
        "ffmpeg", "-y",
        "-f", "concat", "-safe", "0", "-i", str(timeline_file),
        "-i", str(speech_wav),
        # Android FFmpeg build does not include libx264; use the built-in MPEG-4 encoder.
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
    print("***Professional SHORTS CREATOR*** ")
    print("-->" * 11)

    lang_choice = input("Select Voice[1=Hindi, 2=Urdu]: ").strip() or "2"
    lang_key = "urdu" if lang_choice == "2" else "hindi"
    selected_voices = VOICE_PROFILES[lang_key]

    start_choice = input("Start line[1=Male, 2=Female]: ").strip() or "1"
    start_with_male = (start_choice != "2")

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

    default_out = f"{Path(f_speech).stem}.mp4"
    out_name = input(f"Output Video     ({default_out}): ").strip() or default_out
    out_final = OUTPUT_DIR / (Path(out_name).stem + ".mp4")

    print(f"\n[1/2]Processing {len(speech_lines)} Dialogue...")
    scene_videos = []

    for i, (s_line, sub_text) in enumerate(zip(speech_lines, final_subtitles), 1):
        if start_with_male:
            v_cfg = selected_voices["asad"] if i % 2 != 0 else selected_voices["uzma"]
            speaker = "M" if i % 2 != 0 else "F"
        else:
            v_cfg = selected_voices["uzma"] if i % 2 != 0 else selected_voices["asad"]
            speaker = "F" if i % 2 != 0 else "M"

        spk_name = "Male" if speaker == "M" else "Female"
        c_audio = TEMP_DIR / f"speech_{i:03d}.wav"

        ok = asyncio.run(generate_dialogue_audio(s_line, v_cfg, c_audio))
        if not ok:
            print(f"[x]Voice synthesis failed at line {i}")
            return

        speech_dur = get_audio_duration(c_audio)
        if speech_dur <= 0:
            print(f"[x]Invalid audio duration at line {i}")
            return

        f_closed = TEMP_DIR / f"frame_{i}_0.png"
        f_open = TEMP_DIR / f"frame_{i}_1.png"

        build_scene_frame(speaker, mouth_open=False, line_idx=i, subtitle_text=sub_text, out_path=f_closed)
        build_scene_frame(speaker, mouth_open=True, line_idx=i, subtitle_text=sub_text, out_path=f_open)

        seg_vid = TEMP_DIR / f"scene_{i}.mp4"
        ok = create_scene_video_fast(c_audio, f_closed, f_open, speech_dur, seg_vid)

        f_closed.unlink(missing_ok=True)
        f_open.unlink(missing_ok=True)
        c_audio.unlink(missing_ok=True)

        if not ok:
            print(f"[x]Scene creation failed at line {i}")
            return

        scene_videos.append(seg_vid)
        
        matched_img = get_scene_image_for_line(i)
        sub_clean = (sub_text or "").strip().lower()
        
        if matched_img:
            vis_type = f"Scene Img ({matched_img.name})"
        elif sub_clean in ["none", "blank", "-", "nil", "empty", "no"] or not sub_clean:
            vis_type = "Blank (Clean)"
        else:
            vis_type = "Subtitle (Text)"

        print(f"  [{i:02d}/{len(speech_lines):02d}] {spk_name:<6} | {vis_type:<22} -> Dur: {speech_dur:.2f}s | Done")

    print("\n[2/2]Stitching All Synchronized Scenes...")
    video_concat_txt = TEMP_DIR / "video_list.txt"
    video_concat_txt.write_text("\n".join([f"file '{p.resolve()}'" for p in scene_videos]), encoding="utf-8")

    bgm_file = BGM_DIR / "my_music.mp3"
    if bgm_file.exists():
        print(f"  [+]Mixing Background Music: {bgm_file.name}")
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
        print(f"\n[✓]Render Successful: {out_final.name} ({mb:.2f} MB)")
        print(f"Location: {out_final}\n")
    else:
        print("\n[x]Rendering failed.")

if __name__ == "__main__":
    main()
