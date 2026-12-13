## YouTube! v0.03

### Bug Fixes & Background Playback
- **Fixed 2-Second Auto-Pause in Floating Overlay**: Replaced the short transition-only guard with persistent overlay playback protection, direct YouTube `#movie_player` state syncing (`playVideo()` / `pauseVideo()`), and `HTMLMediaElement.prototype.pause` + `MediaSession` pause interception so videos keep playing continuously in the floating window and audio-only background mode.
- **Hardened WebView Visibility & Focus Handling**: Added `onVisibilityAggregated` and `onWindowFocusChanged` overrides in `BackgroundPlayWebView`, patched `Document.prototype` visibility/`hasFocus()` and overlay blur events, and prevented background memory trim from flushing active WebView media buffers during overlay playback.
- **Automatic Recovery & Clean Pause Controls**: Added involuntary-pause recovery in `FloatingOverlayService` while ensuring manual Pause taps, video completion, and Next/Previous transitions work immediately and reliably.

### Release & Fastlane
- **Version Bump**: Updated to `v0.03` (`versionCode = 3`) with Fastlane changelog (`3.txt`) and synchronized release documentation.
