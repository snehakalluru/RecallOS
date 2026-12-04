# RecallOS

## Your Phone's Second Brain

Built for **iQOO Hackathon 2026**, RecallOS is a native Android prototype that explores
the phone as a private, on-device memory assistant. Its goal is to help people find
information by what they remember about it, even when they do not remember which app
or file contains it.

## Purpose and solution

Phones collect useful details across screenshots, photos, PDFs, voice notes, and
written notes, but those details are often difficult to search together. RecallOS
adds a searchable memory layer over user-provided captures: it extracts or accepts
text, indexes the content locally, and returns matching memories with their source
evidence.

The hackathon vision is cross-format recall: ask a natural-language question and
connect relevant details across different memories. The current prototype supports
image and PDF OCR, typed notes, dictated voice transcripts, on-device text embeddings,
and evidence-based search. Voice dictation uses Android's speech service, so offline
recognition depends on the speech service and language model installed on the device.

## Architecture

```mermaid
flowchart TD
    A[Image picker, shared image, screenshot monitor] --> B[Copy image to app-private files]
    C[PDF picker or shared PDF] --> D[Copy PDF to app-private files]
    E[Typed note] --> G[Text memory]
    F[Dictated voice note] --> H[Android speech service returns transcript]
    H --> G
    B --> I[WorkManager indexing]
    D --> I
    I --> J{Source type}
    J -->|Image| K[ML Kit OCR]
    J -->|PDF| L[Android PdfRenderer page images, then ML Kit OCR]
    K --> M[Tags and text embedding]
    L --> M
    G --> M
    M --> N[Room and SQLite]
    N --> N1[Memory metadata and source path]
    N --> N2[FTS4 text index]
    N --> N3[Embedding vector]
    O[Search query] --> P[Token matches]
    P -->|No token match| Q[Cosine similarity over embeddings]
    Q -->|No semantic results or embedding unavailable| R[FTS4 fallback]
    P --> S[Matching memories and source evidence]
    Q --> S
    R --> S
    S --> T[Optional local Gemma answer]
```

Imported image and PDF files are copied to app-private storage; Room stores their
metadata and paths rather than the media bytes. Image and PDF OCR, text embeddings,
and optional answer generation run on-device. The Gemma answer model is optional and
must be installed separately. Automatic visual captioning remains disabled because
the current iQOO device/runtime combination previously native-aborted while loading
the vision model. See [MODEL_SETUP.md](MODEL_SETUP.md) before enabling it.

## Build

```powershell
.\gradlew.bat :app:assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` on an Android 8.0+ device or
emulator. The project uses `minSdk 26`, `compileSdk 37`, and `targetSdk 37`.

## Demo flow

- On Capture, add an image, import a PDF, write a note, or dictate a voice note.
- New image and PDF captures are queued through WorkManager. The screenshot monitor
  watches the existing MediaStore screenshot path and queues matching captures.
- In debug builds, choose **Load demo data** to index the bundled 16 OCR-friendly
  sample images.
- Search by text or use the microphone button. Matching results show OCR evidence,
  source type, tags, and similarity. If the Gemma model is installed, RecallOS can
  also generate an answer that points to a retrieved source.

## Future improvements

- Add voice recording storage and a verified, fully on-device transcription path.
- Parse text-native PDFs directly and combine that with OCR for scanned pages.
- Extract dates, people, amounts, topics, and action items; connect shared entities
  into a lightweight memory graph.
- Improve retrieval by combining lexical and semantic scores and adding evidence-aware
  reranking and citation checks.
- Prioritize recent captures and adapt background indexing to battery, charging,
  memory pressure, and device thermal state.
- Validate the database migration, screenshot permissions, offline speech, indexing,
  and optional Gemma inference on the target iQOO device.

## Current scope and device handoff

Raw voice recordings, structured PDF parsing, entity and action extraction, memory
graph links, and thermal-aware scheduling are not implemented yet. No Android emulator
is included in this workspace, so the APK still needs hands-on checks on the iQOO
phone. Keep visual captioning disabled unless the exact model and MediaPipe runtime
are validated on that device.

## Demo asset generation

```powershell
python tools/generate_demo_screenshots.py
```
