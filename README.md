# Qnet

Qnet is an Android-first local-AI application focused on on-device inference, transparent hardware capability reporting, and privacy.

## Current development build: 0.4.0

This release reshapes the app into a first-run experience with a built-in model catalog, an updated chat UI, appearance themes, and device/performance settings.

| Area | Status |
|---|---|
| First-launch setup | Implemented: appearance and compute preferences, then model library |
| Built-in model catalog | Initial curated GGUF catalog with Android DownloadManager in-app flow |
| User model import | GGUF header check and persistent library |
| Chat UI | ChatGPT-inspired conversation layout with local CPU inference |
| Themes | Liquid Glass, Material You-inspired, Qnet Dark, Clean Light |
| Device diagnostics | SoC/build, ABI, CPU cores, RAM, battery temperature and Android thermal status |
| Compute controls | CPU thread limit and saver/balanced/performance profiles |
| Native inference | llama.cpp v1.1.1, Android ARM64, CPU-only baseline |
| GPU / NPU inference | Not implemented; no acceleration is claimed |
| Qualcomm QNN / HTP | Not implemented |
| Android assistant role | Not implemented |
| APK and source ZIP releases | GitHub Actions workflow |

## Model catalog and network use

The initial catalog offers selected Qwen2.5 GGUF quantizations hosted on public Hugging Face repositories. Downloads are initiated inside Qnet using Android DownloadManager; the app does not open a browser. The downloaded files are added to the local library and can then be loaded into the native engine.

Internet access is used only for model downloads and related transfer metadata. Chat prompts and inference remain on-device. Catalog entries and approximate sizes are an initial curated list, not a guarantee that every remote file will always be available. The app should show Android download failures rather than silently pretending a model was downloaded.

Users can also import their own GGUF files through Android's document picker.

## Compute and thermal behavior

The CPU thread setting controls the number of threads passed to llama.cpp when a model is loaded. It does not overclock the phone or directly control CPU, GPU, or NPU frequencies. Device diagnostics read public Android information, including thermal status where exposed by the OS.

The current inference backend is explicitly CPU-only. GPU and Qualcomm Hexagon/QNN/HTP acceleration are not connected. A SoC name or hardware string is only a hardware hint, not proof of a usable NPU runtime.

## Important limitations

- Device runtime validation is still required on physical phones and for each model architecture/quantization.
- Chat currently uses a basic text prompt, not model-specific chat templates.
- Token streaming, stop-generation cancellation, multi-chat persistence, model resume-download controls, automatic thermal throttling, and detailed GPU/NPU capability probing are not implemented yet.
- Model downloads use Android DownloadManager; downloads may continue in Android's download service and are subject to network and storage availability.
- Large models can exhaust available RAM or storage.
- The original `qnet_fullsize_q.svg` launcher asset has not yet been added.

## Build

Open the repository in Android Studio and allow Gradle sync. Build requirements: Android SDK 35, NDK 27.2.12479018, CMake 3.22.1, and Java 17.

Package: `app.qnet.mobile`
