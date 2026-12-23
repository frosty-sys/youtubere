package com.frostysys.youtube.re.webview

import android.net.Uri
import android.webkit.WebResourceResponse
import com.frostysys.youtube.re.model.YouTubeThemeMode
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean

object YouTubeOptimizationScripts {

  val dotDomainSupported = AtomicBoolean(true)

  private val blockedHostKeywords =
    listOf(
      "doubleclick.net",
      "googlesyndication.com",
      "googleadservices.com",
      "google-analytics.com",
      "googletagmanager.com",
      "adservice.google.",
      "imasdk.googleapis.com",
      "pagead2.googlesyndication.com",
    )

  private val blockedPathKeywords =
    listOf(
      "/pagead/",
      "/get_midroll_info",
      "/api/stats/ads",
      "/ptracking",
    )

  fun shouldBlockRequest(url: String): Boolean {
    val lower = url.lowercase()
    if (blockedHostKeywords.any { lower.contains(it) }) return true
    if (blockedPathKeywords.any { lower.contains(it) }) return true
    return false
  }

  fun emptyResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

  private val watchParamRegex = Regex("[?&]v=([A-Za-z0-9_-]{6,})")

  fun extractVideoId(url: String?): String {
    if (url.isNullOrBlank()) return ""
    return runCatching {
      val uri = java.net.URI(url.trim())
      val host = (uri.host ?: "").lowercase()
      val path = uri.path ?: ""
      val query = uri.rawQuery ?: ""
      when {
        host == "youtu.be" || host.endsWith(".youtu.be") ->
          path.removePrefix("/").substringBefore("/").substringBefore("?")
        path.startsWith("/watch") ->
          query.split("&")
            .firstOrNull { it.startsWith("v=") }
            ?.removePrefix("v=")
            ?.substringBefore("#")
            .orEmpty()
        path.startsWith("/shorts/") ->
          path.removePrefix("/shorts/").substringBefore("/").substringBefore("?")
        path.startsWith("/live/") ->
          path.removePrefix("/live/").substringBefore("/").substringBefore("?")
        path.startsWith("/embed/") ->
          path.removePrefix("/embed/").substringBefore("/").substringBefore("?")
        else -> ""
      }
    }.getOrDefault("").ifBlank {
      watchParamRegex.find(url)?.groupValues?.getOrNull(1).orEmpty()
    }
  }

  fun isWatchUrl(url: String?): Boolean = extractVideoId(url).isNotEmpty()

  fun isShortsUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return runCatching {
      val path = Uri.parse(url).path ?: ""
      path.startsWith("/shorts/")
    }.getOrDefault(false)
  }

  fun computeVideoAspectRatio(
    isShorts: Boolean,
    videoWidth: Int,
    videoHeight: Int,
  ): Float {
    if (isShorts) {
      if (videoWidth > 0 && videoHeight > 0 && videoHeight > videoWidth) {
        return (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.48f, 0.8f)
      }
      return 9f / 16f
    }
    if (videoWidth > 0 && videoHeight > 0) {
      return (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.48f, 2.2f)
    }
    return 16f / 9f
  }

  /**
   * Returns (maxWidthFraction, maxHeightFraction) for the floating overlay.
   * Shorts allow a slightly larger cap so vertical videos remain comfortable on mobile screens.
   */
  fun overlayMaxFractions(vertical: Boolean): Pair<Float, Float> =
    if (vertical) 0.84f to 0.82f else 0.96f to 0.56f

  /**
   * Computes the default overlay width fraction of screen width from user-configured portrait
   * percentages while scaling proportionally in landscape orientation.
   */
  fun computeDefaultOverlayWidthFraction(
    vertical: Boolean,
    isDeviceLandscape: Boolean,
    videoDefaultPercent: Int,
    shortsDefaultPercent: Int,
  ): Float {
    return if (vertical) {
      val portraitFrac = (shortsDefaultPercent.coerceIn(30, 82) / 100f)
      if (isDeviceLandscape) (portraitFrac * 0.60f).coerceIn(0.20f, 0.48f) else portraitFrac
    } else {
      val portraitFrac = (videoDefaultPercent.coerceIn(45, 95) / 100f)
      if (isDeviceLandscape) (portraitFrac * 0.62f).coerceIn(0.28f, 0.64f) else portraitFrac
    }
  }

  /**
   * Updates only YouTube's `f6` theme bitmask inside an existing `PREF` cookie value while
   * preserving all other preferences (language, region, autoplay, etc.).
   *
   * - `DARK`: sets bit `0x400` and clears `0x80000` (YouTube native dark theme)
   * - `LIGHT`: clears bit `0x400` and sets `0x80000` (YouTube native light theme)
   * - `SYSTEM_AUTO`: clears both `0x400` and `0x80000` (YouTube follows device theme)
   */
  fun updateYoutubePrefCookieValue(existingPref: String?, mode: YouTubeThemeMode): String {
    val entries = linkedMapOf<String, String>()
    if (!existingPref.isNullOrBlank()) {
      existingPref.split("&").forEach { part ->
        val idx = part.indexOf('=')
        if (idx > 0) {
          val k = part.substring(0, idx).trim()
          val v = part.substring(idx + 1).trim()
          if (k.isNotEmpty()) entries[k] = v
        }
      }
    }
    val currentF6 = entries["f6"]?.toLongOrNull(16) ?: 0L
    val cleared = currentF6 and (0x400L or 0x80000L).inv()
    val updatedF6 =
      when (mode) {
        YouTubeThemeMode.DARK -> cleared or 0x400L
        YouTubeThemeMode.LIGHT -> cleared or 0x80000L
        YouTubeThemeMode.SYSTEM_AUTO -> cleared
      }
    if (updatedF6 == 0L) {
      entries.remove("f6")
    } else {
      entries["f6"] = updatedF6.toString(16)
    }
    return entries.entries.joinToString("&") { "${it.key}=${it.value}" }
  }

  fun extractPrefCookieFromHeader(cookieHeader: String?): String? {
    if (cookieHeader.isNullOrBlank()) return null
    return cookieHeader.split(";")
      .map { it.trim() }
      .firstOrNull { it.startsWith("PREF=") }
      ?.removePrefix("PREF=")
  }

  fun isNonShortsVideoUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return runCatching {
      val uri = Uri.parse(url)
      val path = uri.path ?: ""
      (path.startsWith("/watch") && !uri.getQueryParameter("v").isNullOrBlank()) ||
        path.startsWith("/live/")
    }.getOrDefault(false)
  }

  fun toCleanNonDotUrl(url: String?): String {
    if (url.isNullOrBlank()) return "https://m.youtube.com/"
    return url
      .replaceFirst("://m.youtube.com.", "://m.youtube.com")
      .replaceFirst("://www.youtube.com.", "://www.youtube.com")
      .replaceFirst("://youtube.com.", "://youtube.com")
  }

  /**
   * Builds the fallback `m.yout-ube.com` URL by inserting `-` into the `youtube` host
   * (e.g. `https://m.youtube.com/watch?v=abc` -> `https://m.yout-ube.com/watch?v=abc`).
   * Disabled by default; used only when direct YouTube overlay streaming fails or when forced in Settings.
   */
  fun toYoutDashOverlayUrl(url: String?, videoIdFallback: String = ""): String {
    val vid = extractVideoId(url).ifBlank { videoIdFallback }
    if (!url.isNullOrBlank()) {
      val clean = toCleanNonDotUrl(url)
      if (clean.contains("youtube.com")) {
        return clean
          .replaceFirst("://m.youtube.com", "://m.yout-ube.com")
          .replaceFirst("://www.youtube.com", "://www.yout-ube.com")
          .replaceFirst("://youtube.com", "://m.yout-ube.com")
      }
    }
    return if (vid.isNotBlank()) {
      "https://m.yout-ube.com/watch?v=$vid"
    } else {
      "https://m.yout-ube.com/"
    }
  }

  /**
   * Builds a clean privacy-enhanced `youtube-nocookie.com/embed/` URL for No-Cookie overlay mode
   * so embedded videos render full-bleed reliably inside the floating overlay window.
   */
  fun toNoCookieEmbedUrl(
    url: String?,
    videoIdFallback: String = "",
    showControls: Boolean = true,
  ): String {
    val vid = extractVideoId(url).ifBlank { videoIdFallback }
    if (vid.isBlank()) return toYoutDashOverlayUrl(url, videoIdFallback)
    val controlsParam = if (showControls) 1 else 0
    return "https://www.youtube-nocookie.com/embed/$vid?autoplay=1&playsinline=1&rel=0&modestbranding=1&enablejsapi=1&controls=$controlsParam"
  }

  /**
   * Rewrites non-Shorts YouTube video links (e.g., https://m.youtube.com/watch?v=...)
   * to include a trailing dot on the domain (https://m.youtube.com./watch?v=...) to bypass ads.
   */
  fun toDotBypassUrlIfNeeded(url: String?): String? {
    if (url.isNullOrBlank()) return null
    return runCatching {
      val uri = Uri.parse(url)
      val scheme = uri.scheme?.lowercase() ?: return null
      if (scheme != "http" && scheme != "https") return null
      val host = uri.host?.lowercase() ?: return null
      val path = uri.path ?: ""

      if (isNonShortsVideoUrl(url) && dotDomainSupported.get()) {
        if (host == "m.youtube.com" || host == "www.youtube.com" || host == "youtube.com") {
          val dotHost = "$host."
          val pathAndQuery = buildString {
            append(uri.encodedPath?.ifBlank { "/" } ?: "/")
            val q = uri.encodedQuery
            if (!q.isNullOrBlank()) append("?").append(q)
            val f = uri.encodedFragment
            if (!f.isNullOrBlank()) append("#").append(f)
          }
          return "$scheme://$dotHost$pathAndQuery"
        }
      } else if (path.startsWith("/shorts/") && host.endsWith("youtube.com.")) {
        val cleanHost = host.removeSuffix(".")
        val pathAndQuery = buildString {
          append(uri.encodedPath ?: "/")
          val q = uri.encodedQuery
          if (!q.isNullOrBlank()) append("?").append(q)
          val f = uri.encodedFragment
          if (!f.isNullOrBlank()) append("#").append(f)
        }
        return "$scheme://$cleanHost$pathAndQuery"
      }
      null
    }.getOrNull()
  }

  /**
   * Normalizes an external YouTube deep link from another app (`youtu.be`, `www.youtube.com`,
   * `youtube.com`, `m.youtube.com`, `music.youtube.com`, or `vnd.youtube:...`) into a mobile
   * YouTube URL (with `.` ad-bypass automatically applied for non-Shorts video URLs).
   */
  fun normalizeExternalYoutubeUrl(rawUrl: String?): String? {
    if (rawUrl.isNullOrBlank()) return null
    return runCatching {
      val trimmed = rawUrl.trim()
      if (trimmed.startsWith("vnd.youtube:", ignoreCase = true)) {
        val afterScheme =
          trimmed.substringAfter(':').removePrefix("//").trimStart('/')
        val videoIdPart = afterScheme.substringBefore('?').substringBefore('&').substringBefore('/')
        val queryPart =
          if (afterScheme.contains('?')) afterScheme.substringAfter('?') else ""
        if (videoIdPart.isBlank()) return@runCatching null
        val watchUrl =
          buildString {
            append("https://m.youtube.com/watch?v=").append(videoIdPart)
            if (queryPart.isNotBlank()) append("&").append(queryPart)
          }
        return@runCatching toDotBypassUrlIfNeeded(watchUrl) ?: watchUrl
      }

      val uri = Uri.parse(trimmed)
      val scheme = uri.scheme?.lowercase() ?: return@runCatching null
      if (scheme != "http" && scheme != "https") return@runCatching null
      val host = uri.host?.lowercase()?.removeSuffix(".") ?: return@runCatching null
      val path = uri.encodedPath ?: "/"

      val normalizedUrl =
        when {
          host == "youtu.be" -> {
            val cleanSeg = path.trimStart('/').substringBefore('/')
            if (cleanSeg.isBlank()) {
              "https://m.youtube.com/"
            } else {
              val q = uri.encodedQuery
              val f = uri.encodedFragment
              buildString {
                append("https://m.youtube.com/watch?v=").append(cleanSeg)
                if (!q.isNullOrBlank()) append("&").append(q)
                if (!f.isNullOrBlank()) append("#").append(f)
              }
            }
          }
          host == "youtube.com" ||
            host == "www.youtube.com" ||
            host == "m.youtube.com" ||
            host == "music.youtube.com" ||
            host == "youtube-nocookie.com" ||
            host == "www.youtube-nocookie.com" -> {
            if (path.startsWith("/embed/")) {
              val vid = path.removePrefix("/embed/").substringBefore('/')
              val q = uri.encodedQuery
              if (vid.isNotBlank()) {
                buildString {
                  append("https://m.youtube.com/watch?v=").append(vid)
                  if (!q.isNullOrBlank()) append("&").append(q)
                }
              } else {
                "https://m.youtube.com/"
              }
            } else {
              val q = uri.encodedQuery
              val f = uri.encodedFragment
              buildString {
                append("https://m.youtube.com").append(path.ifBlank { "/" })
                if (!q.isNullOrBlank()) append("?").append(q)
                if (!f.isNullOrBlank()) append("#").append(f)
              }
            }
          }
          else -> return@runCatching null
        }

      toDotBypassUrlIfNeeded(normalizedUrl) ?: normalizedUrl
    }.getOrNull()
  }

  /**
   * Strips default WebView/YouTube HTML5 overlay controls & surrounding webpage chrome so only
   * the raw video frames display beneath our custom Compose screen overlay.
   */
  val CUSTOM_OVERLAY_STRIP_JS =
    """
    (function() {
      try {
        var sid = 'yt-lite-custom-overlay-strip';
        if (!document.getElementById(sid)) {
          var st = document.createElement('style');
          st.id = sid;
          st.textContent = [
            'html, body { background: #000 !important; margin: 0 !important; padding: 0 !important; overflow: hidden !important; width: 100vw !important; height: 100vh !important; }',
            'ytm-mobile-topbar-renderer, ytm-pivot-bar-renderer, .watch-below-the-player, ytm-item-section-renderer, ytm-comment-section-renderer, .player-controls-content, .ytp-chrome-top, .ytp-chrome-bottom, .ytp-gradient-top, .ytp-gradient-bottom, .ytp-bezel, .ytp-spinner, .ytm-shorts-player-controls, ytm-reel-player-overlay-renderer { display: none !important; opacity: 0 !important; pointer-events: none !important; }',
            'video::-webkit-media-controls, video::-webkit-media-controls-enclosure, video::-webkit-media-controls-panel { display: none !important; -webkit-appearance: none !important; }',
            'video { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; max-width: 100vw !important; max-height: 100vh !important; object-fit: contain !important; background: #000 !important; z-index: 2147483646 !important; }'
          ].join('\n');
          (document.head || document.documentElement).appendChild(st);
        }
        var v = document.querySelector('video');
        if (v) {
          v.controls = false;
          v.removeAttribute('controls');
          v.playsInline = true;
        }
      } catch(e) {}
    })();
    """.trimIndent()

  val CORE_INJECTION_JS =
    """
    (function() {
      try {
        var STYLE_ID = 'yt-lite-opt-style';
        if (!document.getElementById(STYLE_ID)) {
          var style = document.createElement('style');
          style.id = STYLE_ID;
          style.textContent = [
            '*, *::before, *::after {',
            '  -webkit-tap-highlight-color: transparent !important;',
            '  -webkit-touch-callout: none !important;',
            '  outline: none !important;',
            '}',
            '*:focus, *:focus-visible, *:active, a:focus, button:focus {',
            '  outline: none !important;',
            '  box-shadow: none !important;',
            '  -webkit-tap-highlight-color: transparent !important;',
            '}',
            'a, button, ytm-compact-video-renderer, ytm-video-with-context-renderer, ytm-rich-item-renderer, ytm-pivot-bar-item-renderer, ytm-chip-cloud-chip-renderer {',
            '  -webkit-user-select: none !important;',
            '  user-select: none !important;',
            '}',
            '#cinematics, .cinematics-container, ytm-app-install-banner, ytm-mealbar-promo-renderer, .upsell-dialog, ytm-video-preview, .video-preview-container, ytm-promoted-sparkles-web-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer, .ad-showing .video-ads, .ytp-ad-overlay-container {',
            '  display: none !important;',
            '}',
            'ytm-comment-thread-renderer img, ytm-comment-renderer img, ytm-backstage-image-renderer img, ytm-engagement-panel-section-list-renderer img, yt-img-shadow img, img.yt-core-image {',
            '  opacity: 1 !important;',
            '  visibility: visible !important;',
            '}',
            '* { backdrop-filter: none !important; -webkit-backdrop-filter: none !important; }'
          ].join('\n');
          (document.head || document.documentElement).appendChild(style);
        }

        // Keep background audio/video playing when app is minimized or overlay is active
        if (!window.__ytLiteBgPlayPatched) {
          window.__ytLiteBgPlayPatched = true;
          try {
            var visProps = [
              ['hidden', false],
              ['visibilityState', 'visible'],
              ['webkitHidden', false],
              ['webkitVisibilityState', 'visible']
            ];
            for (var vp = 0; vp < visProps.length; vp++) {
              (function(propName, propVal) {
                try {
                  Object.defineProperty(document, propName, {
                    get: function() { return propVal; },
                    configurable: true
                  });
                } catch (e1) {}
                try {
                  if (typeof Document !== 'undefined' && Document.prototype) {
                    Object.defineProperty(Document.prototype, propName, {
                      get: function() { return propVal; },
                      configurable: true
                    });
                  }
                } catch (e2) {}
              })(visProps[vp][0], visProps[vp][1]);
            }

            try {
              document.hasFocus = function() { return true; };
              if (typeof Document !== 'undefined' && Document.prototype) {
                Document.prototype.hasFocus = function() { return true; };
              }
            } catch (e3) {}

            var blockBgEvent = function(e) {
              try { e.stopImmediatePropagation(); } catch (err) {}
            };
            ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'freeze'].forEach(function(evtName) {
              window.addEventListener(evtName, blockBgEvent, true);
              document.addEventListener(evtName, blockBgEvent, true);
            });

            var blockOverlayBlurEvent = function(e) {
              if (window.__ytLitePipActive || (window.__ytLiteOverlayGuardUntil && Date.now() < window.__ytLiteOverlayGuardUntil)) {
                try { e.stopImmediatePropagation(); } catch (err) {}
              }
            };
            ['blur', 'focusout'].forEach(function(evtName) {
              window.addEventListener(evtName, blockOverlayBlurEvent, true);
              document.addEventListener(evtName, blockOverlayBlurEvent, true);
            });
          } catch (e) {}

          // Prevent YouTube's MediaSession pause handler from auto-pausing while floating overlay is active
          try {
            if (navigator.mediaSession && typeof navigator.mediaSession.setActionHandler === 'function') {
              var origSetActionHandler = navigator.mediaSession.setActionHandler.bind(navigator.mediaSession);
              navigator.mediaSession.setActionHandler = function(action, handler) {
                if ((action === 'pause' || action === 'stop') && typeof handler === 'function') {
                  var wrappedHandler = function() {
                    if (
                      (window.__ytLitePipActive || (window.__ytLiteOverlayGuardUntil && Date.now() < window.__ytLiteOverlayGuardUntil)) &&
                      !window.__ytLiteUserPaused &&
                      !window.__ytLiteAllowInternalPause
                    ) {
                      return;
                    }
                    return handler.apply(this, arguments);
                  };
                  return origSetActionHandler(action, wrappedHandler);
                }
                return origSetActionHandler(action, handler);
              };
            }
          } catch (e4) {}

          // Block unauthorized JS video.pause() calls (YouTube background-play gate / state desync) while overlay is active
          try {
            if (typeof HTMLMediaElement !== 'undefined' && HTMLMediaElement.prototype && HTMLMediaElement.prototype.pause) {
              var origMediaPause = HTMLMediaElement.prototype.pause;
              window.__ytLiteOrigVideoPause = origMediaPause;
              HTMLMediaElement.prototype.pause = function() {
                try {
                  var nearEnd = isFinite(this.duration) && this.duration > 0 && this.currentTime >= this.duration - 0.35;
                  var inTransition = window.__ytLiteInternalTransitionUntil && Date.now() < window.__ytLiteInternalTransitionUntil;
                  var overlayProtected =
                    (window.__ytLitePipActive || (window.__ytLiteOverlayGuardUntil && Date.now() < window.__ytLiteOverlayGuardUntil)) &&
                    !window.__ytLiteUserPaused &&
                    !window.__ytLiteAllowInternalPause &&
                    !inTransition &&
                    !this.ended &&
                    !nearEnd &&
                    !this.error;
                  if (overlayProtected) {
                    return;
                  }
                } catch (e5) {}
                return origMediaPause.apply(this, arguments);
              };
            }
          } catch (e6) {}
        }

        function getActiveVideo() {
          try {
            var videos = document.querySelectorAll('video');
            if (!videos || videos.length === 0) return null;
            if (videos.length === 1) return videos[0];
            var best = null;
            var bestScore = -1;
            for (var i = 0; i < videos.length; i++) {
              var v = videos[i];
              var score = 0;
              if (v.classList && v.classList.contains('html5-main-video')) score += 120;
              if (!v.paused && !v.ended && v.readyState > 1) score += 90;
              if (v.readyState >= 2) score += 45;
              if (v.videoWidth > 0 && v.videoHeight > 0) score += 35;
              if (v.currentSrc || v.src) score += 15;
              var rect = v.getBoundingClientRect ? v.getBoundingClientRect() : null;
              if (rect && rect.width > 40 && rect.height > 40) score += 25;
              if (score > bestScore) {
                bestScore = score;
                best = v;
              }
            }
            return best || videos[0];
          } catch (e) {
            return document.querySelector('video');
          }
        }

        function getYouTubePlayer() {
          try {
            var mp = document.getElementById('movie_player');
            if (mp && (typeof mp.playVideo === 'function' || typeof mp.pauseVideo === 'function')) {
              return mp;
            }
            var hp = document.querySelector('.html5-video-player');
            if (hp && (typeof hp.playVideo === 'function' || typeof hp.pauseVideo === 'function')) {
              return hp;
            }
          } catch (e) {}
          return null;
        }

        function isOverlayPlaybackProtected(v) {
          if (!v) return false;
          if (v.ended || v.error) return false;
          if (isFinite(v.duration) && v.duration > 0 && v.currentTime >= v.duration - 0.35) return false;
          if (window.__ytLiteUserPaused || window.__ytLiteAllowInternalPause) return false;
          if (window.__ytLiteInternalTransitionUntil && Date.now() < window.__ytLiteInternalTransitionUntil) return false;
          if (window.__ytLitePipActive) return true;
          if (window.__ytLiteOverlayGuardUntil && Date.now() < window.__ytLiteOverlayGuardUntil) return true;
          return false;
        }

        function tryPlayVideoElement(v) {
          if (!v) return false;
          try {
            v.playsInline = true;
            if (v.ended && isFinite(v.duration) && v.duration > 0) {
              v.currentTime = 0;
            }
            // Sync YouTube's internal #movie_player state machine to PLAYING so it never force-pauses <video>
            var player = getYouTubePlayer();
            if (player && typeof player.playVideo === 'function') {
              try { player.playVideo(); } catch (e0) {}
            }
            var p = v.play();
            if (p && p.catch) {
              p.catch(function() {
                try {
                  var playBtn = document.querySelector('.ytp-play-button, button[aria-label*="Play" i], .icon-button.player-control-play-pause-icon');
                  if (playBtn && v.paused) playBtn.click();
                } catch (e2) {}
              });
            }
            return true;
          } catch (e) {
            return false;
          }
        }

        function pauseVideoElementIntentionally(v) {
          window.__ytLiteUserPaused = true;
          window.__ytLiteOverlayGuardUntil = 0;
          window.__ytLiteAllowInternalPause = true;
          try {
            var player = getYouTubePlayer();
            if (player && typeof player.pauseVideo === 'function') {
              try { player.pauseVideo(); } catch (e0) {}
            }
            if (v && !v.paused) {
              var origPause = window.__ytLiteOrigVideoPause || HTMLMediaElement.prototype.pause;
              origPause.call(v);
            }
          } catch (e) {
          } finally {
            window.__ytLiteAllowInternalPause = false;
          }
        }

        function bindVideoEvents(v) {
          if (!v || v.__ytLiteEventsBound) return;
          v.__ytLiteEventsBound = true;
          v.addEventListener('pause', function() {
            try {
              if (isOverlayPlaybackProtected(v)) {
                var now = Date.now();
                if (!v.__ytLiteLastResumeAttempt || now - v.__ytLiteLastResumeAttempt >= 120) {
                  v.__ytLiteLastResumeAttempt = now;
                  tryPlayVideoElement(v);
                }
                return;
              }
            } catch (e) {}
            if (window.__ytLiteCollectAndReport) window.__ytLiteCollectAndReport();
          });
          ['play', 'playing', 'ended', 'seeked', 'loadedmetadata', 'durationchange'].forEach(function(ev) {
            v.addEventListener(ev, function() {
              if (ev === 'playing') {
                v.__ytLiteLastResumeAttempt = 0;
              }
              if (window.__ytLiteCollectAndReport) window.__ytLiteCollectAndReport();
            });
          });
        }

        function buildStateObject(vOverride) {
          var v = vOverride || getActiveVideo();
          if (v) bindVideoEvents(v);
          var vid = currentVideoId();
          var isShorts = location.pathname.indexOf('/shorts/') === 0;
          var titleEl = document.querySelector('h2.slim-video-information-title span, h2.slim-video-information-title, .slim-video-metadata-header h2, title');
          var title = titleEl ? (titleEl.innerText || titleEl.textContent || '') : (document.title || 'YouTube Video');
          title = title.replace(/\s*-\s*YouTube\s*$/i, '').trim() || 'YouTube Video';

          var authorEl = document.querySelector('.slim-owner-channel-name, ytm-slim-owner-renderer .yt-core-attributed-string');
          var author = authorEl ? (authorEl.innerText || authorEl.textContent || '').trim() : '';

          var isPlaying = false;
          var currentSec = 0;
          var durationSec = 0;
          var vw = isShorts ? 9 : 16;
          var vh = isShorts ? 16 : 9;
          var streamUrl = '';
          var ended = false;
          var hasError = false;
          if (v) {
            ended = !!v.ended;
            hasError = !!v.error;
            isPlaying = !v.paused && !v.ended;
            currentSec = isFinite(v.currentTime) ? Math.floor(v.currentTime) : 0;
            durationSec = isFinite(v.duration) ? Math.floor(v.duration) : 0;
            if (v.videoWidth > 0 && v.videoHeight > 0) {
              vw = v.videoWidth;
              vh = v.videoHeight;
            }
            var rawSrc = v.currentSrc || v.src || '';
            if (rawSrc && rawSrc.indexOf('http') === 0) {
              streamUrl = rawSrc;
            }
          }
          return {
            url: location.href,
            videoId: vid,
            title: title,
            author: author,
            isShorts: isShorts,
            videoWidth: vw,
            videoHeight: vh,
            streamUrl: streamUrl,
            isPlaying: isPlaying,
            currentSec: currentSec,
            durationSec: durationSec,
            hasVideo: !!v,
            ended: ended,
            hasError: hasError,
            userPaused: !!window.__ytLiteUserPaused
          };
        }

        window.__ytLiteClearOverlayStrip = function() {
          try {
            var s = document.getElementById('yt-lite-custom-overlay-strip');
            if (s) s.remove();
            var v = getActiveVideo();
            if (v) {
              v.controls = false;
            }
          } catch (e) {}
        };

        function clearPipClasses() {
          try {
            var oldAnc = document.querySelectorAll('.yt-lite-pip-ancestor');
            for (var i = 0; i < oldAnc.length; i++) {
              oldAnc[i].classList.remove('yt-lite-pip-ancestor');
            }
            var oldVid = document.querySelectorAll('.yt-lite-pip-active-video');
            for (var j = 0; j < oldVid.length; j++) {
              oldVid[j].classList.remove('yt-lite-pip-active-video');
            }
            var oldHost = document.querySelectorAll('.yt-lite-pip-native-host');
            for (var k = 0; k < oldHost.length; k++) {
              oldHost[k].classList.remove('yt-lite-pip-native-host');
            }
          } catch (e) {}
        }

        function getActiveEmbedFrame() {
          try {
            return document.querySelector(
              'iframe[src*="youtube-nocookie.com"], iframe[src*="youtube.com/embed"], iframe[src*="yout-ube.com"], iframe'
            );
          } catch (e) {
            return null;
          }
        }

        function getNativePlayerContainer(v) {
          try {
            var byId = document.getElementById('player-container-id') || document.getElementById('player') || document.getElementById('movie_player');
            if (byId) return byId;
            if (v && v.closest) {
              var host = v.closest('#player-container-id, #player, #movie_player, .html5-video-player, ytm-player, .reel-video-in-sequence, ytm-reel-video-renderer');
              if (host) return host;
              if (v.parentElement && v.parentElement.parentElement) return v.parentElement.parentElement;
            }
          } catch (e) {}
          return v;
        }

        function applyPipVideoLayout() {
          try {
            var keepNative = !!window.__ytLitePipNativeControls;
            var v = getActiveVideo();
            var embedFrame = !v ? getActiveEmbedFrame() : null;
            var target = v || embedFrame;
            if (!target) return;
            if (v) {
              bindVideoEvents(v);
              v.playsInline = true;
            }
            if (keepNative) {
              var host = v ? getNativePlayerContainer(v) : embedFrame;
              if (!host) return;
              if (!host.classList.contains('yt-lite-pip-native-host')) {
                clearPipClasses();
                host.classList.add('yt-lite-pip-native-host');
              }
              var curN = host.parentElement;
              while (curN && curN !== document.body && curN !== document.documentElement) {
                if (!curN.classList.contains('yt-lite-pip-ancestor')) {
                  curN.classList.add('yt-lite-pip-ancestor');
                }
                curN = curN.parentElement;
              }
            } else {
              if (!target.classList.contains('yt-lite-pip-active-video')) {
                clearPipClasses();
                target.classList.add('yt-lite-pip-active-video');
              }
              var cur = target.parentElement;
              while (cur && cur !== document.body && cur !== document.documentElement) {
                if (!cur.classList.contains('yt-lite-pip-ancestor')) {
                  cur.classList.add('yt-lite-pip-ancestor');
                }
                cur = cur.parentElement;
              }
              if (v) {
                v.controls = false;
                v.removeAttribute('controls');
              }
            }
          } catch (e) {}
        }

        if (!window.__ytLiteOverlayFsHooked) {
          window.__ytLiteOverlayFsHooked = true;
          document.addEventListener('click', function(ev) {
            try {
              if (!window.__ytLitePipActive || !window.__ytLitePipNativeControls) return;
              var el = ev.target;
              if (!el || !el.closest) return;
              var fsBtn = el.closest(
                '.ytp-fullscreen-button, button.fullscreen-icon, button[aria-label*="Full screen" i], button[aria-label*="Fullscreen" i], button[title*="Full screen" i], .icon-button.fullscreen-icon'
              );
              if (fsBtn && window.YtLiteBridge && window.YtLiteBridge.onOverlayFullscreenRequested) {
                ev.preventDefault();
                ev.stopPropagation();
                window.YtLiteBridge.onOverlayFullscreenRequested();
              }
            } catch (e) {}
          }, true);
        }

        window.__ytLiteSetPipMode = function(enabled, keepNativeControls) {
          try {
            var pipStyleId = 'yt-lite-pip-video-only';
            var existing = document.getElementById(pipStyleId);
            if (enabled) {
              var nextKeepNative = !!keepNativeControls;
              var modeChanged = window.__ytLitePipNativeControls !== nextKeepNative;
              window.__ytLitePipActive = true;
              window.__ytLitePipNativeControls = nextKeepNative;
              if (existing && modeChanged) {
                existing.remove();
                existing = null;
                clearPipClasses();
              }
              if (!existing) {
                var s = document.createElement('style');
                s.id = pipStyleId;
                if (nextKeepNative) {
                  s.textContent = [
                    'html, body { background: #000 !important; overflow: hidden !important; margin: 0 !important; padding: 0 !important; width: 100vw !important; height: 100vh !important; position: relative !important; }',
                    'ytm-mobile-topbar-renderer, ytm-pivot-bar-renderer, .watch-below-the-player, ytm-item-section-renderer, ytm-comment-section-renderer, ytm-single-column-watch-next-results-renderer > :not(#player-container-id):not(#player) { display: none !important; }',
                    'body > *:not(.yt-lite-pip-ancestor):not(.yt-lite-pip-native-host) { display: none !important; visibility: hidden !important; }',
                    '.yt-lite-pip-ancestor { position: static !important; transform: none !important; -webkit-transform: none !important; contain: none !important; overflow: visible !important; clip: auto !important; clip-path: none !important; filter: none !important; width: 100vw !important; height: 100vh !important; margin: 0 !important; padding: 0 !important; background: #000 !important; visibility: visible !important; opacity: 1 !important; }',
                    '.yt-lite-pip-ancestor > *:not(.yt-lite-pip-ancestor):not(.yt-lite-pip-native-host) { display: none !important; opacity: 0 !important; pointer-events: none !important; }',
                    '.yt-lite-pip-native-host { position: fixed !important; inset: 0 !important; top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important; width: 100vw !important; height: 100vh !important; min-width: 100vw !important; min-height: 100vh !important; max-width: none !important; max-height: none !important; margin: 0 !important; padding: 0 !important; background: #000 !important; visibility: visible !important; opacity: 1 !important; z-index: 2147483646 !important; border: 0 !important; }',
                    '.yt-lite-pip-native-host video, .yt-lite-pip-native-host .html5-video-player, .yt-lite-pip-native-host #movie_player { width: 100vw !important; height: 100vh !important; max-width: 100vw !important; max-height: 100vh !important; object-fit: contain !important; }'
                  ].join('\n');
                } else {
                  s.textContent = [
                    'html, body { background: #000 !important; overflow: hidden !important; margin: 0 !important; padding: 0 !important; width: 100vw !important; height: 100vh !important; position: relative !important; }',
                    'body > *:not(.yt-lite-pip-ancestor):not(.yt-lite-pip-active-video) { display: none !important; visibility: hidden !important; }',
                    '.yt-lite-pip-ancestor { position: static !important; transform: none !important; -webkit-transform: none !important; contain: none !important; overflow: visible !important; clip: auto !important; clip-path: none !important; filter: none !important; will-change: auto !important; width: 100vw !important; height: 100vh !important; min-width: 100vw !important; min-height: 100vh !important; max-width: none !important; max-height: none !important; margin: 0 !important; padding: 0 !important; top: 0 !important; left: 0 !important; background: #000 !important; visibility: visible !important; opacity: 1 !important; z-index: auto !important; }',
                    '.yt-lite-pip-ancestor > *:not(.yt-lite-pip-ancestor):not(.yt-lite-pip-active-video) { display: none !important; opacity: 0 !important; pointer-events: none !important; }',
                    '.ytp-cued-thumbnail-overlay, .ytp-spinner, .ytp-bezel, .player-controls-content, .ytp-chrome-top, .ytp-chrome-bottom, .ytp-gradient-top, .ytp-gradient-bottom, .ytm-shorts-player-controls, ytm-reel-player-overlay-renderer, #player-control-overlay { display: none !important; opacity: 0 !important; pointer-events: none !important; }',
                    'video::-webkit-media-controls, video::-webkit-media-controls-enclosure, video::-webkit-media-controls-panel { display: none !important; -webkit-appearance: none !important; }',
                    'video.yt-lite-pip-active-video, iframe.yt-lite-pip-active-video { position: fixed !important; inset: 0 !important; top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important; width: 100vw !important; height: 100vh !important; min-width: 100vw !important; min-height: 100vh !important; max-width: none !important; max-height: none !important; margin: 0 !important; padding: 0 !important; border: 0 !important; transform: none !important; -webkit-transform: none !important; object-fit: contain !important; background: #000 !important; display: block !important; visibility: visible !important; opacity: 1 !important; z-index: 2147483647 !important; }'
                  ].join('\n');
                }
                (document.head || document.documentElement).appendChild(s);
              }
              applyPipVideoLayout();
              if (!window.__ytLitePipKeeper) {
                window.__ytLitePipKeeper = setInterval(function() {
                  if (!window.__ytLitePipActive) {
                    clearInterval(window.__ytLitePipKeeper);
                    window.__ytLitePipKeeper = null;
                    return;
                  }
                  applyPipVideoLayout();
                  var av = getActiveVideo();
                  if (av && av.paused && av.readyState >= 1 && isOverlayPlaybackProtected(av)) {
                    tryPlayVideoElement(av);
                  }
                }, 450);
              }
            } else {
              var wasPlayingInOverlay = window.__ytLitePipActive && !window.__ytLiteUserPaused;
              window.__ytLitePipActive = false;
              window.__ytLitePipNativeControls = false;
              window.__ytLiteAllowInternalPause = false;
              window.__ytLiteInternalTransitionUntil = 0;
              window.__ytLiteOverlayGuardUntil = wasPlayingInOverlay ? (Date.now() + 1500) : 0;
              if (window.__ytLitePipKeeper) {
                clearInterval(window.__ytLitePipKeeper);
                window.__ytLitePipKeeper = null;
              }
              if (existing) existing.remove();
              clearPipClasses();
              try { window.dispatchEvent(new Event('resize')); } catch (e2) {}
            }
          } catch (e) {}
        };

        window.__ytLiteRequestFullscreen = function() {
          try {
            var fsBtn = document.querySelector(
              '.ytp-fullscreen-button, button.fullscreen-icon, button[aria-label*="Full screen" i], button[aria-label*="Fullscreen" i], .icon-button.fullscreen-icon'
            );
            if (fsBtn) {
              fsBtn.click();
              return true;
            }
            var player = getYouTubePlayer();
            if (player && typeof player.requestFullscreen === 'function') {
              player.requestFullscreen().catch(function() {});
              return true;
            }
            var v = getActiveVideo();
            if (v) {
              if (typeof v.requestFullscreen === 'function') {
                v.requestFullscreen().catch(function() {});
                return true;
              }
              if (typeof v.webkitEnterFullscreen === 'function') {
                v.webkitEnterFullscreen();
                return true;
              }
            }
          } catch (e) {}
          return false;
        };

        if (!window.__ytLiteImgCorsPatched) {
          window.__ytLiteImgCorsPatched = true;
          var origSetAttr = Element.prototype.setAttribute;
          Element.prototype.setAttribute = function(name, value) {
            if (this.tagName === 'IMG' && name && name.toLowerCase() === 'crossorigin') {
              return;
            }
            return origSetAttr.apply(this, arguments);
          };
          try {
            Object.defineProperty(HTMLImageElement.prototype, 'crossOrigin', {
              get: function() { return null; },
              set: function() {},
              configurable: true
            });
          } catch (e) {}
        }

        function fixCommentGifsAndImages() {
          try {
            var now = Date.now();
            if (window.__ytLiteLastImgFixAt && now - window.__ytLiteLastImgFixAt < 2400) {
              return;
            }
            window.__ytLiteLastImgFixAt = now;
            var imgs = document.querySelectorAll('img[crossorigin], ytm-comment-thread-renderer img, ytm-comment-renderer img, ytm-backstage-image-renderer img, ytm-engagement-panel-section-list-renderer img, yt-img-shadow img');
            for (var i = 0; i < imgs.length; i++) {
              var img = imgs[i];
              if (img.__ytLiteImgFixed && !img.hasAttribute('crossorigin')) continue;
              var hadCrossOrigin = img.hasAttribute('crossorigin');
              if (hadCrossOrigin) {
                img.removeAttribute('crossorigin');
              }
              if (img.referrerPolicy !== 'no-referrer') {
                img.referrerPolicy = 'no-referrer';
              }
              var dataSrc = img.getAttribute('data-src') || img.getAttribute('data-thumb') || img.getAttribute('data-gif');
              var currentSrc = img.getAttribute('src') || '';
              if (dataSrc && (!currentSrc || currentSrc.indexOf('data:image') === 0)) {
                img.setAttribute('src', dataSrc);
              } else if (hadCrossOrigin && currentSrc && !img.complete) {
                img.setAttribute('src', currentSrc);
              }
              img.style.opacity = '1';
              img.style.visibility = 'visible';
              img.__ytLiteImgFixed = true;
            }
          } catch (e) {}
        }

        function skipAdsIfPresent() {
          try {
            if (window.ytInitialPlayerResponse) {
              delete window.ytInitialPlayerResponse.adPlacements;
              delete window.ytInitialPlayerResponse.playerAds;
              delete window.ytInitialPlayerResponse.adSlots;
            }
            var skipBtns = document.querySelectorAll('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, .ytp-ad-overlay-close-button');
            for (var i = 0; i < skipBtns.length; i++) {
              skipBtns[i].click();
            }
            var adPlayer = document.querySelector('.ad-showing video, .ad-interrupting video');
            if (adPlayer) {
              adPlayer.muted = true;
              if (isFinite(adPlayer.duration) && adPlayer.duration > 0) {
                adPlayer.currentTime = adPlayer.duration;
              } else {
                adPlayer.playbackRate = 16;
              }
            }
          } catch (e) {}
        }

        window.__ytLiteGetState = function() {
          try {
            return JSON.stringify(buildStateObject());
          } catch (e) {
            return '{}';
          }
        };

        window.__ytLiteEnsureOverlayPlaying = function() {
          try {
            var v = getActiveVideo();
            if (v && v.paused && isOverlayPlaybackProtected(v)) {
              tryPlayVideoElement(v);
            }
            return JSON.stringify(buildStateObject(v));
          } catch (e) {
            return '{}';
          }
        };

        window.__ytLiteProtectOverlayPlayback = function(durationMs) {
          try {
            var v = getActiveVideo();
            window.__ytLiteUserPaused = false;
            window.__ytLiteAllowInternalPause = false;
            window.__ytLiteOverlayGuardUntil = Date.now() + (durationMs || 4000);
            if (v) {
              bindVideoEvents(v);
              if (v.paused && !v.ended) {
                tryPlayVideoElement(v);
              }
              setTimeout(window.__ytLiteCollectAndReport, 100);
            }
            var st = buildStateObject(v);
            if (v && !v.ended) st.isPlaying = true;
            return JSON.stringify(st);
          } catch (e) {
            return '{}';
          }
        };

        window.__ytLiteTogglePlayPause = function() {
          try {
            var v = getActiveVideo();
            if (!v) return JSON.stringify(buildStateObject(null));
            bindVideoEvents(v);
            var wantPlay = v.paused || v.ended;
            if (wantPlay) {
              window.__ytLiteUserPaused = false;
              window.__ytLiteAllowInternalPause = false;
              window.__ytLiteOverlayGuardUntil = Date.now() + 4000;
              tryPlayVideoElement(v);
            } else {
              pauseVideoElementIntentionally(v);
            }
            setTimeout(window.__ytLiteCollectAndReport, 100);
            var st = buildStateObject(v);
            st.isPlaying = wantPlay;
            return JSON.stringify(st);
          } catch (e) {
            return '{}';
          }
        };

        window.__ytLitePlayVideo = function() {
          try {
            var v = getActiveVideo();
            window.__ytLiteUserPaused = false;
            window.__ytLiteAllowInternalPause = false;
            window.__ytLiteOverlayGuardUntil = Date.now() + 4000;
            if (v) {
              bindVideoEvents(v);
              if (v.paused || v.ended) {
                tryPlayVideoElement(v);
              }
              setTimeout(window.__ytLiteCollectAndReport, 100);
            }
            var st = buildStateObject(v);
            if (v && !v.ended) st.isPlaying = true;
            return JSON.stringify(st);
          } catch (e) {
            return '{}';
          }
        };

        window.__ytLitePauseVideo = function() {
          try {
            var v = getActiveVideo();
            pauseVideoElementIntentionally(v);
            setTimeout(window.__ytLiteCollectAndReport, 80);
            var st = buildStateObject(v);
            st.isPlaying = false;
            return JSON.stringify(st);
          } catch (e) {
            return '{}';
          }
        };

        window.__ytLiteSeekBy = function(deltaSec) {
          try {
            var v = getActiveVideo();
            if (v && isFinite(v.duration) && v.duration > 0) {
              var nextTime = Math.max(0, Math.min(v.duration, (v.currentTime || 0) + deltaSec));
              var player = getYouTubePlayer();
              if (player && typeof player.seekTo === 'function') {
                try { player.seekTo(nextTime, true); } catch (e0) { v.currentTime = nextTime; }
              } else {
                v.currentTime = nextTime;
              }
              setTimeout(window.__ytLiteCollectAndReport, 80);
            }
            return JSON.stringify(buildStateObject(v));
          } catch (e) {
            return '{}';
          }
        };

        window.__ytLiteSetSpeed = function(spd) {
          try {
            var v = getActiveVideo();
            if (v) {
              v.playbackRate = spd;
            }
          } catch (e) {}
        };

        window.__ytLiteNextVideo = function() {
          try {
            window.__ytLiteUserPaused = false;
            window.__ytLiteInternalTransitionUntil = Date.now() + 2000;
            var curId = currentVideoId();
            var isShorts = location.pathname.indexOf('/shorts/') === 0;
            if (isShorts) {
              var shortsNextBtn = document.querySelector(
                'button[aria-label*="Next video" i], button[aria-label*="Next" i], .navigation-button-down button'
              );
              if (shortsNextBtn) {
                shortsNextBtn.click();
                return;
              }
              try {
                document.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', code: 'ArrowDown', keyCode: 40, bubbles: true }));
                var scroller = document.querySelector('ytm-shorts, #shorts-container, .reel-video-in-sequence') || document.scrollingElement;
                if (scroller) scroller.scrollBy({ top: window.innerHeight, behavior: 'smooth' });
              } catch (eS) {}
              return;
            }
            var nextAnchor = document.querySelector(
              'a.ytp-next-button[href*="/watch"], a.ytm-autonav-bar-next[href*="/watch"], ytm-compact-autoplay-renderer a[href*="/watch"]'
            );
            if (nextAnchor && nextAnchor.href) {
              location.assign(nextAnchor.href);
              return;
            }
            var player = getYouTubePlayer();
            if (player && typeof player.nextVideo === 'function') {
              try {
                var beforeId = curId;
                player.nextVideo();
                setTimeout(function() {
                  if (currentVideoId() === beforeId) {
                    var related = document.querySelectorAll('ytm-video-with-context-renderer a[href*="/watch?v="], ytm-compact-video-renderer a[href*="/watch?v="], a[href*="/watch?v="]');
                    for (var r = 0; r < related.length; r++) {
                      var href = related[r].href || '';
                      if (href && (!beforeId || href.indexOf('v=' + beforeId) === -1)) {
                        location.assign(href);
                        return;
                      }
                    }
                  }
                }, 450);
                return;
              } catch (e0) {}
            }
            var nextBtn = document.querySelector('.ytp-next-button, button[aria-label*="Next" i]');
            if (nextBtn) {
              nextBtn.click();
              return;
            }
            var relatedLinks = document.querySelectorAll('ytm-video-with-context-renderer a[href*="/watch?v="], ytm-compact-video-renderer a[href*="/watch?v="], a[href*="/watch?v="]');
            for (var i = 0; i < relatedLinks.length; i++) {
              var linkHref = relatedLinks[i].href || '';
              if (linkHref && (!curId || linkHref.indexOf('v=' + curId) === -1)) {
                location.assign(linkHref);
                return;
              }
            }
          } catch (e) {}
        };

        window.__ytLitePrevVideo = function() {
          try {
            var isShorts = location.pathname.indexOf('/shorts/') === 0;
            if (isShorts) {
              window.__ytLiteUserPaused = false;
              window.__ytLiteInternalTransitionUntil = Date.now() + 2000;
              var shortsPrevBtn = document.querySelector(
                'button[aria-label*="Previous video" i], button[aria-label*="Previous" i], .navigation-button-up button'
              );
              if (shortsPrevBtn) {
                shortsPrevBtn.click();
                return;
              }
              try {
                document.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', code: 'ArrowUp', keyCode: 38, bubbles: true }));
                var scroller = document.querySelector('ytm-shorts, #shorts-container, .reel-video-in-sequence') || document.scrollingElement;
                if (scroller) scroller.scrollBy({ top: -window.innerHeight, behavior: 'smooth' });
              } catch (eP) {}
              return;
            }
            var v = getActiveVideo();
            if (v && v.currentTime > 5) {
              var player0 = getYouTubePlayer();
              if (player0 && typeof player0.seekTo === 'function') {
                try { player0.seekTo(0, true); } catch (e0) { v.currentTime = 0; }
              } else {
                v.currentTime = 0;
              }
              return;
            }
            window.__ytLiteUserPaused = false;
            window.__ytLiteInternalTransitionUntil = Date.now() + 2000;
            var prevAnchor = document.querySelector('a.ytp-prev-button[href*="/watch"]');
            if (prevAnchor && prevAnchor.href) {
              location.assign(prevAnchor.href);
              return;
            }
            var player = getYouTubePlayer();
            if (player && typeof player.previousVideo === 'function') {
              try {
                player.previousVideo();
                return;
              } catch (e1) {}
            }
            if (history.length > 1) {
              history.back();
            } else if (v) {
              v.currentTime = 0;
            }
          } catch (e) {}
        };

        function isNonShortsWatchPath(pathname, search) {
          if (!pathname) return false;
          if (pathname.indexOf('/watch') === 0 && search && search.indexOf('v=') !== -1) return true;
          if (pathname.indexOf('/live/') === 0) return true;
          return false;
        }

        function triggerNativeDotNavigation(targetUrl) {
          var now = Date.now();
          if (window.__ytLiteLastNavUrl === targetUrl && now - (window.__ytLiteLastNavTime || 0) < 2500) {
            return;
          }
          window.__ytLiteLastNavUrl = targetUrl;
          window.__ytLiteLastNavTime = now;
          window.__ytLiteNavLockUntil = now + 3500;
          if (window.YtLiteBridge && window.YtLiteBridge.navigateToUrl) {
            window.YtLiteBridge.navigateToUrl(targetUrl);
          } else {
            location.assign(targetUrl);
          }
        }

        if (!window.__ytLiteHistoryWrapped) {
          window.__ytLiteHistoryWrapped = true;
          var origPushState = history.pushState;
          var origReplaceState = history.replaceState;

          function checkAndRedirectUrl(urlArg, isPush) {
            if (window.__ytLiteNavLockUntil && Date.now() < window.__ytLiteNavLockUntil) {
              return true;
            }
            if (!isPush || !urlArg || window.__ytLiteDisableDotRedirect) return false;
            try {
              var targetUrl = new URL(String(urlArg), location.href);
              var host = targetUrl.hostname.toLowerCase();
              if (isNonShortsWatchPath(targetUrl.pathname, targetUrl.search)) {
                if (host === 'm.youtube.com' || host === 'www.youtube.com' || host === 'youtube.com') {
                  var dotUrl = targetUrl.protocol + '//' + host + '.' + targetUrl.pathname + targetUrl.search + targetUrl.hash;
                  triggerNativeDotNavigation(dotUrl);
                  return true;
                }
              } else if (targetUrl.pathname.indexOf('/shorts/') === 0 && host.slice(-1) === '.') {
                var cleanUrl = targetUrl.protocol + '//' + host.slice(0, -1) + targetUrl.pathname + targetUrl.search + targetUrl.hash;
                triggerNativeDotNavigation(cleanUrl);
                return true;
              }
            } catch (e) {}
            return false;
          }

          history.pushState = function(state, title, url) {
            if (checkAndRedirectUrl(url, true)) return;
            return origPushState.apply(this, arguments);
          };

          history.replaceState = function(state, title, url) {
            if (checkAndRedirectUrl(url, false)) return;
            return origReplaceState.apply(this, arguments);
          };
        }

        function currentVideoId() {
          try {
            var u = new URL(location.href);
            if (u.pathname.indexOf('/watch') === 0) return u.searchParams.get('v') || '';
            if (u.pathname.indexOf('/shorts/') === 0) return u.pathname.split('/')[2] || '';
            if (u.pathname.indexOf('/live/') === 0) return u.pathname.split('/')[2] || '';
          } catch (e) {}
          return '';
        }

        window.__ytLiteCollectAndReport = function() {
          if (window.__ytLiteNavLockUntil && Date.now() < window.__ytLiteNavLockUntil) {
            return;
          }
          skipAdsIfPresent();
          fixCommentGifsAndImages();
          if (window.__ytLitePipActive) {
            applyPipVideoLayout();
          }
          var payload = JSON.stringify(buildStateObject());

          if (window.__ytLiteLastPayload !== payload) {
            window.__ytLiteLastPayload = payload;
            if (window.YtLiteBridge && window.YtLiteBridge.onPageMetadata) {
              window.YtLiteBridge.onPageMetadata(payload);
            }
          }
        };

        if (!window.__ytLiteObserverInstalled) {
          window.__ytLiteObserverInstalled = true;
          var lastHref = location.href;
          var checkUrlChange = function() {
            if (window.__ytLiteNavLockUntil && Date.now() < window.__ytLiteNavLockUntil) {
              return;
            }
            skipAdsIfPresent();
            fixCommentGifsAndImages();
            if (location.href !== lastHref) {
              lastHref = location.href;
            }
            window.__ytLiteCollectAndReport();
          };

          window.addEventListener('yt-navigate-finish', function() {
            checkUrlChange();
            setTimeout(window.__ytLiteCollectAndReport, 250);
          });
          window.addEventListener('popstate', function() {
            checkUrlChange();
          });
          setInterval(checkUrlChange, 1000);
        }

        function parseRgbLuminance(colorStr) {
          if (!colorStr) return null;
          var m = colorStr.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?\)/i);
          if (!m) return null;
          var a = m[4] !== undefined ? parseFloat(m[4]) : 1;
          if (a < 0.05) return null;
          var r = parseInt(m[1], 10) / 255;
          var g = parseInt(m[2], 10) / 255;
          var b = parseInt(m[3], 10) / 255;
          return 0.2126 * r + 0.7152 * g + 0.0722 * b;
        }

        function measurePageLuminance() {
          var targets = [
            document.querySelector('ytm-app'),
            document.body,
            document.documentElement
          ];
          for (var i = 0; i < targets.length; i++) {
            var el = targets[i];
            if (!el) continue;
            var lum = parseRgbLuminance(getComputedStyle(el).backgroundColor);
            if (lum !== null) return lum;
          }
          return null;
        }

        function syncNativePrefCookie(wantMode) {
          try {
            var host = location.hostname.toLowerCase();
            if (host.indexOf('youtube.com') === -1) return;
            var match = document.cookie.match(/(?:^|;\s*)PREF=([^;]*)/);
            var existing = match ? match[1] : '';
            var parts = existing ? existing.split('&') : [];
            var map = {};
            var order = [];
            for (var i = 0; i < parts.length; i++) {
              var eq = parts[i].indexOf('=');
              if (eq > 0) {
                var k = parts[i].slice(0, eq).trim();
                var v = parts[i].slice(eq + 1).trim();
                if (k && !(k in map)) order.push(k);
                if (k) map[k] = v;
              }
            }
            var cur = map['f6'] ? parseInt(map['f6'], 16) : 0;
            if (isNaN(cur)) cur = 0;
            var cleared = cur & ~(0x400 | 0x80000);
            var next = cleared;
            if (wantMode === 'dark') next = cleared | 0x400;
            else if (wantMode === 'light') next = cleared | 0x80000;
            if (next === 0) {
              delete map['f6'];
            } else {
              if (!('f6' in map)) order.push('f6');
              map['f6'] = next.toString(16);
            }
            var out = [];
            for (var j = 0; j < order.length; j++) {
              var key = order[j];
              if (key in map) out.push(key + '=' + map[key]);
            }
            document.cookie = 'PREF=' + out.join('&') + '; domain=.youtube.com; path=/; max-age=31536000; SameSite=Lax';
          } catch (eC) {}
        }

        function removeThemeFallbackStyle() {
          var existing = document.getElementById('yt-lite-theme-fallback');
          if (existing && existing.parentNode) existing.parentNode.removeChild(existing);
        }

        function applyThemeFallbackStyle(wantDark) {
          removeThemeFallbackStyle();
          var style = document.createElement('style');
          style.id = 'yt-lite-theme-fallback';
          if (wantDark) {
            style.textContent =
              'html, body, ytm-app, ytm-browse, ytm-watch, ytm-search, #app, ytm-mobile-topbar-renderer, ytm-pivot-bar-renderer, .mobile-topbar-header, .pivot-bar-item-tab, ytm-rich-item-renderer, ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-item-section-renderer, ytm-section-list-renderer, ytm-single-column-watch-next-results-renderer, ytm-engagement-panel-section-list-renderer, ytm-comment-thread-renderer, ytm-comment-renderer, .bottom-sheet-container, ytm-bottom-sheet-renderer, tp-yt-paper-dialog {' +
              '  background-color: #0f0f0f !important;' +
              '  color: #f1f1f1 !important;' +
              '}' +
              'ytm-app *:not(video):not(img):not(canvas):not(svg):not(path):not(.ytp-progress-bar):not(.ytp-play-progress):not(.ytp-scrubber-button) {' +
              '  border-color: rgba(255,255,255,0.12) !important;' +
              '}' +
              'ytm-mobile-topbar-renderer, .mobile-topbar-header, ytm-pivot-bar-renderer {' +
              '  background: #0f0f0f !important;' +
              '  color: #f1f1f1 !important;' +
              '}' +
              'h1, h2, h3, h4, .media-item-headline, .slim-video-information-title, .comment-text, .yt-core-attributed-string, a, button, span.yt-core-attributed-string {' +
              '  color: #f1f1f1 !important;' +
              '}' +
              '.media-item-metadata, .subhead, .comment-header, .secondary-text {' +
              '  color: #aaaaaa !important;' +
              '}' +
              'yt-chip-cloud-chip-renderer, .chip-container, ytm-chip-cloud-chip-renderer {' +
              '  background-color: #272727 !important;' +
              '  color: #f1f1f1 !important;' +
              '}' +
              'input, textarea, .searchbox-input {' +
              '  background-color: #181818 !important;' +
              '  color: #f1f1f1 !important;' +
              '}';
          } else {
            style.textContent =
              'html, body, ytm-app, ytm-browse, ytm-watch, ytm-search, #app, ytm-mobile-topbar-renderer, ytm-pivot-bar-renderer, .mobile-topbar-header, ytm-rich-item-renderer, ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-item-section-renderer, ytm-section-list-renderer, ytm-single-column-watch-next-results-renderer, ytm-engagement-panel-section-list-renderer, ytm-comment-thread-renderer, ytm-comment-renderer {' +
              '  background-color: #ffffff !important;' +
              '  color: #0f0f0f !important;' +
              '}' +
              'h1, h2, h3, h4, .media-item-headline, .slim-video-information-title, .comment-text, .yt-core-attributed-string, a, button, span.yt-core-attributed-string {' +
              '  color: #0f0f0f !important;' +
              '}' +
              '.media-item-metadata, .subhead, .comment-header, .secondary-text {' +
              '  color: #606060 !important;' +
              '}' +
              'input, textarea, .searchbox-input {' +
              '  background-color: #f2f2f2 !important;' +
              '  color: #0f0f0f !important;' +
              '}';
          }
          (document.head || document.documentElement).appendChild(style);
        }

        window.__ytLiteApplyTheme = function(mode, systemIsDark) {
          try {
            var resolvedMode = mode || 'auto';
            var wantDark = resolvedMode === 'dark' || (resolvedMode === 'auto' && !!systemIsDark);
            window.__ytLiteThemeMode = resolvedMode;
            window.__ytLiteSystemIsDark = !!systemIsDark;

            // 1. Native-first: update PREF cookie, html[dark], color-scheme, and remove forced CSS
            removeThemeFallbackStyle();
            syncNativePrefCookie(resolvedMode);

            var html = document.documentElement;
            if (html) {
              if (wantDark) {
                html.setAttribute('dark', '');
                html.style.colorScheme = 'dark';
              } else {
                html.removeAttribute('dark');
                html.style.colorScheme = 'light';
              }
            }

            var metaScheme = document.querySelector('meta[name="color-scheme"]');
            if (!metaScheme && document.head) {
              metaScheme = document.createElement('meta');
              metaScheme.name = 'color-scheme';
              document.head.appendChild(metaScheme);
            }
            if (metaScheme) metaScheme.content = wantDark ? 'dark' : 'light';

            var metaTheme = document.querySelector('meta[name="theme-color"]');
            if (metaTheme) metaTheme.content = wantDark ? '#0f0f0f' : '#ffffff';

            // 2. Give YouTube's native styles a moment to apply; force CSS ONLY if native didn't work
            if (window.__ytLiteThemeVerifyTimer) clearTimeout(window.__ytLiteThemeVerifyTimer);
            window.__ytLiteThemeVerifyTimer = setTimeout(function() {
              try {
                if (window.__ytLitePipActive) return;
                var lum = measurePageLuminance();
                if (wantDark) {
                  var nativeDarkWorked = lum !== null && lum < 0.35;
                  if (!nativeDarkWorked) {
                    applyThemeFallbackStyle(true);
                  } else {
                    removeThemeFallbackStyle();
                  }
                } else {
                  var nativeLightWorked = lum !== null && lum > 0.65;
                  if (!nativeLightWorked) {
                    applyThemeFallbackStyle(false);
                  } else {
                    removeThemeFallbackStyle();
                  }
                }
              } catch (eV) {}
            }, 420);

            return JSON.stringify({ wantDark: wantDark, nativeLum: measurePageLuminance() });
          } catch (e) {
            return '{}';
          }
        };

        if (window.__ytLiteThemeMode) {
          window.__ytLiteApplyTheme(window.__ytLiteThemeMode, window.__ytLiteSystemIsDark);
        }

        window.__ytLiteCollectAndReport();
      } catch (err) {}
    })();
    """.trimIndent()
}
