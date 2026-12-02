# BhashaLens v2

Android app that **reads Hindi from a screenshot or photo**, then (optionally) **translates it to English or Tamil**. Everything runs on the phone. There's no API key and no account.

## How it works

1. **Get an image:** tap *Pick screenshot*, tap *Take photo*, or in Gallery tap **Share → BhashaLens**.
2. **Read Hindi:** reading starts right away. The Hindi text appears in an editable box, so you can fix any wrong letter. You can also **Copy** it, **Listen** to it, or **Read again**.
   - **Listen speed:** 0.5x, 0.75x, 1x, 1.25x, 1.5x or 2x, like YouTube. Changing the speed while it's reading restarts at the new speed. The app remembers your choice. While it's reading, a red **■ Stop reading** button stays at the bottom of the screen, and each **Listen** button turns into **■ Stop**.
   - **✂ Crop to the writing:** drag a box around just the Hindi (corners resize, the middle moves) and the app reads again. This removes phone bars, margins and other clutter.
   - **Dim or shadowed notebook pages:** every image is also read from a cleaned-up copy, with shadows and uneven light removed, the paper made white, faint pen strokes darkened and ruled lines faded. The better of the two readings is kept.
   - **Hindi only** (⚙ Settings, on by default): keeps only Hindi words. It removes numbers (31 and ३१), English and other languages, phone/app text, page headers and ruled-line marks. For example, the row "31 इकतीस ३१" becomes "इकतीस".
   - **Spelling check:** for children's notebooks, Gemini writes the standard word the writer meant, and lists the words that were spelled differently on the page.
   - **✨ Read with Gemini (handwriting / notebook):** Gemini reads the page *and* translates it to English in one call. Translating makes it understand each word, so its Hindi is far more accurate on handwriting. That Hindi goes straight into the Hindi box, and the English translation from the same call is shown at once. This happens automatically for every new image once a key is saved (**Always read Hindi with Gemini**, on by default). If you type your own corrections in the box, Gemini won't overwrite them.
3. **Translate (optional):**
   - **Smart → English / Smart → Tamil (best):** Gemini gets the screenshot and the Hindi that was read. It fixes reading mistakes, translates naturally (straight from Hindi to Tamil, not via English), and adds a short **What it means** note. If its reading of the Hindi differs from yours, tap **Use this Hindi** to adopt it. This needs internet and a free Gemini API key (see below).
   - **Offline → English / Tamil (basic):** ML Kit on the phone. Each language pack (about 30 MB) downloads once, then works without internet. The **Line by line** switch is for lists, menus and signs.
   - **Open in Google Translate app:** sends the Hindi text to Google Translate, or to its website if the app isn't installed.

## Gemini API key (free)

1. Open https://aistudio.google.com/apikey and sign in with Google.
2. Tap **Create API key** and copy it. It starts with `AIza…`.
3. In the app, open **⚙ Settings**, paste the key and tap **Save**. The key is stored only on the phone and isn't built into the APK. Once the signing secrets below are set, it stays saved across updates.

The free tier has daily limits. If you go over them, the app tells you to wait, or to use Offline or Google Translate instead. On the free tier, Google may use what you send to improve its products, so avoid private documents.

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

## Keeping your settings across updates (signing)

Android only installs a new APK *over* the old one, keeping its data and your Gemini key, when both are signed with the same key. Every build is signed with a fixed private key, supplied to GitHub Actions as two repository secrets (Settings → Secrets and variables → Actions):

- `BHASHALENS_KEYSTORE_BASE64`: the keystore file, base64-encoded
- `BHASHALENS_KEYSTORE_PASSWORD`: its password (also the key password; the alias is `bhashalens`)

The keystore is never committed (`*.jks` is git-ignored). Keep a backup of it: if it's lost, the next APK can't update the installed app.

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
