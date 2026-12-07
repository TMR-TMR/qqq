# Qnet

Qnet is an Android-first local-AI workspace focused on on-device inference, transparent hardware capability reporting, and a polished Liquid Glass-inspired interface.

## Current development build: 0.6.0

| Area | Status |
|---|---|
| First-launch setup | Animated onboarding with appearance and compute preferences |
| Appearance | System light/dark mode plus Liquid Glass, Material You, Qnet Dark and Clean Light |
| Chat UI | Higher-contrast message surfaces, larger typography, streaming token output and expandable execution-status details |\n| Document attachments | TXT, Markdown, CSV, JSON, XML, HTML and DOCX text extraction directly from the chat composer |
| Chat settings | Quick settings shortcut in the chat header |
| Model catalog | Qwen2.5, Llama 3.2 1B and SmolLM2 GGUF text models |
| User model import | GGUF header validation and persistent library |
| Model restore | Remembers the last loaded model and attempts to restore it at the next launch |
| Model file handling | Supports both Android document-provider content URIs and downloaded file URIs |
| Native inference | llama.cpp v1.1.1, Android ARM64, CPU-only baseline; GGUF chat templates are applied when supported |
| Device diagnostics | SoC/build, ABI, CPU cores, RAM, battery temperature and Android thermal status |
| Compute controls | CPU thread limit and saver/balanced/performance profiles |
| Image / video / music generation | Separate runtimes are not integrated yet; categories show their current status |
| Documents | Text models can draft content; DOCX/PDF export workflows are not integrated yet |
| GPU / NPU inference | Not implemented in this build; no acceleration is claimed |
| Qualcomm QNN / HTP | Not implemented |
| Android assistant role | Not implemented |
| APK and source ZIP releases | GitHub Actions workflow |

## Model catalog and network use

The built-in catalog contains selected Qwen2.5, Llama 3.2 1B and SmolLM2 GGUF quantizations hosted on public Hugging Face repositories. Downloads are initiated inside Qnet using Android DownloadManager. Downloaded files are added to the local library and can be loaded into the native engine.

Users can also import their own GGUF files through Android's document picker. Qnet stores the selected model reference and attempts to reload the last active model after the app is restarted. If an imported document URI is no longer accessible, the app reports a restore error and the model can be imported again.

## Chat and inference

Generation is performed on a background dispatcher so the UI remains responsive. Native output is streamed into the conversation as tokens arrive. The chat uses the template embedded in GGUF metadata when that template is supported by the pinned llama.cpp build; otherwise it falls back to a plain prompt.

The expandable activity panel reports high-level execution status such as prompt preparation and token generation. It does not expose hidden chain-of-thought or private internal reasoning.

The native baseline is CPU-only. The 0.6.0 mobile profile defaults to at most four inference worker threads, a 1,024-token context, and a 256-token batch; this is a conservative tuning change, not a measured speed guarantee. Generation speed depends on model size, quantization, thermal state, and available RAM. The current chat history is held in memory and is not yet persisted as separate conversations. Stop-generation cancellation is not implemented yet.

## Appearance and device behavior

The default System appearance follows Android's light/dark setting. Liquid Glass uses layered translucent surfaces, soft ambient highlights, rounded panels, subtle shadows and animated elements. Users can also force Material You-inspired, Qnet Dark or Clean Light appearance.

CPU thread settings are passed to llama.cpp when a model is loaded. They do not overclock the phone or directly control CPU, GPU or NPU frequencies. Device diagnostics read public Android information, including thermal status where exposed by the OS.

## Media generation roadmap

Image, video and music generation still require dedicated inference runtimes and model formats; these assets are not yet downloadable from the current catalog and cannot be loaded by the text-only llama.cpp engine. Document drafting can use a text model; export to DOCX/PDF remains future work.

## Important limitations

- The updated build still requires validation on a physical phone, including actual generation time and memory use on the target device.
- Not every GGUF chat template is supported by the pinned llama.cpp version.
- PDF text extraction/OCR, image/audio/video understanding, stop-generation cancellation, persistent multi-chat history, resumable downloads, automatic thermal throttling, and GPU/NPU inference are not implemented.
- Large models can exhaust available RAM or storage.
- The original `qnet_fullsize_q.svg` launcher asset has not yet been added.

## Build

Open the repository in Android Studio and allow Gradle sync. Build requirements: Android SDK 35, NDK 27.2.12479018, CMake 3.22.1, and Java 17.

Package: `app.qnet.mobile`
\n## Qualcomm NPU roadmap\n\nThe target Snapdragon 8 Elite Gen 5 (SM8850 / Hexagon v81) is listed by Qualcomm and Google as a supported platform for Qualcomm AI Engine Direct / LiteRT QNN HTP. Qnet does not yet package the required runtime libraries, converted model artifacts, or an LLM execution backend. This is a separate integration milestone and must be validated on the physical OPPO device before it can be marked supported.\n