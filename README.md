# Bina OCR (Android)

[![Android CI](https://github.com/aa30d/bina-ocr-android/actions/workflows/android.yml/badge.svg)](https://github.com/aa30d/bina-ocr-android/actions/workflows/android.yml)

On-device OCR for images and PDFs with the **[Bina 0.4 Rizeh LiteRT-INT4](https://huggingface.co/Reza2kn/Bina-0.4-Rizeh-LiteRT-INT4)**
line readers — a small, single-activity Compose app with a Material 3 Expressive
look: pick many images at once (or a PDF), read every page, edit the recognised
text in a plain editor, then save it to a file or share it.

```
images / PDFs  ──►  page render  ──►  grayscale  ──►  deskew  ──►  ink mask
                                                                     │
             saved / shared text  ◄──  editor  ◄──  CTC readers  ◄── line boxes
```

No account, no upload, no network after the model is on the phone. The model is
downloaded once from the pinned Hugging Face revision, verified with SHA-256,
and then everything (page rasterisation, line detection, recognition, bidi
conversion) runs locally on the CPU.

---

## Features

| | |
|---|---|
| **Images** | System photo picker, **multiple selection in one go** (up to 48), in the order you picked them. EXIF orientation handled. |
| **PDFs** | Multi-page PDFs via `PdfRenderer`; every page becomes a page tile you can reorder or delete. |
| **Reading** | Five INT4 CTC readers (body, printed, short labels, numeric/math, degraded). *Auto* uses *printed* for PDF renders and *body* for photos. |
| **Text editor** | One editable field — fix typos, insert paragraph breaks, paste, undo with the keyboard. Live character/word count. |
| **Page separator** | Fully customisable template inserted between pages, with a live preview. Default: `$PAGE\n\n---\n\n`. |
| **Output** | Copy, save as `.txt` or `.md` through the system file picker, share as text or as a `.txt` attachment. |
| **Draft** | The last document is kept on device; the home screen offers to continue it. |
| **Model manager** | Per-reader download/delete, “download all”, and file import (side-load a `.tflite` or `vocab.json` you already have). Byte-size and SHA-256 checks. |

Pages are processed page-by-page with a live progress screen (page, line, elapsed
time) and a cancel button; the screen stays awake while reading.

---

## Build

Requirements: Android Studio (or a standalone JDK 17 + Android SDK 36) and an
internet connection for the first Gradle sync.

```bash
./gradlew assembleDebug          # APK in app/build/outputs/apk/debug/
./gradlew installDebug           # to a connected device / emulator
```

* `compileSdk` / `targetSdk` 36, `minSdk` 26, JDK 17, AGP 8.13.2, Kotlin 2.2.21,
  Compose (Material 3 1.4), LiteRT 2.4.1.
* The LiteRT runtime is bundled in the APK; the **models are not** (5 × 21 MB).
* Release builds enable R8; the required LiteRT/TFLite classes are kept by
  `app/proguard-rules.pro`.

> **Verification status.** The recognition path is written against the contract
> published in the model card, `inference.py`, `geometry.py`, `polarity.py` and
> `rtl.py`, including the five width signatures and the CTC decode. It has not
> been run on a physical device inside the authoring environment — the first
> build and first model load are worth doing in Android Studio with logcat open.
> If the runtime rejects an input, see *Troubleshooting* below.

### Continuous integration

`.github/workflows/android.yml` runs on every push and pull request:

| Job | What it does | Artifacts |
|---|---|---|
| *Unit tests (JVM)* | `:app:testDebugUnitTest` | `bina-ocr-unit-test-report` |
| *Build APKs* | `:app:assembleDebug` + `:app:assembleRelease` | `bina-ocr-debug-apk`, `bina-ocr-release-apk`, `bina-ocr-release-mapping` |

The debug and release APKs are uploaded as two separate artifacts on every run
(also downloadable from the *Actions* tab of a pull request). CI signs the
release APK with a throwaway keystore so the artifact is installable; for a real
release, export `BINA_KEYSTORE_PATH`, `BINA_KEYSTORE_PASSWORD`, `BINA_KEY_ALIAS`
and `BINA_KEY_PASSWORD` and `assembleRelease` signs with that key instead. Without
those variables the release APK is simply unsigned.

### Unit tests

Pure-JVM tests cover the pieces that do not need a device — bidi conversion,
projection-profile line detection and separator/document building:

```bash
./gradlew :app:testDebugUnitTest
```

They compile against the Android stubs only, so they run on any machine with the
SDK installed and never touch the model files.

---

## First run: the model

The app ships without weights. On first launch the home screen offers
**Install reader**, which downloads:

| Artifact | Size | Notes |
|---|---|---|
| `vocab.json` | 20 KB | CTC alphabet: `chars[id - 1]`, blank = 0 |
| `components/body/litert/recognizer-dynamic4-block32.tflite` | 21.0 MB | default reader |

The other four readers are one tap away in **Settings → Readers & vocabulary**
(`printed`, `short_labels`, `numeric_math`, `degraded`; about 21 MB each).

Everything is fetched from a **pinned revision** of
`Reza2kn/Bina-0.4-Rizeh-LiteRT-INT4` (`00d4fa4a…`, 2026-11-07) and stored in
`filesDir/models/`:

```
filesDir/models/
├── vocab.json
└── components/
    ├── body/litert/recognizer-dynamic4-block32.tflite
    ├── printed/litert/recognizer-dynamic4-block32.tflite
    ├── short_labels/litert/recognizer-dynamic4-block32.tflite
    ├── numeric_math/litert/recognizer-dynamic4-block32.tflite
    └── degraded/litert/recognizer-dynamic4-block32.tflite
```

Each reader download is verified against the SHA-256 that the model repository
publishes (the digests are listed in `data/ModelStore.kt`); a checksum mismatch
fails the download instead of loading a corrupt model. `vocab.json` is validated
as JSON with a non-empty `chars` array. Imported files are checked the same way.

---

## The model contract (what the app implements)

* Five static, batch-one signatures: `width512`, `width1024`, `width2048`,
  `width4096`, `width8192`.
* Inputs: `args_0` float32 `[1, 1, 64, width]` ink map (black = 1, paper = 0),
  `args_1` int32 `[1]` **true width**. Padding past the true width stays zero,
  and a width is never truncated or squashed — a line wider than 8192 px is cut
  at its widest whitespace gaps instead.
* Inputs are fed as direct, native-order `ByteBuffer`s into a cached bucket
  buffer, so a line costs one memcpy and one inference.
* Outputs: `output_0` tokens, `output_1` frame confidence, `output_2` lengths.
  Decoding follows the reference exactly: take `lengths[0]` frames, drop blank
  id 0, collapse repeats, map `id → chars[id - 1]`, average the kept frame
  confidences.
* The reader sees visual order, so the string is converted to logical order with
  a faithful Kotlin port of `rtl.py` (RTL/LTR run resolution, combining marks,
  bracket mirroring, presentation forms and tatweel normalisation), using
  `Character.getDirectionality`.

### Line crop contract

`LineCropper` mirrors `geometry.crop_line64` and `polarity.is_dark_line`:

* 20 % vertical / 30 % horizontal margins measured in the line's ink height;
* resize to 64 px high, aspect ratio preserved, bilinear resampling;
* light-on-dark lines are detected per line and inverted;
* the page polarity (dark banner, slide, table header) is handled globally when
  the page is preprocessed.

### Page pipeline (local re-implementation)

The published bundle only qualifies the *line readers*; the reference page
pipeline uses Surya layout/order models that are not part of this app. The app
therefore implements its own page layer:

1. **Rasterise**: bitmap (image or PDF page) → 8-bit grayscale, long side limited
   by the *Page resolution* preset (2000 / 2600 / 3200 px).
2. **Detect on a small copy**: area-averaged downscale to ≤ 1100 px.
3. **Polarity + binarisation**: Sauvola (local, sliding-window, O(width) memory)
   or Otsu (global), selectable in Settings. Long rules are erased so table
   borders do not glue lines together.
4. **Deskew** (optional): projection-variance search over ±6° in 0.5° steps on a
   sheared mask; the rotation that actually improves the projection wins. The
   full-resolution raster is rotated once, crops are never resampled twice.
5. **Line segmentation**: horizontal projection profile → bands, merge thin
   gaps (ascenders/descenders/diacritics), split over-tall bands at their
   emptiest row.
6. **Crop + recognise** every line, then rebuild the page text, inserting a blank
   line where the vertical gap between lines exceeds 1.25 × the median line
   height.

---

## Page separator

Settings → *Page separator*. The template is expanded for the page that follows
the separator:

| Token / escape | Meaning |
|---|---|
| `$PAGE` | number of the page **after** the separator |
| `$TOTAL` | total number of pages in the document |
| `$FILE` | label of that page (file name, or `name · p.N`) |
| `\n`, `\r`, `\t`, `\f`, `\\` | newline, carriage return, tab, form feed, backslash |

Default template — exactly as stored:

```
$PAGE\n\n---\n\n
```

So a two-page result reads `…page one text`, then `\n\n---\n\n2\n\n`, then
`page two text`.

Presets: *Default*, *Blank line* (`\n\n`), *Rule* (`\n\n---\n\n`), *Form feed*
(`\f`), *Page label* (`Page $PAGE of $TOTAL`). The toggle can disable separators
entirely (pages are then joined by a blank line). A live preview shows the
rendered result, and the editor can rebuild the document from the per-page
results with the current template (your manual edits are replaced — the app asks
first).

---

## Project layout

```
app/src/main/java/ir/bina/ocr/
├── MainActivity.kt            single activity, edge-to-edge Compose host
├── MainViewModel.kt           pages, options, downloads, OCR job, draft, navigation
├── data/
│   ├── ModelStore.kt          pinned URLs, sizes, SHA-256, download/import/delete
│   └── SettingsStore.kt       options + last draft
├── model/
│   └── Models.kt              roles, options, PageItem/PageResult, DocumentBuilder
├── ocr/
│   ├── PageLoader.kt          ImageDecoder / BitmapFactory+EXIF / PdfRenderer
│   ├── GrayImage.kt           8-bit raster, resize, rotate, histogram/percentile
│   ├── Binarizer.kt           Otsu, sliding-window Sauvola, rule removal, despeckle
│   ├── Polarity.kt            port of polarity.py
│   ├── Preprocessor.kt        detection-scale copy, polarity, deskew, ink mask
│   ├── LineDetector.kt        projection-profile line boxes
│   ├── LineCropper.kt         the 64 px crop contract + wide-line splitting
│   ├── BinaRecognizer.kt      LiteRT signatures, bucketed buffers, CTC decode
│   ├── Bidi.kt                port of rtl.py
│   ├── Vocabulary.kt          vocab.json → alphabet
│   ├── PageProcessor.kt       one page → text
│   └── OcrEngine.kt           all pages → page results, progress, cancellation
├── ui/                        theme, components, Home / Processing / Editor / Settings
└── util/                      file export, sharing, clipboard, formatting
```

---

## Limitations (please read)

* **Readers only.** The model card is explicit that the INT4 bundle qualifies the
  five line readers, not an end-to-end 4-bit document pipeline, and that the
  pure-W4 page pipeline does **not** pass the full-page transcription gate. This
  app's line detection / reading order is a heuristic on top of the readers.
* **Single-column assumption.** Lines are read top-to-bottom. A two-column page
  is detected as wide lines; multi-column reading order is not modelled. For
  forms, tables and dense layouts expect to clean up the text.
* **No layout or table structure.** Tables come out as text lines; no Markdown
  table reconstruction.
* **Handwriting quality depends on the reader** — try *Body* vs *Printed* vs
  *Degraded*, and raise the page-resolution preset.
* **The vocabulary is line-oriented** (Persian + Latin/typographic/CJK ranges as
  published). Rare scripts fall back to blanks.
* Paragraph breaks are inferred from spacing, not from layout analysis.

## Licensing and attribution

* App code: MIT (see `LICENSE`).
* **Model weights: not included, not MIT.** They are downloaded at runtime and
  stay under the [Bina 0.4 Rizeh](https://huggingface.co/Reza2kn/Bina-0.4-Rizeh)
  terms — CC BY-NC 4.0 for the recognizer weights, with Surya-derived components
  keeping their upstream Surya model terms. Keep the Bina / Indra / Surya
  attribution and respect the non-commercial restriction if you build on them.
* The same attribution text is shown in the app (Settings → About).

## Troubleshooting

| Symptom | What to do |
|---|---|
| `Reader has no width512 signature` | The file is not one of the published readers (or a vocabulary file was imported in its place). Delete and re-download. |
| Model fails to load / `Could not create interpreter` | The INT4 kernels need a recent runtime. Try another LiteRT version in `app/build.gradle.kts` (`com.google.ai.edge.litert:litert`), e.g. 2.3.0/2.4.1, and rebuild. |
| Download fails with checksum mismatch | Interrupted transfer or a proxy rewriting bytes; retry, or download the `.tflite` on a computer and use **Import file…**. |
| Errors for a specific page | The page failed to decode/render; check logcat. Other pages still complete. |
| Text looks reversed for Persian | It should not: `Bidi.flip(..., baseRtl = true)` is applied to every line, matching `inference.py`. If a line mixes scripts, the majority-script rule applies. |
| Very slow on old phones | Use the *Fast* page preset, one thread, and disable auto-deskew. |
