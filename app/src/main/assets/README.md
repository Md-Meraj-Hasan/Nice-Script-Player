# APK-bundled fallback assets

Upload PNG character images and other small supporting images directly into this
folder: `app/src/main/assets/`.

Keep the exact same filenames used in the phone-side external `Assets` folder.
Do not create another `characters`, `images`, or other subfolder unless the
external Assets layout already uses that same subfolder.

At runtime, Nice Script Player copies the connected external Assets tree into
its private workspace first. It then copies APK-bundled files only where the
same relative path is missing or the external file is empty. Therefore:

- External file exists: the external version is used.
- External file is missing/empty: the APK-bundled version is used.
- Existing external files are never overwritten by bundled defaults.

This directory is packaged into the APK at build time.
