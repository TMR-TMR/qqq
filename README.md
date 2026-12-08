# Qnet

Qnet is an Android-first local-AI workspace focused on on-device inference, transparent hardware capability reporting, and a polished Liquid Glass-inspired interface.

## Current development build: 0.18.0

| Area | Status |
|---|---|
| First-launch setup | Animated onboarding with appearance and compute preferences |
| Appearance | System light/dark mode plus Liquid Glass, Material You, Qnet Dark and Clean Light |
| Chat UI | ChatGPT-inspired borderless assistant messages, rounded user bubbles, bottom composer, streaming cursor and animated composer growth; current conversation is saved locally and restored on launch |
| Document attachments | TXT, Markdown, CSV, JSON, XML, HTML, RTF, PDF, DOCX, XLSX, PPTX, ODT, ODS and ODP extraction; CSV/XLSX/ODS retain table rows, sheet names and cell/formula references where available |
| Chat settings | Quick settings shortcut in the chat header |
| Model catalog | Qwen2.5, Llama 3.2 1B and SmolLM2 GGUF text models; first-run selection of the preferred specialist model |
| User model import | GGUF header validation and persistent library |
| Model restore | Remembers the last loaded model and attempts to restore it at the next launch |
| Model file handling | Supports both Android document-provider content URIs and downloaded file URIs |
| Native inference | llama.cpp v1.1.1 CPU fallback plus Qualcomm GenieX 0.10.0; NPU uses authoritative model-manager runtime metadata with automatic plugin-selection fallback |
| Qualcomm NPU | GenieX Qwen3 0.6B GGUF Q4_0 dispatcher; NPU model download is integrated into the model catalog; automatic NPU device default when metadata leaves compute unit unset |
| Device diagnostics | SoC/build, ABI, CPU cores, RAM, battery temperature and Android thermal status |
| Compute controls | CPU thread limit and saver/balanced/performance profiles |
| Image generation | Task dispatcher recognizes image requests and prepares specialist prompts; diffusion runtime is not integrated yet |
| Document export | Assistant replies can be exported locally as DOCX, PDF or TXT |
| GPU inference | GenieX supports Adreno GPU, but Qnet currently exposes the CPU and NPU chat profiles |
| Qualcomm QNN / HTP | GenieX bundles the Hexagon backend; the NPU profile still needs physical-device validation |
| Android assistant role | Not implemented |
| APK and source ZIP releases | GitHub Actions workflow |

## Model catalog and network use

The built-in catalog contains selected Qwen2.5, Llama 3.2 1B and SmolLM2 GGUF quantizations hosted on public Hugging Face repositories. Downloads are initiated inside Qnet using Android DownloadManager. Downloaded files are added to the local library and can be loaded into the native engine.

Users can also import their own GGUF files through Android's document picker. Qnet stores the selected model reference and attempts to reload the last active model after the app is restarted. If an imported document URI is no longer accessible, the app reports a restore error and the model can be imported again.

## Chat and inference

Generation is performed on a background dispatcher so the UI remains responsive. Native output is streamed into the conversation as tokens arrive. The chat uses the template embedded in GGUF metadata when that template is supported by the pinned llama.cpp build; otherwise it falls back to a plain prompt.

The expandable activity panel reports high-level execution status such as prompt preparation and token generation. It does not expose hidden chain-of-thought or private internal reasoning.

The legacy GGUF loader remains CPU-only and defaults to at most four inference worker threads, a 1,024-token context, and a 256-token batch. Qualcomm GenieX downloads `unsloth/Qwen3-0.6B-GGUF` at Q4_0 for the lightweight NPU dispatcher. ModelPaths.runtime_id and ModelPaths.compute_unit are used as authoritative metadata; if the model manager returns stale plugin metadata, Qnet retries GenieX automatic plugin selection and its default Snapdragon NPU device. GenieX also reports TTFT and decoding speed. Actual speed and successful HTP initialization must be checked on the target OPPO device. Generation speed depends on model size, quantization, thermal state, and available RAM. The current chat history is held in memory and is not yet persisted as separate conversations. Stop-generation cancellation is not implemented yet.

## Appearance and device behavior

The default System appearance follows Android's light/dark setting. Liquid Glass uses layered translucent surfaces, soft ambient highlights, rounded panels, subtle shadows and animated elements. Users can also force Material You-inspired, Qnet Dark or Clean Light appearance.

CPU thread settings are passed to llama.cpp when a model is loaded. They do not overclock the phone or directly control CPU, GPU or NPU frequencies. Device diagnostics read public Android information, including thermal status where exposed by the OS.

## Media generation roadmap

Image, video and music generation still require dedicated inference runtimes and model formats; these assets are not yet downloadable from the current catalog and cannot be loaded by the text-only llama.cpp engine. Document drafting can use a text model; DOCX/TXT export is integrated; PDF export remains future work.

## Important limitations

- The updated build still requires validation on a physical phone, including actual generation time and memory use on the target device.
- Not every GGUF chat template is supported by the pinned llama.cpp version.
- PDF OCR for scanned pages, legacy binary Office formats, image/audio/video generation, audio/video understanding, stop-generation cancellation, persistent multi-chat history, resumable downloads, automatic thermal throttling, and Adreno GPU chat are not implemented.
- Large models can exhaust available RAM or storage.
- The generated Qnet glass-orbit chat icon is included as the launcher artwork. The previously mentioned `qnet_fullsize_q.svg` source file has not been supplied.

## Build

Open the repository in Android Studio and allow Gradle sync. Build requirements: Android SDK 35, NDK 27.2.12479018, CMake 3.22.1, and Java 17.

Package: `app.qnet.mobile`

## Qualcomm NPU

Qnet integrates the Qualcomm GenieX Android SDK (`com.qualcomm.qti:geniex-android:0.10.0`). The app can download the Qwen3 0.6B Q4_0 GGUF model from Hugging Face through GenieX. ModelPaths metadata is used to select the plugin and compute unit; an automatic plugin-selection retry is attempted if metadata is stale. The legacy imported-GGUF loader remains available as CPU fallback. The SDK supports Snapdragon 8 Elite Gen 5 (SM8850); the app's NPU runtime has not yet been validated on the physical OPPO handset.


## Qnet 0.12.0 changes

- Added a dedicated offline spreadsheet reader for CSV, XLSX and ODS.
- XLSX extraction resolves worksheet names and workbook relationships, preserves cell addresses, row boundaries, shared/inline strings, booleans, cached values and formulas.
- ODS extraction reads table rows and repeated columns; CSV parsing handles quoted fields, escaped quotes and common comma/semicolon/tab delimiters.
- Spreadsheet attachments add explicit table-analysis guidance so the model preserves headers, exact figures, units and formulas instead of treating the sheet as unstructured prose.
- Added extraction limits of 20,000 cells, 4 MB per XML entry and 100,000 output characters. Formula calculation is not performed by the reader; it exposes formulas and any cached results present in the file.

## Qnet 0.11.0 changes

- Moved document extraction off the UI thread so large PDFs and Office files do not freeze chat while attaching.
- Added bounded ZIP-entry extraction to protect against oversized/decompression-heavy Office documents.
- PDF text extraction is capped at the first 200 pages per attachment to keep memory and processing bounded.

## Qnet 0.10.0 changes

- Added on-device PDF text extraction using PDFBox-Android.
- Added local text extraction for DOCX, XLSX, PPTX, ODT, ODS and ODP containers, plus basic RTF parsing. Files are read on-device; no document content is sent to a cloud conversion service.
- Added a 40 MB input-file guard and extraction limits. Scanned PDF OCR, password-protected PDFs and legacy binary DOC/XLS/PPT are not supported yet.

## Qnet 0.9.0 changes

- Reworked the chat layout: assistant output is unboxed, user messages use compact rounded bubbles, and the composer is a single rounded bottom input surface with a plus attachment action and animated height changes.
- Streaming output now uses an animated cursor and smoother content-size transitions.
- Replaced the model search outline field with a borderless search surface.
- Fixed the GenieX GGUF runtime selection to explicitly request the documented `llama_cpp` plugin instead of relying on the model-manager runtime metadata. This targets the reported `Invalid plugin` failure; physical-device confirmation is still required.
- Added direct references to Qualcomm's Stable Diffusion model card and the LDv1 Android Snapdragon-NPU image-generation project in the Image category. These are external references, not a claim that Qnet's own diffusion pipeline is integrated.

Qualcomm documents `llama_cpp` as the GGUF runtime and `npu` as the Hexagon compute unit. Its Android API examples use the same runtime selection pattern. See [GenieX Android API reference](https://github.com/qualcomm/GenieX/blob/main/docs/en/run/android/api-reference.mdx).


- Added the generated Qnet launcher icon to Android resources and used it in the first-run and app headers.
- First-run setup now lets the user choose a preferred specialist text model.
- Added a lightweight Qwen3 NPU task dispatcher: simple questions can be answered directly; complex requests and documents are handed off to the selected specialist model.
- The specialist model is loaded only for the task, then Qnet attempts to restore the lightweight NPU dispatcher.
- Added section-based map/reduce summarization for long text/DOCX attachments before specialist analysis, avoiding the previous strategy of stuffing the entire document into a small context window.
- The dispatcher classifies image/video/music requests and prepares specialist instructions. Those media generation runtimes remain explicitly marked as not integrated; no fake generation result is shown.
- GenieX now uses ModelPaths.runtime_id / ModelPaths.compute_unit and retries SDK automatic plugin selection if the model-manager metadata fails. The Invalid plugin issue still requires physical-device confirmation.


## Qnet 0.13.0 changes

- Added local DOCX generation using a minimal OOXML package; text and Unicode content are written on-device without cloud conversion.
- Added Save DOCX and Save TXT actions below the latest assistant response using Android's system save dialog.
- Replaced the launcher artwork with the minimal Q/chat-bubble mark.
- This is an incremental document workflow milestone: PDF export, scanned-page OCR, editing existing Office files, and legacy DOC/XLS/PPT parsing are not yet integrated.


## 0.14.0 interface update

- Improved contrast of translucent surfaces in dark themes.
- Chat composer adjusts for the on-screen keyboard.
- Added quick-start prompts in an empty chat.
- Assistant replies can be exported as DOCX, PDF, or TXT.
- Model and settings screens use clearer labels and scrollable content areas.


## 0.15.0 — in-app updates

- Added a Settings updater that checks GitHub Releases for newer Qnet builds.
- Downloads the APK inside Qnet and verifies the published SHA-256 digest before installation.
- Android's package installer performs the final confirmation; app data and downloaded models are preserved by a normal in-place update.
- GitHub releases now include a machine-readable update manifest.


## 0.16.0 — persistent release signing

- Added a persistent Android release signing configuration backed by GitHub Actions secrets.
- The CI workflow only publishes update-capable APK releases when all signing secrets are configured.
- Release APKs use a stable signing identity; debug APKs remain separate CI artifacts.
- The in-app updater now looks for the signed `app-release.apk` asset and its version manifest.
- Keep the release keystore and its passwords backed up securely. Losing them prevents future in-place updates.


## 0.17.0 — local conversation persistence

- The current chat is restored after closing and reopening Qnet.
- Conversation data is stored in the app-private files directory; it is not sent to a server.
- Writes are debounced during token streaming and use Android AtomicFile so an interrupted write is less likely to corrupt the saved conversation.
- Storage is bounded to the latest 120 messages and 300,000 characters to avoid unbounded growth.
- Added a confirmation-protected Clear conversation action in Settings.
- This is persistence for the current conversation, not yet a multi-chat history or conversation archive.


## 0.18.0 — multi-chat history

- Replaced the single saved conversation with a local archive of up to 50 chats.
- Create a new chat, switch between saved conversations, rename or delete a chat.
- Chat titles are generated from the first user message and can be edited.
- Existing 0.17.0 single-chat data is migrated to a "Previous conversation" entry on first launch.
- Chat archive remains in app-private storage and is written atomically; it is never uploaded.
