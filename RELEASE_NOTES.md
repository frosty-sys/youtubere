## YouTube! v0.05

### Floating Overlay Sizing & Shorts Zoom
- **Expanded Shorts Max Zoom**: Raised the maximum pinch-to-zoom cap slightly for Shorts inside the floating background player (`84%` width / `82%` height) while keeping regular video limits unchanged.
- **Separate Default Overlay Sizes (Videos & Shorts)**: Added independent Settings sliders (`Default Video Overlay Size` and `Default Shorts Overlay Size`) under Background Play & Overlay so normal videos and Shorts each open at your preferred size and scale proportionally in landscape.

### Theme & Appearance
- **YouTube Website Theme Control (System Auto / Light / Dark)**: Added a theme selector in Settings (`Appearance`) to pick System Auto, Light, or Dark for the YouTube website. It uses YouTube's native theme preferences first (`PREF` cookie, `dark` attribute, `color-scheme`, and WebView darkening) and only applies lightweight fallback styling if the page doesn't switch automatically.
- **Fixed Light Mode on Dark Mode Devices**: Synced YouTube's native dark theme cookie and WebView dark mode settings so YouTube follows dark mode properly.
