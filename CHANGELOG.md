# Changelog

All notable changes to **YouTube!** (`com.frostysys.youtube.re`) are documented in this file.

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
