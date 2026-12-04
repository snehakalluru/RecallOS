# Local LLM demo model

RecallOS keeps the Gemma model outside the APK because the quantized model is too large for a practical hackathon APK.

1. Obtain a compatible MediaPipe GenAI Gemma model, for example `gemma-3-1b-it-int4.task`.
2. Install the debug APK on the phone.
3. Create the model directory and push the file into app-private storage:

```powershell
adb shell run-as com.recallos mkdir -p files/models
adb push .\gemma-3-1b-it-int4.task /data/local/tmp/gemma-3-1b-it-int4.task
adb shell run-as com.recallos cp /data/local/tmp/gemma-3-1b-it-int4.task files/models/gemma-3-1b-it-int4.task
```

Office Kit's file transfer can be used to place the model in the app's local `files/models` directory instead. Without the model, Search still works and shows raw semantic results; only the synthesized answer is omitted.

The text LLM is created for one search answer and closed immediately after generation.
The visual caption engine also closes its MediaPipe inference session after each image,
so the two models are never kept resident at the same time.

## Visual caption model

Visual captions use a compatible multimodal Gemma-3n E2B model through MediaPipe's
vision modality. Accept Google's Gemma license, then download the official model
from [Gemma-3n E2B LiteRT-LM](https://huggingface.co/google/gemma-3n-E2B-it-litert-lm/blob/main/gemma-3n-E2B-it-int4.litertlm)
and place it in app-private storage:

```text
files/models/gemma-3n-E2B-it-int4.litertlm
```

The app runs OCR first, then optional visual captioning, then embedding generation.
The current demo build keeps automatic visual captioning disabled because this
loaner iQOO device native-aborts in MediaPipe while opening the Gemma-3n vision
model (`Unknown model type: tf_lite_audio_adapter`). Native aborts cannot be caught
as Kotlin exceptions, so this flag must stay off unless the exact model/runtime
pair has been validated on the target phone. OCR still completes, and any
already-stored `visualCaption` values are included in embeddings, search evidence,
and synthesized answers.

When visual captioning is enabled on a compatible device, the text and vision model
calls are serialized through a shared MediaPipe GenAI load gate so the two sessions
are not kept resident at the same time on memory-constrained demo devices.
