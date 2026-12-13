# YouTube! (`com.frostysys.youtube.re`)

A fast, lightweight Android YouTube client built with Kotlin and Jetpack Compose featuring custom system-level floating overlay video playback, background audio controls, multi-source video downloads, and local offline playback.

## Features

- **Custom System Floating Overlay Player**: Watch YouTube videos and downloaded media over other apps using Android's `Display over other apps` permission (`SYSTEM_ALERT_WINDOW`) — with rounded corners, drag-to-move, 3-step resizing, seek controls, Shorts & landscape framing, and seamless live stream continuation without restarting.
- **Background Audio Playback**: Long-press the floating overlay (or tap Audio-Only) to keep listening in the background with rich notification bar controls (Play/Pause, Previous, Next, thumbnail, and remaining duration).
- **Custom or Native Fullscreen Player**: Enjoy custom fullscreen video controls (seek ±10s, playback speed 0.5x–2x, orientation toggle, screen lock) or disable the custom fullscreen player in Settings to use YouTube's native fullscreen controls.
- **Multi-Source Video Downloads & Queue Manager**: Download videos via SSYouTube, SaveFrom, or your own custom download sources with a background download queue, remaining MB progress indicator, local search, format selection (`MP4`, `MKV`, `WEBM`, `MP3`, `M4A`), and automatic saving to `Downloads/YouTube! Downloads`.
- **Offline Video Player**: Built-in offline player with playback speed controls (`0.5x`–`2x`), custom gesture controls, landscape immersion, and floating overlay handoff.
- **Default YouTube Link Handler**: Open `youtube.com`, `m.youtube.com`, and `youtu.be` links directly in YouTube! from any app.
- **Storage & Media Cache Cleaner**: Inspect temporary cache usage and reclaim storage space directly from Settings.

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
- **Minimum Android Version**: Android 6.0 (API 23)
- **Target Android Version**: Android 16 (API 36)
