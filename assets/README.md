# Phone-side Assets

Large user assets such as music, fonts and images stay on the phone and are not committed to GitHub or bundled into the APK.

Suggested folders inside the connected phone-side Assets folder:

- bgm/ — background music such as bg_music.mp3 and my_music.mp3.
- fonts/ — Hindi/Urdu font files such as hindi.ttf and urdu.ttf.
- scenes/ — scene images.
- Assets root — text scripts, subtitle files, character images and background images when the source script expects them at its base folder.

## Outputs

Generated MP3 and video files are copied back to Assets/outputs/.

## Android runtime notes

- Connect the Assets folder once using Create / Connect Assets Folder. Android saves the folder permission.
- The app copies connected Assets contents into a writable private workspace before running scripts; original phone-side files are not modified.
- Online TTS uses Edge TTS and requires an internet connection.
- Pillow is retained for image processing in Book Reader and Cartoon Talking.
- Auto Detect Script MP3 and Male Female MP3 accept TXT input, not PDF text extraction.

Keep exact filenames expected by each script. Do not rename or delete existing assets unless script references are also updated.
