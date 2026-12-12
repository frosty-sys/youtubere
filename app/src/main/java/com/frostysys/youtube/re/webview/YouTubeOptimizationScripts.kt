package com.frostysys.youtube.re.webview

import android.net.Uri
import android.webkit.WebResourceResponse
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

  fun extractVideoId(url: String?): String {
    if (url.isNullOrBlank()) return ""
    return runCatching {
      val uri = Uri.parse(url)
      val path = uri.path ?: ""
      when {
        path.startsWith("/watch") -> uri.getQueryParameter("v").orEmpty()
        path.startsWith("/shorts/") ->
          path.removePrefix("/shorts/").substringBefore("/").substringBefore("?")
        path.startsWith("/live/") ->
          path.removePrefix("/live/").substringBefore("/").substringBefore("?")
        path.startsWith("/embed/") ->
          path.removePrefix("/embed/").substringBefore("/").substringBefore("?")
        else -> ""
      }
    }.getOrDefault("")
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

        // Keep background audio/video playing when app is minimized or overlay is dismissed
        if (!window.__ytLiteBgPlayPatched) {
          window.__ytLiteBgPlayPatched = true;
          try {
            Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
            Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
            Object.defineProperty(document, 'webkitHidden', { get: function() { return false; }, configurable: true });
            window.addEventListener('visibilitychange', function(e) {
              e.stopImmediatePropagation();
            }, true);
            document.addEventListener('visibilitychange', function(e) {
              e.stopImmediatePropagation();
            }, true);
          } catch (e) {}
        }

        window.__ytLiteClearOverlayStrip = function() {
          try {
            var s = document.getElementById('yt-lite-custom-overlay-strip');
            if (s) s.remove();
            var v = document.querySelector('video');
            if (v) {
              v.controls = false;
            }
          } catch (e) {}
        };

        window.__ytLiteSetPipMode = function(enabled) {
          try {
            var pipStyleId = 'yt-lite-pip-video-only';
            var existing = document.getElementById(pipStyleId);
            if (enabled) {
              if (!existing) {
                var s = document.createElement('style');
                s.id = pipStyleId;
                s.textContent = [
                  'html, body { background: #000 !important; overflow: hidden !important; margin: 0 !important; padding: 0 !important; width: 100vw !important; height: 100vh !important; }',
                  'ytm-mobile-topbar-renderer, ytm-pivot-bar-renderer, .watch-below-the-player, ytm-item-section-renderer, .player-controls-content, .ytp-chrome-top, .ytp-chrome-bottom, .ytp-gradient-top, .ytp-gradient-bottom, .ytp-bezel, .ytm-shorts-player-controls, ytm-reel-player-overlay-renderer { display: none !important; opacity: 0 !important; pointer-events: none !important; }',
                  'video::-webkit-media-controls, video::-webkit-media-controls-enclosure, video::-webkit-media-controls-panel { display: none !important; }',
                  'video { position: fixed !important; inset: 0 !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; max-width: 100vw !important; max-height: 100vh !important; object-fit: contain !important; background: #000 !important; z-index: 2147483647 !important; }'
                ].join('\n');
                (document.head || document.documentElement).appendChild(s);
              }
            } else if (existing) {
              existing.remove();
            }
          } catch (e) {}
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
            var imgs = document.querySelectorAll('img[crossorigin], ytm-comment-thread-renderer img, ytm-comment-renderer img, ytm-backstage-image-renderer img, ytm-engagement-panel-section-list-renderer img, yt-img-shadow img');
            for (var i = 0; i < imgs.length; i++) {
              var img = imgs[i];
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

        window.__ytLiteTogglePlayPause = function() {
          try {
            var v = document.querySelector('video');
            if (v) {
              if (v.paused) v.play(); else v.pause();
              setTimeout(window.__ytLiteCollectAndReport, 80);
            }
          } catch (e) {}
        };

        window.__ytLitePlayVideo = function() {
          try {
            var v = document.querySelector('video');
            if (v && v.paused) {
              v.play();
              setTimeout(window.__ytLiteCollectAndReport, 80);
            }
          } catch (e) {}
        };

        window.__ytLitePauseVideo = function() {
          try {
            var v = document.querySelector('video');
            if (v && !v.paused) {
              v.pause();
              setTimeout(window.__ytLiteCollectAndReport, 80);
            }
          } catch (e) {}
        };

        window.__ytLiteSeekBy = function(deltaSec) {
          try {
            var v = document.querySelector('video');
            if (v && isFinite(v.duration)) {
              v.currentTime = Math.max(0, Math.min(v.duration, (v.currentTime || 0) + deltaSec));
              setTimeout(window.__ytLiteCollectAndReport, 80);
            }
          } catch (e) {}
        };

        window.__ytLiteSetSpeed = function(spd) {
          try {
            var v = document.querySelector('video');
            if (v) {
              v.playbackRate = spd;
            }
          } catch (e) {}
        };

        window.__ytLiteNextVideo = function() {
          try {
            var nextBtn = document.querySelector('.ytp-next-button, button[aria-label*="Next" i], ytm-compact-autoplay-renderer a, a.ytm-autonav-bar-next');
            if (nextBtn) {
              nextBtn.click();
              return;
            }
            var v = document.querySelector('video');
            if (v && isFinite(v.duration) && v.duration > 5) {
              v.currentTime = Math.min(v.duration - 1, v.currentTime + 15);
            }
          } catch (e) {}
        };

        window.__ytLitePrevVideo = function() {
          try {
            var v = document.querySelector('video');
            if (v && v.currentTime > 5) {
              v.currentTime = 0;
              return;
            }
            history.back();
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
          var vid = currentVideoId();
          var isShorts = location.pathname.indexOf('/shorts/') === 0;
          var titleEl = document.querySelector('h2.slim-video-information-title span, h2.slim-video-information-title, .slim-video-metadata-header h2, title');
          var title = titleEl ? (titleEl.innerText || titleEl.textContent || '') : (document.title || 'YouTube Video');
          title = title.replace(/\s*-\s*YouTube\s*$/i, '').trim() || 'YouTube Video';

          var authorEl = document.querySelector('.slim-owner-channel-name, ytm-slim-owner-renderer .yt-core-attributed-string');
          var author = authorEl ? (authorEl.innerText || authorEl.textContent || '').trim() : '';

          var videoEl = document.querySelector('video');
          var isPlaying = false;
          var currentSec = 0;
          var durationSec = 0;
          var vw = isShorts ? 9 : 16;
          var vh = isShorts ? 16 : 9;
          var streamUrl = '';
          if (videoEl) {
            isPlaying = !videoEl.paused && !videoEl.ended && videoEl.readyState > 1;
            currentSec = isFinite(videoEl.currentTime) ? Math.floor(videoEl.currentTime) : 0;
            durationSec = isFinite(videoEl.duration) ? Math.floor(videoEl.duration) : 0;
            if (videoEl.videoWidth > 0 && videoEl.videoHeight > 0) {
              vw = videoEl.videoWidth;
              vh = videoEl.videoHeight;
            }
            var rawSrc = videoEl.currentSrc || videoEl.src || '';
            if (rawSrc && rawSrc.indexOf('http') === 0) {
              streamUrl = rawSrc;
            }
          }

          var payload = JSON.stringify({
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
            durationSec: durationSec
          });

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
          setInterval(checkUrlChange, 900);
        }

        window.__ytLiteCollectAndReport();
      } catch (err) {}
    })();
    """.trimIndent()
}
