# Phone-side Assets
Large model weights, music, fonts and images stay on the phone and are not committed to GitHub.

Suggested categories inside the selected folder:
- bgm/ — bg_music.mp3, my_music.mp3, and other music referenced by scripts
- voices/ — Piper ONNX models and matching JSON configs
- fonts/ — Hindi/Urdu font files (for example hindi.ttf and urdu.ttf)
- scenes/ — scene images
- root — exact character and background image filenames required by each script

Do not rename or remove existing assets. The Android picker currently persists folder permission; Python filesystem access to SAF content is not implemented yet.
