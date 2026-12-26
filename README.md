# YiClean — Clean Android Client for Stock-Firmware Yi Home Cameras

[![Android CI](https://github.com/bonuxq/YiClean/actions/workflows/ci.yml/badge.svg)](https://github.com/bonuxq/YiClean/actions/workflows/ci.yml)
[![Latest Release](https://img.shields.io/github/v/release/bonuxq/YiClean)](https://github.com/bonuxq/YiClean/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**YiClean** is a lightweight, ad-free, paywall-free native Android client (Kotlin + Jetpack Compose) for **stock-firmware Yi Home / Kami cameras** — no custom firmware (`yi-hack`) required, works remotely across networks and countries over Yi's TNP / TUTK P2P & Relay transports.

## Why?
The official Yi Home app aggressively injects full-screen ads, delays camera loading, and pushes cloud subscription popups even when you only want to watch live video or play back recordings from your own **microSD card**. YiClean strips all ads, trackers, and subscription paywalls while keeping full feature parity with stock cameras.

## Features
- **Zero ads, zero cloud paywalls, zero analytics SDKs.**
- **Multilingual UI**: English, Українська (Ukrainian), and Русский (Russian) with automatic system locale detection, Android 13+ per-app language support, and an in-app language switcher.
- **Cloud login & device discovery** (Europe, USA, Asia/Singapore, China) with clear human-readable error messages and camera PIN unlock support.
- **Accurate real-time online/offline status** via P2P probe (`PPPP_CheckDevOnline`) with last-seen timestamps for offline cameras.
- **Live HD / SD streaming** over **TNP** (P2P + automatic Relay fallback) and legacy **TUTK** transports, with hardware H.264 / H.265 `MediaCodec` decoding, pinch-to-zoom, and landscape fullscreen.
- **Full microSD archive playback**:
  - 30-day calendar index (`IOTYPE_GET_SD_INDEX_REQ` / `5136`) highlighting days with recordings.
  - Complete timeline retrieval (`IOTYPE_GET_SD_FILE_REQ` / `5138` with automatic 4×6h chunked `9031` fallback for older firmware) + automatic UTC/GMT+8 camera timezone alignment.
  - Interactive 24-hour scrubber bar (tap or drag to seek), playback speed selector (`1x / 2x / 4x`), and live SD playback clock.
- **PTZ controls**: 8-way press-and-hold directional pad, Home position, Presets (save / jump / delete), and Motion Tracking toggle.
- **Two-way audio (Talkback)**: real-time AAC-LC 16 kHz microphone encoding (`AudioRecord` + `AcousticEchoCanceler` + `MediaCodec`) encrypted over TNP/TUTK audio channels.
- **Local snapshots & MP4 video recording**: zero-reencode H.264/H.265 `MediaMuxer` recording saved directly to `Movies/YiClean/` and JPEG snapshots saved to `Pictures/YiClean/`.
- **Camera settings over P2P**: Camera On/Off (sleep), Status LED On/Off, 180° Image Flip, IR Night Vision (`Auto / On / Off`), Speaker Volume, microSD status & format, and remote Reboot.

## Native P2P Libraries Setup
YiClean communicates with stock Yi cameras using 4 minimal native P2P transport libraries (`libPPPP_API.so`, `libIOTCAPIs.so`, `libAVAPIs.so`, `libsCHL.so`) extracted from an official Yi Home Android package.

If they are not already present in `app/src/main/jniLibs/arm64-v8a/`, extract them from an official Yi Home `.apk` / `.xapk` using the included helper script:

```bash
python scripts/extract_p2p_libs.py path/to/yihome.xapk
```

## Building
Requires JDK 17+ and Android SDK (`compileSdk = 36`, `minSdk = 26`).

```bash
# Run protocol & media unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build signed release APK (provide keystore via env vars or gitignored keystore.properties)
./gradlew assembleRelease
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk` and the release APK at `app/build/outputs/apk/release/app-release.apk`.

To sign a release build locally without committing secrets, either export `YICLEAN_KEYSTORE_PATH`, `YICLEAN_KEYSTORE_PASSWORD`, `YICLEAN_KEY_ALIAS`, `YICLEAN_KEY_PASSWORD` or create a gitignored `keystore.properties` in the project root with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.

## Architecture
- `com.bonux.yihome.cloud` — Yi Cloud API client (`/v4/users/login`, `/v5/devices/list`, `/v4/tnp/device_info`, `/v5/devices/password`), HMAC/AES crypto, and real-time P2P online probing.
- `com.bonux.yihome.p2p` — TNP (`TnpCameraClient`) and TUTK (`TutkCameraClient`) binary protocols, packet framing, channel-isolated video reordering, SD archive queries, PTZ, talkback, and camera settings.
- `com.bonux.yihome.media` — Hardware `VideoDecoder` (H.264/H.265), `AudioDecoder` (AAC/ADTS + G.711), `TalkbackEncoder` (AAC-LC), `Mp4ClipRecorder` (`MediaMuxer`), and `SnapshotSaver`.
- `com.bonux.yihome.ui` — Jetpack Compose UI (`LoginScreen`, `CameraListScreen`, `CameraPlayerScreen`, `PtzControlPanel`, `CameraSettingsDialog`).

## Disclaimer
This is an independent, unofficial client created for personal interoperability with hardware you own. Not affiliated with Yi Technology / Kami Vision.
