# Nice Script Player

Android app with six Python-based tools and online Edge TTS.

## Sections
1. Book Reader — `book_read1.py`
2. Cartoon Talking — `cartoon_talking.py`
3. Auto Detect Script MP3 — `auto_detect_script_mp3.py`
4. Hindi Script MP3 — `hindi_script_mp3.py`
5. Pro Urdu MP3 — `pro_urdu_script_mp3.py`
6. Male Female MP3 — `male_female_mp3.py`

## Phone-side assets
The app uses a connected phone-side Assets folder for scripts, music, fonts, scenes and character/background images. Pillow remains included for image processing in Book Reader and Cartoon Talking.

TTS uses online Edge TTS and requires an internet connection. Auto Detect Script MP3 and Male Female MP3 accept TXT script input.

## Build
GitHub Actions runs Gradle `assembleDebug` and uploads the debug APK artifact when compilation succeeds.
