# Qnet

Qnet is an Android-first, local-AI application focused on on-device inference, transparent hardware capability reporting, and privacy.

## Current release: 0.2.0

This release improves the local model library. GGUF imports are checked for the GGUF file signature, persisted across app restarts, deduplicated, and removable from the library.

| Area | Status |
|---|---|
| Android app foundation | Implemented |
| Dark glass-style UI and navigation | Implemented |
| Device profile using public Android APIs | Initial implementation |
| GGUF file selection and header validation | Implemented |
| Persistent model library and remove action | Implemented |
| GGUF / llama.cpp inference | Not implemented yet |
| GPU / NPU inference | Not implemented; compatibility research and device validation required |
| Android assistant role | Not implemented |
| Automated debug APK and source ZIP | Implemented |
| Automatic GitHub prerelease on main pushes | Configured |

## Build

Open the repository in a recent stable Android Studio, allow Gradle sync, then run the `:app` configuration.

GitHub Actions builds a debug APK and exports the complete project ZIP. Pushes to `main` also publish a GitHub prerelease containing both files.

## Package

`app.qnet.mobile`

## Important

Qnet distinguishes between hardware physically present, APIs exposed to apps, and acceleration actually supported by a specific runtime/model. No inference backend or benchmark is reported as working until implemented and tested.

The original `qnet_fullsize_q.svg` launcher asset has not yet been added. The repository currently uses the default Android launcher icon; import the owner's SVG before finalizing branded launcher assets.
