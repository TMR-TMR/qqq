# Qnet

Qnet is an Android-first local-AI application focused on on-device inference, transparent hardware capability reporting, and privacy.

## Current development build: 0.3.0

This build introduces the first native inference integration based on upstream llama.cpp v1.1.1, built from source for Android ARM64.

| Area | Status |
|---|---|
| Dark glass-style UI and navigation | Implemented |
| Device profile using public Android APIs | Initial implementation |
| GGUF import, header validation, persistent library | Implemented |
| Native llama.cpp integration | Added; CI compilation and device runtime validation pending |
| GGUF model loading | Implemented in native bridge; device/model validation pending |
| Local text generation | Implemented in native bridge and chat UI; device/model validation pending |
| GPU / NPU inference | Not implemented; current native configuration explicitly uses CPU |
| Android assistant role | Not implemented |
| Automated APK and source ZIP releases | Implemented |

## Inference notes

- The native dependency is pinned to llama.cpp tag `v1.1.1`.
- The first backend targets `arm64-v8a` and explicitly sets `n_gpu_layers = 0`; it is a CPU baseline.
- The initial context window is 2048 tokens and generation is capped at 256 tokens in the chat UI.
- Large models require sufficient free RAM and internal storage. Loading may fail or be terminated by Android on memory-constrained devices.
- The app copies an imported model into its private app storage before passing a filesystem path to the native runtime.
- The native bridge is not yet validated on a physical Android device. Successful CI compilation does not by itself prove that every GGUF architecture or model will run correctly.

## Build

Open the repository in Android Studio and allow Gradle sync. The build requires Android SDK 35, NDK 27.2.12479018, CMake 3.22.1, and Java 17. Gradle configures CMake, which fetches the pinned llama.cpp source.

GitHub Actions builds a debug APK and exports the complete source ZIP. Pushes to `main` publish a GitHub prerelease with both files.

## Package

`app.qnet.mobile`

## Not yet implemented

GPU/NPU offload, Qualcomm QNN/HTP backend, advanced model compatibility checks, streamed token callbacks, cancellation, model management/cleanup, performance profiles, and Android assistant role.

The original `qnet_fullsize_q.svg` launcher asset has not yet been added. The repository currently uses the default Android launcher icon.
