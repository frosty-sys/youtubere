# Changelog

All notable changes to **YouTube!** (`com.frostysys.youtube.re`) are documented in this file.

## [0.05] - 2026-12-22

### Added
- Separate default floating overlay size sliders in Settings for normal videos (`45%`–`95%`) and Shorts (`30%`–`82%`), scaled proportionally in landscape.
- YouTube Website Theme selector (`System Auto`, `Light`, `Dark`) in Settings (`Appearance`), applying YouTube's native theme preferences first (`PREF` cookie `f6` bitmask, `dark` attribute, `color-scheme`, and WebView darkening) with fallback styling only if native theming does not activate.
- Fastlane store changelog (`5.txt`) and `v0.05` release metadata.

### Changed
- Raised the maximum pinch-to-zoom cap slightly for Shorts in the floating overlay (`84%` width / `82%` height) while keeping regular video limits unchanged.

### Fixed
- Fixed YouTube staying in light mode when the device is in dark mode by syncing native YouTube theme preferences and WebView dark mode settings.

## [0.04] - 2026-12-13

### Added
- Modernized floating video player design with custom Material-Rounded vector icons, subtle gradient scrims, glassmorphic circular buttons, and smooth fade transitions.
- Interactive two-finger pinch-to-resize on the floating overlay with centered aspect-ratio scaling and a live scale percentage pill indicator.
- Settings option (`Custom Floating Player Controls`) to switch the floating overlay to YouTube's native controls for subtitles, quality, and native seek — tapping YouTube's fullscreen button expands straight into fullscreen in the app.
- Settings option (`Next & Previous in Floating Player`, disabled by default) with working Next/Previous navigation for both regular watch videos and Shorts.
- Fastlane store changelog (`4.txt`) and `v0.04` release metadata.

### Changed
- Simplified the floating overlay top bar by replacing the old back button with a dedicated Fullscreen button alongside Close and Audio-Only.

### Fixed
- Fixed optional No-Cookie YouTube (`yout-ube.com` / `youtube-nocookie.com`) background overlay rendering full-bleed reliably instead of showing a blank frame.
- Fixed dialogs (Update reminder, Setup Wizard, Google Sign-In, Download popup) appearing shifted toward the bottom on Samsung Galaxy S24 / Android 17 (One UI).
- Fixed UI lag and slow Download/Files button response by moving MediaStore/StatFs I/O off the main thread, deferring popup WebView mounting by one frame, throttling DOM image fixes, and avoiding redundant root Compose recompositions.

## [0.03] - 2026-12-13

### Fixed
- Fixed background floating overlay videos automatically pausing after ~2 seconds by replacing the short transition guard with persistent overlay playback protection and intercepting unauthorized `HTMLMediaElement.prototype.pause` and `MediaSession` pause triggers.
- Synced overlay Play/Pause/Seek/Next actions with YouTube's internal `#movie_player` controller so YouTube no longer force-pauses playback due to internal state mismatch.
- Overrode `onVisibilityAggregated` and `onWindowFocusChanged` in `BackgroundPlayWebView`, hardened `Document.prototype` visibility/`hasFocus()` checks, and skipped background cache trimming and duplicate notification updates while the floating overlay service is active.

### Added
- Fastlane store changelog (`3.txt`) and `v0.03` release metadata.

## [0.02] - 2026-12-12

### Fixed
- Fixed floating system overlay videos automatically pausing when leaving the app to background play.
- Fixed regular 16:9 YouTube videos not appearing properly inside the floating overlay by selecting the active `.html5-main-video` element and untransforming ancestor containers.
- Fixed inverted and out-of-sync Play/Pause controls between the floating overlay HUD and notification bar by eliminating double-toggles and syncing directly with the live HTML5 `<video>` state every 500ms.

### Added
- Fastlane store metadata changelog (`2.txt`), 5 placeholder phone screenshots (`1.png`–`5.png`), and feature graphic placeholder.
- Complete repository files: `LICENSE`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `SECURITY.md`, `CHANGELOG.md`, GitHub issue templates, pull request template, and funding template.

## [0.01] - 2026-12-11

### Added
- Custom system floating overlay video player using `SYSTEM_ALERT_WINDOW` (`Display over other apps`).
- Setting to disable/enable the custom fullscreen video player controls.
- Migrated application ID to `com.frostysys.youtube.re`.
- Multi-source video downloads (SSYouTube, SaveFrom, custom sources), background download queue manager, local downloads search, offline player with playback speed controls, background media notification, and storage cache cleaner.
- GitHub Actions signed universal release APK workflow and Fastlane setup.
