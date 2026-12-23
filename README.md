# YouTube! (`com.frostysys.youtube.re`)

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Android Min SDK](https://img.shields.io/badge/Android-6.0%2B%20(API%2023)-brightgreen.svg)](app/build.gradle.kts)
[![Version](https://img.shields.io/badge/Version-v0.05-blue.svg)](RELEASE_NOTES.md)

A fast, lightweight Android YouTube client built with Kotlin and Jetpack Compose featuring a custom system-level floating overlay video player, background audio controls, multi-source video downloads, and local offline playback.

## Features

- **Modern System Floating Overlay Player**: Watch standard YouTube videos, Shorts, No-Cookie embeds, and downloaded media over other apps (`SYSTEM_ALERT_WINDOW`) — with rounded corners, interactive pinch-to-resize (with expanded Shorts zoom cap), separate default overlay sizes for videos and Shorts, one-tap Fullscreen return, optional Next/Previous buttons, or YouTube's native controls & subtitles inside the floating window.
- **YouTube Website Theme Control**: Choose System Auto, Light, or Dark in Settings using YouTube's native theme preferences first with automatic fallback only when needed.
- **Background Audio Playback**: Long-press the floating overlay (or tap Audio-Only) to keep listening in the background with rich notification bar controls (Play/Pause, Previous, Next, thumbnail, and remaining duration).
- **Custom or Native Fullscreen Player**: Enjoy custom fullscreen video controls (seek ±10s, playback speed `0.5x`–`2x`, orientation toggle, screen lock) or disable the custom fullscreen player in Settings to use YouTube's native fullscreen controls.
- **Multi-Source Video Downloads & Queue Manager**: Download videos via SSYouTube, SaveFrom, or custom download sources with a background download queue, remaining MB progress indicator, local search, format selection (`MP4`, `MKV`, `WEBM`, `MP3`, `M4A`), and automatic saving to `Downloads/YouTube! Downloads`.
- **Offline Video Player**: Built-in offline player with playback speed controls (`0.5x`–`2x`), custom gesture controls, landscape immersion, and floating overlay handoff.
- **Default YouTube Link Handler**: Open `youtube.com`, `m.youtube.com`, and `youtu.be` links directly in YouTube! from any app.
- **Storage & Media Cache Cleaner**: Inspect temporary cache usage and reclaim storage space directly from Settings.

## Screenshots

> Placeholder screenshots are stored in `fastlane/metadata/android/en-US/images/phoneScreenshots/` (`1.png`–`5.png`). Replace them with real captures anytime.

| Home Feed | Fullscreen Player | Floating Overlay | Downloads & Queue | Settings & Cache |
| :---: | :---: | :---: | :---: | :---: |
| ![Home Feed](fastlane/metadata/android/en-US/images/phoneScreenshots/1.png) | ![Fullscreen Player](fastlane/metadata/android/en-US/images/phoneScreenshots/2.png) | ![Floating Overlay](fastlane/metadata/android/en-US/images/phoneScreenshots/3.png) | ![Downloads & Queue](fastlane/metadata/android/en-US/images/phoneScreenshots/4.png) | ![Settings & Cache](fastlane/metadata/android/en-US/images/phoneScreenshots/5.png) |

## Building

### Requirements

- JDK 17
- Android SDK (API 36)
- Gradle (wrapper included)

### Debug APK

```bash
./gradlew :app:assembleDebug
```

### Signed Release APK (GitHub Actions)

Configure the following repository secrets for `.github/workflows/build.yml` in your forked repo:

| Secret | Description |
| --- | --- |
| `KEYSTORE_BASE64` | Base64-encoded release `.jks` keystore |
| `KEYSTORE_PASSWORD` | Keystore password (or `STORE_PASSWORD`) |
| `KEY_ALIAS` | Key alias inside the keystore |
| `KEY_PASSWORD` | Private key password |

Push to `main`, push a `v*` tag, or trigger **Actions → Create and build signed APK and source code** manually to produce a signed universal APK (`YouTube-RE-v<version>.apk`) and source code archive.

## Package Info

- **App Name**: YouTube!
- **Application ID**: `com.frostysys.youtube.re`
- **Current Version**: `0.05` (`versionCode = 5`)
- **Minimum Android Version**: Android 6.0 (API 23)
- **Target Android Version**: Android 16 (API 36)

## Documentation & Community

- [Release Notes](RELEASE_NOTES.md)
- [Changelog](CHANGELOG.md)
- [Contributing Guide](CONTRIBUTING.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)
- [Security Policy](SECURITY.md)
- [GNU GPLv3 License](LICENSE)
