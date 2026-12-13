## YouTube! v0.02

### Bug Fixes & Playback Improvements
- **Fixed Floating Overlay Auto-Pause**: Armed a synchronous background transition guard and full visibility overrides (`onWindowVisibilityChanged`, `dispatchWindowVisibilityChanged`, `onVisibilityChanged`, `pagehide`/`freeze` suppression) so videos keep playing smoothly when pressing Home instead of pausing automatically.
- **Fixed Regular YouTube Videos in Floating Overlay**: Added smart active-`<video>` targeting (`.html5-main-video` priority) and ancestor CSS untransforming so standard 16:9 videos render full-bleed inside the rounded floating window just as cleanly as Shorts.
- **Fixed Desynced & Inverted Play/Pause Controls**: Eliminated a double-toggle race between the floating overlay HUD and notification transport controls, and added real-time 500ms HTML5 `<video>` state syncing so Play/Pause, seek ±10s, timer, progress bar, and notification controls always match actual playback state.

### Repository & Release Tooling
- **Fastlane Store Metadata**: Added v0.02 changelog (`2.txt`), 5 phone screenshot placeholders (`1.png`–`5.png`), and feature graphic placeholder ready for replacement.
- **Complete Repository Docs**: Added `LICENSE`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `SECURITY.md`, `CHANGELOG.md`, GitHub issue forms, and pull request template.
