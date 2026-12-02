# BhashaLens v2

Android app that **reads Hindi from a screenshot or photo**, then (optionally) **translates it to English or Tamil**. Everything runs on the phone. There's no API key and no account.

## How it works

1. **Get an image:** tap *Pick screenshot*, tap *Take photo*, or in Gallery tap **Share → BhashaLens**.
2. **Read Hindi:** reading starts right away. The Hindi text appears in an editable box, so you can fix any wrong letter. You can also **Copy** it, **Listen** to it, or **Read again**.
   - **Listen speed:** 0.5x, 0.75x, 1x, 1.25x, 1.5x or 2x, like YouTube. Changing the speed while it's reading restarts at the new speed. The app remembers your choice, and **Stop** ends reading.
3. **Translate (optional):** tap **To English** or **To Tamil**.
   - The first time for each language, the phone downloads its language pack (about 30 MB, needs internet). After that, it works offline.
   - **Line by line** on: use it for lists, menus and signs. Off (the default): lines are joined back into sentences, which gives better translations of paragraphs.

## What changed from v1 (why v1 didn't work)

| Problem in v1 | Fix in v2 |
|---|---|
| OCR used the *Play-services* Devanagari model, which isn't inside the APK. A sideloaded APK failed on first use while Play services downloaded it. | Uses the **bundled** `com.google.mlkit:text-recognition-devanagari` model, so reading works offline from the first launch. |
| Every image was shrunk to 1024 px, so Hindi letters were too small to recognize. | Keeps full resolution (up to 16 MP) and **enlarges** small crops. |
| Reading and translating were one step. If the translation pack failed, you saw nothing. | **Read first, translate on demand.** Hindi always shows, even offline. |
| Declared the `CAMERA` permission but used the camera app. Android blocks that intent unless the permission is granted. | `CAMERA` permission removed. The camera app takes the photo. |
| Non-Hindi lines were dropped, and text came back in ML Kit block order. | All text is kept and put back in reading order (top to bottom, left to right, with paragraph gaps). |
| Two modules, JSON layer, sample stubs, tool dialogs. | One small module: `image/`, `ocr/`, `translate/`, `speech/`, `ui/`. |

## Build the APK

### Option A: GitHub (no Android Studio needed)
First, move `build-apk.yml.txt` to `.github/workflows/build-apk.yml` (remove the `.txt`). Then push this folder to a GitHub repo, with this folder as the repo root. The workflow runs the unit tests and builds the APK. It then publishes the APK to the release **"BhashaLens latest"** (`BhashaLens.apk`). Open that release on the phone and install the APK. You'll need to allow "Install unknown apps" for your browser.

### Option B: Android Studio
Open this folder (the one with `settings.gradle.kts`), let Gradle sync, then run **Build → Build APK(s)**. You can also run this in a terminal:

```
gradlew.bat :app:assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. It's signed with the debug key, so it can be sideloaded.

Requirements: JDK 17+ (21 recommended), Android SDK Platform 37.1, AGP 9.5.3, Gradle 9.6.0 (downloaded by the wrapper).

## Project layout

```
app/src/main/java/com/bhashalens/app/
  MainActivity.kt          - entry point and Share-to-BhashaLens handling
  image/ImageLoader.kt     - copy, rotate (EXIF), keep resolution, upscale small images
  ocr/HindiReader.kt       - ML Kit Devanagari OCR (bundled)
  ocr/LineLayout.kt        - puts lines back in reading order
  translate/HindiTranslator.kt - ML Kit Hindi to English/Tamil, model download
  translate/TextChunks.kt  - paragraph / line-by-line splitting
  speech/Speaker.kt        - Android text-to-speech (Hindi, English, Tamil)
  ui/MainViewModel.kt      - state and flow
  ui/BhashaLensScreen.kt   - Compose UI
app/src/test/.../LogicTest.kt - unit tests for line order and text splitting
```
