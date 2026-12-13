## YouTube! v0.04

### Modern Floating Video Player
- **Redesigned Modern UI & Vector Icons**: Replaced outdated stock icons with crisp Material-Rounded vector icons, smooth top/bottom gradient scrims, glassmorphic buttons, and fluid fade animations.
- **Simplified Top Bar with Direct Fullscreen Button**: Removed the redundant back button in favor of a dedicated Fullscreen button alongside Close and Audio-Only, opening the active video straight into fullscreen playback.
- **Interactive Pinch-to-Resize**: Smoothly pinch the floating video player larger or smaller with two fingers while preserving aspect ratio and displaying a live scale percentage indicator.
- **Native YouTube Controls Mode in Overlay**: Added a Settings toggle (`Custom Floating Player Controls`) to disable custom overlay controls and use YouTube's native player controls, subtitles/captions, and quality picker inside the floating window — tapping YouTube's fullscreen button opens the app directly into fullscreen.
- **Working Optional Next & Previous Controls**: Upgraded Next/Previous playback navigation for both regular videos and Shorts, disabled by default in the floating player with a Settings toggle to enable anytime.
- **Fixed No-Cookie YouTube Overlay Mode**: Fixed the optional No-Cookie YouTube (`yout-ube.com` / `youtube-nocookie.com`) background overlay so videos render full-bleed properly without blank frames.

### Performance & Android 17 / One UI Fixes
- **Fixed Downward-Shifted Dialogs on Android 17 / Samsung One UI**: Switched the base theme to Material and enforced centered safe-area dialog layout so update reminders, setup wizard, sign-in, and download popups stay cleanly centered.
- **Eliminated Lag & Slow Button Opens**: Moved MediaStore download scans and `StatFs` storage checks off the main thread, deferred popup WebView initialization by one frame so Download and Files buttons open instantaneously, throttled DOM image fixes, and eliminated redundant UI recompositions.
