# Phone-side Assets

Large model weights, music, fonts and images stay on the phone. They are not committed to GitHub or bundled into the APK.

Suggested folders inside the connected phone-side Assets folder:

- voices/ — Piper ONNX voice models and their matching JSON configuration files. Keep each pair together, for example voice-name.onnx and voice-name.onnx.json (or voice-name.json).
- bgm/ — background music such as bg_music.mp3, my_music.mp3, and any other filenames referenced by your scripts.
- fonts/ — Hindi/Urdu font files such as hindi.ttf and urdu.ttf.
- scenes/ — scene images.
- Assets root — text scripts, subtitle files, character images and background images when the original Python script expects them at its base folder.

## Outputs

Generated MP3 and video files are copied back to Assets/outputs/.

## Android runtime notes

- Connect the Assets folder once using Create / Connect Assets Folder. Android saves the folder permission.
- Before running a Python script, the app copies the connected Assets contents into a writable private workspace. The original phone-side files are not modified.
- The original Python scripts and their desktop workflows remain in python/.
- Online TTS uses Edge TTS (Uzma / Asad). Offline Piper synthesis uses the Android-native Piper engine and the ONNX / JSON models in voices/.
- Keep the exact filenames expected by each script. Do not rename or delete existing assets unless you also update the script references.
