# RecallOS

## Your Phone's Second Brain

Built for **iQOO Hackathon 2026**, RecallOS is a native Android prototype exploring
an on-device, privacy-first memory layer for the information people save on their
phones. The hackathon vision is to help users reconnect context across screenshots,
photos, PDFs, voice, and notes instead of searching each format separately.

The current demo supports image and PDF OCR, typed notes, dictated voice transcripts,
local text embeddings, and evidence-based memory search. Raw voice recording ingestion,
the memory graph, and action-item extraction remain future work.

## Build

```powershell
.\gradlew.bat :app:assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` on an Android 8.0+ device or
emulator. The project uses `minSdk 26`, `compileSdk 37`, and `targetSdk 37`.

## Demo flow

- Open Capture to add an image, import a PDF, write a note, or dictate a voice note.
- RecallOS copies imported media into app-private storage. Images use ML Kit OCR;
  PDFs are rendered page by page and read with the same on-device OCR engine.
- Notes and dictated voice transcripts are stored as text memories and indexed for
  keyword and semantic search. Voice transcription uses the Android speech service;
  offline availability depends on the device's installed language model.
- New image and PDF captures are queued through WorkManager. The screenshot
  monitor continues to use the existing iQOO-tested MediaStore capture path.
- In debug builds, use **Load demo data** to index the bundled 16 OCR-friendly samples.
- Search by text or use the microphone button. Search combines token matching,
  Room FTS4 and cosine similarity over on-device text embeddings.

## Optional local LLM

Search works without the LLM model. To enable synthesized answers, follow
[MODEL_SETUP.md](MODEL_SETUP.md) and place the compatible Gemma `.task` model at
`files/models/gemma-3-1b-it-int4.task` in app-private storage. Missing models fall
back to raw search results.

## Current scope and device handoff

The laptop-verifiable prototype supports image and PDF OCR, text notes, dictated
voice transcripts, local text embeddings, and searchable evidence. It does not yet
store raw voice recordings, parse editable PDF structure, extract a memory graph or
action items, or adapt indexing to thermal state. Automatic visual captioning remains
disabled because the existing iQOO device/runtime combination native-aborted while
loading its vision model; see [MODEL_SETUP.md](MODEL_SETUP.md).

No Android emulator is included in this workspace. After building on the laptop,
install the debug APK on the iQOO phone and validate image sharing, screenshot
monitoring and permissions, PDF page OCR, offline speech recognition, background
WorkManager completion, search quality, and the local Gemma answer model. Keep the
visual-captioning flag disabled unless the exact vision model and MediaPipe runtime
are validated on that phone.

## Demo asset generation

```powershell
python tools/generate_demo_screenshots.py
```
