# Bina OCR (Android)

[![Android CI](https://github.com/aa30d/bina-ocr-android/actions/workflows/android.yml/badge.svg)](https://github.com/aa30d/bina-ocr-android/actions/workflows/android.yml)

On-device OCR for images and PDFs with the **Bina 0.4** models — either the
**[Rizeh LiteRT-INT4](https://huggingface.co/Reza2kn/Bina-0.4-Rizeh-LiteRT-INT4)**
line readers or the
**[Microscopy-LiteRT](https://huggingface.co/Reza2kn/Bina-0.4-Microscopy-LiteRT)**
LiteRT detectors + page reader. A small, single-activity Compose app with a Material 3
Expressive look, Material You colours and an English/Persian UI: pick many images
at once (or a PDF), read every page, edit the recognised text in a plain editor,
then save it to a file or share it.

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
| **Two model families** | *Rizeh* (five INT4 LiteRT line readers, fast) and *Microscopy* (`det_main`/`det_print` LiteRT line detectors with a dynamic page size + a CTC reader, better on mixed layouts and tables). |
| **Reader on the home screen** | Family, reader role (Rizeh) or precision/detector (Microscopy) are chosen on the *first* screen, next to a one-tap **Install** button and the exact list of missing files. |
| **Load from storage** | *Load a model from storage* imports files you already have; each is SHA-256-hashed and matched to its slot, so a Rizeh `.tflite`, `reader.tflite`, `det_print.tflite` or `vocab.json` needs no extra choice. |
| **Material You & Persian** | Wallpaper-based dynamic colour on Android 12+ (switchable), and a full Persian/right-to-left UI with a language picker (System / English / فارسی). |
| **Model manager** | Per-file download/delete in Settings, “download every model”, and the same storage import. Byte-size and SHA-256 checks. |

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
* The LiteRT runtime is bundled in the APK; the **models are not** (5 × 21 MB
  for Rizeh, 40 MB for Microscopy, 20 KB vocabulary).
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

The app ships without weights. The reader card on the home screen is the setup
screen: pick the family and variant you want, then tap **Install** — the button
says exactly how many files and how many megabytes are still missing.

| Artifact | Size | Notes |
|---|---|---|
| `vocab.json` | 20 KB | CTC alphabet shared by both releases: `chars[id - 1]`, blank = 0 |
| `components/body/litert/recognizer-dynamic4-block32.tflite` | 21.0 MB | Rizeh default reader |
| `reader.tflite` | 33.1 MB | Microscopy CTC reader, signatures `w256` … `w4096` |
| `det_main.tflite` | 3.3 MB | Microscopy handwriting detector, dynamic page size |
| `det_print.tflite` | 3.3 MB | Microscopy printed-text detector, dynamic page size |

The other four Rizeh readers (about 21 MB each) and every Microscopy file are
listed individually in **Settings → Models**; *Download every model* fetches all
of them.

Everything is fetched from **pinned revisions** — Rizeh `00d4fa4a…` (2026-11-07)
and Microscopy-LiteRT `fb36fdf9…` (2026-11-30) — and stored in `filesDir/models/`:

```
filesDir/models/
├── vocab.json
├── components/
│   ├── body/litert/recognizer-dynamic4-block32.tflite
│   ├── printed/litert/recognizer-dynamic4-block32.tflite
│   ├── short_labels/litert/recognizer-dynamic4-block32.tflite
│   ├── numeric_math/litert/recognizer-dynamic4-block32.tflite
│   └── degraded/litert/recognizer-dynamic4-block32.tflite
└── microscopy/
    ├── reader.tflite
    ├── det_main.tflite
    └── det_print.tflite
```

### Load a model from storage

If the phone has no usable connection, download the files on a computer, copy
them over, and use **Load a model from storage** (home screen, or *Settings →
Models*). The files are picked with the system document picker, hashed while
being copied, and matched against the catalogue: a known SHA-256 wins, otherwise
an exact byte size plus the file name, otherwise a valid `vocab.json` is assumed
to be the vocabulary. A file that matches nothing is rejected instead of being
written to the model folder.

Each download is verified against the byte size and SHA-256 that the model
repository publishes (the digests live in `data/ModelAssets.kt`); a checksum
mismatch fails the download instead of loading a corrupt model. `vocab.json` is
validated as JSON with a non-empty `chars` array. Imported files are checked the
same way.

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

### Microscopy (LiteRT) contract

`ocr/Microscopy.kt` implements the page pipeline of
[`Reza2kn/Bina-0.4-Microscopy-LiteRT`](https://huggingface.co/Reza2kn/Bina-0.4-Microscopy-LiteRT),
the LiteRT port of the Microscopy page OCR, exactly as `microscopy_litert.py`
describes it:

* **Detector** (`det_main.tflite` for handwriting, `det_print.tflite` for print):
  input NHWC `(1, H, W, 3)` float32 in `[-1, 1]`, both sides multiples of 32 px
  with the long side ≤ 1024. The tensor is resized with `resizeInput` +
  `allocateTensors` per page, because the model has a dynamic page size. Output
  is the half-resolution probability map `(1, H/2, W/2, 1)`; it is thresholded
  (0.30 main / 0.20 print), 8-connected components with an area of at least 4 px
  become lines, and each component is padded to `width + 0.6 × height` by
  `height × 1.6` (main) or `× 1.9` (print).
* **Reading order**: columns are split where the horizontal gap exceeds
  `0.4 × median line height`, taken right to left; inside a column, lines are
  grouped by centre distance (< `0.55 × height`) and sorted right to left,
  recursively. This is what makes two-column pages behave.
* **Reader** (`reader.tflite`): five signatures `w256`, `w512`, `w1024`,
  `w2048`, `w4096`, sharing weights. `args_0` is the 64 px-high ink map
  `(1, 1, 64, Wb)` zero-padded to the bucket, `args_1` is the int32 true width;
  the output is the log-probability map `(1, Wb/4, 1625)`. Decoding is CTC over
  the first `⌈width/4⌉` frames: argmax, drop blank 0 and repeats, map
  `id → chars[id - 1]`, then `Bidi.flip(..., baseRtl = true)`; the confidence of
  a line is the mean `exp(max log-prob)` of its kept frames.
* Lines wider than 4096 px at 64 px height (roughly 250 characters) are cut at
  4096 px and lines below 0.5 mean confidence are dropped, as in the reference.
* *Auto* runs both detectors and keeps the page with the better
  `Σ length × confidence` score over its confident lines; *Handwriting* and
  *Printed* run a single branch (about twice as fast, weaker on tables).

### Line crop contract### Line crop contract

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
│   ├── ModelAssets.kt         catalogue: every file, repo, revision, size, SHA-256
│   ├── ModelStore.kt          download with .part + verify, storage import, delete
│   ├── SettingsStore.kt       options + last draft
│   └── AppearanceStore.kt     language + dynamic colour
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
│   ├── PageProcessor.kt       one Rizeh page → text
│   ├── Microscopy.kt          LiteRT detectors + reader, RTL reading order
│   └── OcrEngine.kt           all pages → page results, progress, cancellation
├── ui/                        theme, components, Home / Processing / Editor / Settings,
│                              Strings.kt (English/Persian + LocalPersian)
└── util/                      file export, sharing, clipboard, formatting
```

---

## Limitations (please read)

* **Readers only.** The model card is explicit that the INT4 bundle qualifies the
  five line readers, not an end-to-end 4-bit document pipeline, and that the
  pure-W4 page pipeline does **not** pass the full-page transcription gate. This
  app's line detection / reading order is a heuristic on top of the readers.
* **Single-column assumption (Rizeh).** Rizeh lines are read top-to-bottom; a
  two-column page is detected as wide lines. Microscopy is not projection based —
  it splits the page into columns and reads them right-to-left — so prefer it for
  mixed layouts, tables and two-column pages. Its line boxes are axis-aligned
  bounding boxes of the detector components, while the Python reference fits a
  minimum-area rectangle, so slanted lines are padded a little more generously.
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
  stay under the [Bina 0.4](https://huggingface.co/Reza2kn/Bina-0.4-Rizeh) terms:
  Rizeh's recogniser weights and the whole
  [Microscopy-LiteRT](https://huggingface.co/Reza2kn/Bina-0.4-Microscopy-LiteRT)
  release are CC BY-NC 4.0 (a quantised LiteRT port of
  [Bina-0.4-Microscopy](https://huggingface.co/Reza2kn/Bina-0.4-Microscopy), itself
  a fine-tune of `llamaindex/OCRia-nano-1`), and the
  detector components keep their upstream Surya terms. Keep the Bina / Indra /
  Surya attribution and respect the non-commercial restriction if you build on
  them.
* The same attribution text is shown in the app (Settings → About).

## Troubleshooting

| Symptom | What to do |
|---|---|
| `Reader has no width512 signature` | The file is not one of the published readers (or a vocabulary file was imported in its place). Delete and re-download. |
| `Detector is missing: det_main.tflite` | Microscopy needs both detectors when the branch is *Auto*; install them from the home card or Settings → Models. |
| `Microscopy reader defines w256..w4096` | The picked `.tflite` is not the Microscopy reader (a Rizeh reader has `width512`…). Delete it and re-download. |
| Persian UI does not change | The language picker is in Settings → Appearance; *System* follows the device locale (a Persian phone starts in Persian). |
| Model fails to load / `Could not create interpreter` | The INT4 kernels need a recent runtime. Try another LiteRT version in `app/build.gradle.kts` (`com.google.ai.edge.litert:litert`), e.g. 2.3.0/2.4.1, and rebuild. |
| Download fails with checksum mismatch | Interrupted transfer or a proxy rewriting bytes; retry, or download the `.tflite` on a computer and use **Import file…**. |
| Errors for a specific page | The page failed to decode/render; check logcat. Other pages still complete. |
| Text looks reversed for Persian | It should not: `Bidi.flip(..., baseRtl = true)` is applied to every line, matching `inference.py`. If a line mixes scripts, the majority-script rule applies. |
| Very slow on old phones | Use the *Fast* page preset, one thread, and disable auto-deskew. |
