# Nice Script Player

Android project based on the seven supplied Python tools.

## Sections
1. Book Reader — `book_read1.py`
2. Offline Script MP3 — `offline_script_mp3.py`
3. Cartoon Talking — `cartoon_talking.py`
4. Auto Detect Script MP3 — `auto_detect_script_mp3.py`
5. Hindi Script MP3 — `hindi_script_mp3.py`
6. Pro Urdu MP3 — `pro_urdu_script_mp3.py`
7. Male Female MP3 — `male_female_mp3.py`

## Phone-side assets
Large assets are intentionally excluded from GitHub and the APK. The Android starter includes a Storage Access Framework folder picker with persisted URI permission. The supplied Python files still use console `input()` and regular filesystem paths; a tested Android execution bridge (including FFmpeg and Piper native runtime support) is required before they can run end-to-end inside the app. The present Android UI is an initial shell, not a completed Python runtime.

Expected phone folder categories: `bgm/`, `voices/` (Piper ONNX + JSON), `fonts/`, `scenes/`, and the exact character/background images expected by each source script. Preserve existing filenames and files.

## Build
GitHub Actions runs Gradle `assembleDebug` and uploads the debug APK artifact when compilation succeeds.
