# Qnet

Qnet is an Android-first, local-AI application focused on on-device inference, transparent hardware capability reporting, and privacy.

## Project status

This is the real Android application repository. The initial foundation includes a Kotlin + Jetpack Compose app, a Liquid Glass-inspired dark interface, basic navigation, device information from public Android APIs, and local GGUF file selection.

| Area | Status |
|---|---|
| Android app foundation | Implemented |
| Initial glass-style UI and navigation | Implemented |
| Device profile (public Android APIs) | Initial implementation |
| Local GGUF file selection | Initial implementation |
| GGUF / llama.cpp inference | Not implemented yet |
| GPU / NPU inference | Not implemented; compatibility research required |
| Android assistant role | Not implemented |
| Automated debug APK build | GitHub Actions configured |

## Build

Open the repository in Android Studio (recent stable version), allow Gradle sync, then run the `:app` configuration.

GitHub Actions builds a debug APK on pushes and pull requests and uploads it as a workflow artifact.

## Package

`app.qnet.mobile`

## Important

Qnet distinguishes between hardware physically present, APIs exposed to apps, and acceleration actually supported by a specific runtime/model. No inference backend or benchmark is reported as working until implemented and tested.

The original Qnet SVG launcher logo has not yet been added. Import the owner's `qnet_fullsize_q.svg` asset before finalizing the branded launcher icon.
