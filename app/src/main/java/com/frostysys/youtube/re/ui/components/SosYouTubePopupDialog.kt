package com.frostysys.youtube.re.ui.components

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.frostysys.youtube.re.model.DownloadSource
import com.frostysys.youtube.re.model.DownloadSourceMode
import com.frostysys.youtube.re.model.PendingWebDownload
import com.frostysys.youtube.re.ui.theme.YouTubeRed
import com.frostysys.youtube.re.webview.YouTubeOptimizationScripts
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject

fun buildSosYouTubeUrl(youtubeUrl: String): String {
  val clean = youtubeUrl.ifBlank { "https://m.youtube.com/" }
  val sosUrl =
    when {
      clean.contains("m.youtube.com.") -> clean.replaceFirst("m.youtube.com.", "sosyoutube.com")
      clean.contains("m.youtube.com") -> clean.replaceFirst("m.youtube.com", "sosyoutube.com")
      clean.contains("www.youtube.com.") -> clean.replaceFirst("www.youtube.com.", "sosyoutube.com")
      clean.contains("www.youtube.com") -> clean.replaceFirst("www.youtube.com", "sosyoutube.com")
      clean.contains("youtube.com.") -> clean.replaceFirst("youtube.com.", "sosyoutube.com")
      clean.contains("youtube.com") -> clean.replaceFirst("youtube.com", "sosyoutube.com")
      else -> "https://sosyoutube.com/"
    }
  return if (sosUrl.contains("/shorts/")) {
    val prefix = sosUrl.substringBefore("/shorts/")
    val videoId = sosUrl.substringAfter("/shorts/").substringBefore("?").substringBefore("/")
    "$prefix/watch?v=$videoId"
  } else {
    sosUrl
  }
}

/**
 * Normalizes a YouTube URL into a clean, dot-free raw video URL ready to be copied and pasted
 * into SaveFrom or any custom video downloader text box.
 */
fun buildCleanRawYoutubeUrl(youtubeUrl: String): String {
  val clean = YouTubeOptimizationScripts.toCleanNonDotUrl(youtubeUrl).trim()
  if (clean.isBlank()) return "https://m.youtube.com/"
  return clean
}

/**
 * Resolves the initial URL to load in the download popup for a given [DownloadSource].
 * - `SOS_DOMAIN_REWRITE`: Rewrites the YouTube link to `https://sosyoutube.com/watch?v=...`
 * - `AUTO_PASTE_TEXTBOX`: Loads the converter landing page (e.g., `https://en1.savefrom.net/1-youtube-video-downloader-22wW/`)
 *   and automatically pastes the raw YouTube link into the page's input box.
 * - `URL_TEMPLATE`: Replaces `{url}`, `{encoded_url}`, or `{id}` in the custom template URL.
 */
fun buildDownloadSourceUrl(source: DownloadSource, rawYoutubeUrl: String): String {
  val cleanRaw = buildCleanRawYoutubeUrl(rawYoutubeUrl)
  return when (source.mode) {
    DownloadSourceMode.SOS_DOMAIN_REWRITE -> buildSosYouTubeUrl(cleanRaw)
    DownloadSourceMode.AUTO_PASTE_TEXTBOX -> {
      val base = source.baseUrl.trim()
      if (base.contains("{url}") || base.contains("{encoded_url}") || base.contains("{id}")) {
        val vid = YouTubeOptimizationScripts.extractVideoId(cleanRaw)
        base
          .replace("{url}", cleanRaw)
          .replace("{encoded_url}", Uri.encode(cleanRaw))
          .replace("{id}", vid)
      } else {
        base
      }
    }
    DownloadSourceMode.URL_TEMPLATE -> {
      val base = source.baseUrl.trim()
      val vid = YouTubeOptimizationScripts.extractVideoId(cleanRaw)
      when {
        base.contains("{url}") || base.contains("{encoded_url}") || base.contains("{id}") ->
          base
            .replace("{url}", cleanRaw)
            .replace("{encoded_url}", Uri.encode(cleanRaw))
            .replace("{id}", vid)
        base.contains("sosyoutube", ignoreCase = true) -> buildSosYouTubeUrl(cleanRaw)
        base.endsWith("=") || base.endsWith("/") -> base + Uri.encode(cleanRaw)
        else -> base
      }
    }
  }
}

private fun copyRawLinkToSystemClipboard(context: Context, rawYoutubeUrl: String): String {
  val cleanLink = buildCleanRawYoutubeUrl(rawYoutubeUrl)
  runCatching {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("YouTube Video Link", cleanLink))
  }
  return cleanLink
}

private val POPUP_AD_HOST_KEYWORDS =
  listOf(
    "doubleclick.net",
    "googlesyndication.com",
    "googleadservices.com",
    "popads.net",
    "popcash.net",
    "propellerads",
    "adsterra",
    "exoclick",
    "clickadu",
    "onclick",
    "trafficjunky",
    "juicyads",
    "admaven",
    "monetag",
    "pushwoosh",
    "highperformanceformat",
    "betway",
    "1xbet",
    "casino",
    "aliexpr",
    "shopee",
    "lazada",
  )

private fun isSosYouTubeUrl(url: String?): Boolean {
  if (url.isNullOrBlank()) return false
  val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
  return host.contains("sosyoutube") || host.contains("ssoyoutube")
}

private fun isKnownAdHost(url: String): Boolean {
  if (isSosYouTubeUrl(url)) return false
  val lower = url.lowercase()
  return POPUP_AD_HOST_KEYWORDS.any { lower.contains(it) } ||
    YouTubeOptimizationScripts.shouldBlockRequest(lower)
}

/**
 * Detects direct media stream or file download URLs (such as `googlevideo.com/videoplayback` or
 * direct `.mp4`/`.webm`/`.m4a`/`.mp3` streams) that Android WebView might otherwise try to play
 * inline instead of passing to `DownloadListener`.
 */
fun isDirectMediaStreamDownloadUrl(url: String?): Boolean {
  if (url.isNullOrBlank()) return false
  val lower = url.lowercase()
  if (isSosYouTubeUrl(lower) || isKnownAdHost(lower)) return false
  val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
  val host = uri.host?.lowercase().orEmpty()
  val path = uri.path?.lowercase().orEmpty()
  val query = uri. encodedQuery?.lowercase().orEmpty()

  if (host.contains("googlevideo.com") && path.contains("videoplayback")) {
    return true
  }
  if (
    path.endsWith(".mp4") ||
      path.endsWith(".mkv") ||
      path.endsWith(".webm") ||
      path.endsWith(".m4a") ||
      path.endsWith(".mp3") ||
      path.endsWith(".bin")
  ) {
    return true
  }
  if (
    (query.contains("mime=video") || query.contains("mime=audio")) &&
      (query.contains("expire=") || query.contains("sig") || query.contains("token") || host.contains("googlevideo"))
  ) {
    return true
  }
  return false
}

private fun isLikelyDownloadOrConverterUrl(
  url: String,
  activeConverterHost: String,
  customSources: List<DownloadSource> = emptyList(),
): Boolean {
  if (isSosYouTubeUrl(url)) return true
  if (isDirectMediaStreamDownloadUrl(url)) return true
  val lower = url.lowercase()
  val host = runCatching { Uri.parse(lower).host.orEmpty() }.getOrDefault("")
  if (
    activeConverterHost.isNotBlank() &&
      (host == activeConverterHost ||
        host.endsWith(".$activeConverterHost") ||
        activeConverterHost.endsWith(".$host") ||
        sameRootDomain(host, activeConverterHost))
  ) {
    return true
  }
  if (
    customSources.any { src ->
      val customHost = runCatching { Uri.parse(src.baseUrl).host?.lowercase().orEmpty() }.getOrDefault("")
      customHost.isNotBlank() && (host == customHost || sameRootDomain(host, customHost))
    }
  ) {
    return true
  }
  if (
    host.contains("ssyoutube") ||
      host.contains("savefrom") ||
      host.contains("sf-converter") ||
      host.contains("sfrom.net") ||
      host.contains("y2mate") ||
      host.contains("savetube") ||
      host.contains("snapsave") ||
      host.contains("cobalt") ||
      host.contains("yt1s") ||
      host.contains("dlsrv") ||
      host.contains("rapidcdn") ||
      host.contains("oceanaver") ||
      host.contains("googlevideo.com") ||
      host.contains("ytimg.com")
  ) {
    return true
  }
  return lower.contains(".mp4") ||
    lower.contains(".webm") ||
    lower.contains(".mkv") ||
    lower.contains(".m4a") ||
    lower.contains(".mp3") ||
    lower.contains(".bin") ||
    lower.contains("videoplayback") ||
    lower.contains("/convert") ||
    lower.contains("/download") ||
    lower.contains("download=") ||
    lower.contains("force_download") ||
    lower.contains("dl=1") ||
    lower.contains("token=")
}

private fun sameRootDomain(hostA: String, hostB: String): Boolean {
  val partsA = hostA.split('.').filter { it.isNotBlank() }
  val partsB = hostB.split('.').filter { it.isNotBlank() }
  if (partsA.size < 2 || partsB.size < 2) return false
  return partsA.takeLast(2) == partsB.takeLast(2)
}

class SosBlobBridge(
  private val onBlobFetched: (blobUrl: String, dataUri: String, mimeType: String) -> Unit,
  private val onDirectDownloadClick: (url: String, mimeType: String) -> Unit,
) {
  @JavascriptInterface
  fun onBlobReady(blobUrl: String, dataUri: String, mimeType: String) {
    onBlobFetched(blobUrl, dataUri, mimeType)
  }

  @JavascriptInterface
  fun onDirectUrlClicked(url: String, mimeType: String) {
    onDirectDownloadClick(url, mimeType)
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SosYouTubePopupDialog(
  targetYoutubeUrl: String,
  videoTitle: String,
  autoScrollEnabled: Boolean = true,
  defaultSourceId: String = DownloadSource.ID_SSYOUTUBE,
  customSources: List<DownloadSource> = emptyList(),
  onSelectDefaultSource: (String) -> Unit = {},
  onAddCustomSource: (name: String, url: String, mode: DownloadSourceMode, makeDefault: Boolean) -> DownloadSource? =
    { _, _, _, _ -> null },
  onRemoveCustomSource: (String) -> Unit = {},
  onDismiss: () -> Unit,
  onDownloadRequested: (PendingWebDownload, blobDataUri: String?) -> Unit,
  guessFileName: (url: String, contentDisposition: String?, mimeType: String?, title: String) -> String,
) {
  val context = LocalContext.current
  val allSources = remember(customSources) { DownloadSource.BUILT_IN_SOURCES + customSources }
  var activeSource by remember(defaultSourceId) {
    mutableStateOf(
      allSources.firstOrNull { it.id == defaultSourceId } ?: DownloadSource.SSYOUTUBE
    )
  }
  LaunchedEffect(customSources, defaultSourceId) {
    val updatedAll = DownloadSource.BUILT_IN_SOURCES + customSources
    if (updatedAll.none { it.id == activeSource.id }) {
      activeSource =
        updatedAll.firstOrNull { it.id == defaultSourceId } ?: DownloadSource.SSYOUTUBE
    }
  }

  val cleanRawYoutubeUrl = remember(targetYoutubeUrl) { buildCleanRawYoutubeUrl(targetYoutubeUrl) }
  val initialTargetUrl =
    remember(targetYoutubeUrl, activeSource) {
      buildDownloadSourceUrl(activeSource, cleanRawYoutubeUrl)
    }

  var showSourceSwitcher by remember { mutableStateOf(false) }
  var showAddCustomSourceDialog by remember { mutableStateOf(false) }

  // Pop-up blocker is ON by default, while allowing sosyoutube.com and the first popup to the converter site
  var blockPopups by remember { mutableStateOf(true) }
  val blockPopupsAtomic = remember { AtomicBoolean(true) }
  LaunchedEffect(blockPopups) { blockPopupsAtomic.set(blockPopups) }

  val autoScrollAtomic = remember { AtomicBoolean(autoScrollEnabled) }
  LaunchedEffect(autoScrollEnabled) { autoScrollAtomic.set(autoScrollEnabled) }

  val activeSourceRef = remember { AtomicReference(activeSource) }
  LaunchedEffect(activeSource) { activeSourceRef.set(activeSource) }

  val customSourcesRef = remember { AtomicReference(customSources) }
  LaunchedEffect(customSources) { customSourcesRef.set(customSources) }

  // Tracks whether the first popup from sosyoutube.com -> converter site (e.g. ssyoutube.is) has been allowed
  val firstConverterPopupAllowed =
    remember(targetYoutubeUrl, activeSource.id) {
      AtomicBoolean(activeSource.mode != DownloadSourceMode.SOS_DOMAIN_REWRITE)
    }
  val activeConverterHostRef =
    remember(targetYoutubeUrl, activeSource.id) {
      val initialHost =
        if (activeSource.mode != DownloadSourceMode.SOS_DOMAIN_REWRITE) {
          runCatching { Uri.parse(activeSource.baseUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        } else {
          ""
        }
      AtomicReference(initialHost)
    }

  var loadProgress by remember { mutableIntStateOf(10) }
  var currentDisplayUrl by remember { mutableStateOf(initialTargetUrl) }
  var canGoBack by remember { mutableStateOf(false) }
  var blockedCount by remember { mutableIntStateOf(0) }
  var popupWebView by remember { mutableStateOf<WebView?>(null) }

  val currentOnDownloadRequested by rememberUpdatedState(onDownloadRequested)
  val currentGuessFileName by rememberUpdatedState(guessFileName)
  val currentTitle by rememberUpdatedState(videoTitle)
  val currentRawYoutubeUrl by rememberUpdatedState(cleanRawYoutubeUrl)

  fun triggerPendingDownload(
    url: String,
    userAgent: String,
    contentDisposition: String?,
    mimeType: String?,
    contentLength: Long,
    refererUrl: String?,
  ) {
    val resolvedMime = mimeType.orEmpty().ifBlank { "video/mp4" }
    val fileName = currentGuessFileName(url, contentDisposition, resolvedMime, currentTitle)
    val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
    currentOnDownloadRequested(
      PendingWebDownload(
        url = url,
        userAgent = userAgent,
        contentDisposition = contentDisposition.orEmpty(),
        mimeType = resolvedMime,
        contentLength = contentLength,
        suggestedFileName = fileName,
        cookies = cookies,
        refererUrl = refererUrl,
      ),
      null,
    )
  }

  fun buildInjectedScript(
    blockSubsequentPopups: Boolean,
    enableAutoScroll: Boolean,
    source: DownloadSource,
    rawVideoUrlToPaste: String,
    forceRepaste: Boolean = false,
  ): String {
    val escapedVideoUrl = JSONObject.quote(rawVideoUrlToPaste)
    val shouldAutoPaste = source.mode == DownloadSourceMode.AUTO_PASTE_TEXTBOX

    val popupHandlingJs =
      if (blockSubsequentPopups) {
        """
        if (!window.__sosOrigOpen) { window.__sosOrigOpen = window.open; }
        window.open = function(url) {
          var host = (location.hostname || '').toLowerCase();
          var isOnSos = host.indexOf('sosyoutube') !== -1 || host.indexOf('ssoyoutube') !== -1;
          var targetStr = String(url || '');
          var lowerTarget = targetStr.toLowerCase();
          if (isOnSos) {
            if (targetStr) { location.assign(targetStr); }
            return window;
          }
          var isDownloadTarget =
            lowerTarget.indexOf('googlevideo.com') !== -1 ||
            lowerTarget.indexOf('videoplayback') !== -1 ||
            lowerTarget.indexOf('.mp4') !== -1 ||
            lowerTarget.indexOf('.webm') !== -1 ||
            lowerTarget.indexOf('.mkv') !== -1 ||
            lowerTarget.indexOf('.m4a') !== -1 ||
            lowerTarget.indexOf('.mp3') !== -1 ||
            lowerTarget.indexOf('mime=video') !== -1 ||
            lowerTarget.indexOf('mime=audio') !== -1 ||
            lowerTarget.indexOf('download=') !== -1 ||
            lowerTarget.indexOf('force_download') !== -1 ||
            lowerTarget.indexOf('dl=1') !== -1 ||
            lowerTarget.indexOf('sf-converter') !== -1 ||
            lowerTarget.indexOf('savefrom') !== -1 ||
            lowerTarget.indexOf('ssyoutube') !== -1;
          if (isDownloadTarget && targetStr.indexOf('http') === 0) {
            location.assign(targetStr);
            return window;
          }
          try { if (window.SosUiNotify && window.SosUiNotify.onBlocked) window.SosUiNotify.onBlocked(); } catch(e){}
          return null;
        };
        """.trimIndent()
      } else {
        """
        if (window.__sosOrigOpen) { window.open = window.__sosOrigOpen; }
        """.trimIndent()
      }

    val autoPasteJs =
      if (shouldAutoPaste) {
        """
        (function() {
          var rawUrl = $escapedVideoUrl;
          if (!rawUrl) return;
          if (${if (forceRepaste) "true" else "false"}) {
            window.__ytAutoPastedUrl = '';
          }
          if (window.__ytAutoPastedUrl === rawUrl) return;

          function setNativeInputValue(el, val) {
            try {
              var proto = Object.getPrototypeOf(el);
              var desc = proto ? Object.getOwnPropertyDescriptor(proto, 'value') : null;
              if (desc && desc.set) {
                desc.set.call(el, val);
              } else {
                el.value = val;
              }
            } catch (e) {
              el.value = val;
            }
            el.dispatchEvent(new Event('focus', { bubbles: true }));
            el.dispatchEvent(new Event('input', { bubbles: true }));
            el.dispatchEvent(new Event('change', { bubbles: true }));
            el.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true, key: 'v' }));
          }

          function findUrlInputBox() {
            var selectors = [
              'input#sf_url',
              'input[name="sf_url"]',
              '.sf-url-input input',
              'form#sf_form input[type="text"]',
              'input[type="url"]',
              'input[name*="url" i]',
              'input[id*="url" i]',
              'input[placeholder*="link" i]',
              'input[placeholder*="paste" i]',
              'input[placeholder*="youtube" i]',
              'input[placeholder*="http" i]',
              'input[type="search"]',
              'input[type="text"]'
            ];
            for (var i = 0; i < selectors.length; i++) {
              var el = document.querySelector(selectors[i]);
              if (el && el.offsetParent !== null && !el.disabled && !el.readOnly) {
                return el;
              }
            }
            return null;
          }

          function findSubmitButton(inputEl) {
            var btnSelectors = [
              '#sf_submit',
              'button#sf_submit',
              'form#sf_form button[type="submit"]',
              'button[type="submit"]',
              'input[type="submit"]',
              'button[class*="submit" i]',
              'button[class*="download" i]',
              'button[id*="submit" i]',
              'button[id*="search" i]'
            ];
            for (var i = 0; i < btnSelectors.length; i++) {
              var btn = document.querySelector(btnSelectors[i]);
              if (btn && btn.offsetParent !== null) {
                return btn;
              }
            }
            if (inputEl && inputEl.form) {
              var formBtn = inputEl.form.querySelector('button, input[type="submit"]');
              if (formBtn) return formBtn;
            }
            return null;
          }

          var pasteAttempts = 0;
          var pasteTimer = setInterval(function() {
            pasteAttempts++;
            if (window.__ytAutoPastedUrl === rawUrl || pasteAttempts > 28) {
              clearInterval(pasteTimer);
              return;
            }
            var inputEl = findUrlInputBox();
            if (inputEl) {
              window.__ytAutoPastedUrl = rawUrl;
              clearInterval(pasteTimer);
              inputEl.focus();
              setNativeInputValue(inputEl, rawUrl);
              setTimeout(function() {
                setNativeInputValue(inputEl, rawUrl);
                var submitBtn = findSubmitButton(inputEl);
                if (submitBtn) {
                  submitBtn.click();
                } else if (inputEl.form && typeof inputEl.form.submit === 'function') {
                  inputEl.form.submit();
                } else {
                  inputEl.dispatchEvent(new KeyboardEvent('keydown', { bubbles: true, key: 'Enter', keyCode: 13 }));
                }
              }, 320);
            }
          }, 240);
        })();
        """.trimIndent()
      } else {
        ""
      }

    val directDownloadAnchorInterceptJs =
      """
      if (!window.__ytDownloadClickHooked) {
        window.__ytDownloadClickHooked = true;
        document.addEventListener('click', function(e) {
          try {
            var a = e.target && e.target.closest ? e.target.closest('a') : null;
            if (!a) return;
            var href = a.href || a.getAttribute('href') || '';
            if (!href || href.indexOf('javascript:') === 0 || href === '#') return;
            var lower = href.toLowerCase();
            var hasDownloadAttr = a.hasAttribute('download');
            var isDirectMedia =
              lower.indexOf('googlevideo.com/videoplayback') !== -1 ||
              ((lower.indexOf('mime=video') !== -1 || lower.indexOf('mime=audio') !== -1) && lower.indexOf('http') === 0);
            if (isDirectMedia && window.SosBlobBridge && window.SosBlobBridge.onDirectUrlClicked) {
              e.preventDefault();
              e.stopPropagation();
              var mime = lower.indexOf('mime=audio') !== -1 ? 'audio/mp4' : 'video/mp4';
              window.SosBlobBridge.onDirectUrlClicked(href, mime);
              return;
            }
            if (hasDownloadAttr && a.target === '_blank' && href.indexOf('http') === 0) {
              a.removeAttribute('target');
            }
          } catch (err) {}
        }, true);
      }
      """.trimIndent()

    val autoScrollJs =
      if (enableAutoScroll) {
        """
        (function() {
          var host = (location.hostname || '').toLowerCase();
          if (host.indexOf('sosyoutube') !== -1 || host.indexOf('ssoyoutube') !== -1) return;
          if (window.__ytAutoScrolledForPath === location.pathname + location.search) return;

          var userTouched = false;
          window.addEventListener('touchstart', function() { userTouched = true; }, { passive: true, once: true });

          function findDownloadSectionTop() {
            var selectors = [
              '#sf_result .media-result',
              '#sf_result .result-box',
              '.def-btn-box',
              'img[src*="ytimg.com"]',
              'img[src*="youtube.com"]',
              '.nav-tabs',
              'table.table',
              'table',
              '#result',
              '.result',
              '.download-box'
            ];
            for (var i = 0; i < selectors.length; i++) {
              var el = document.querySelector(selectors[i]);
              if (el) {
                var rect = el.getBoundingClientRect();
                if (rect.height > 20 && rect.width > 50) {
                  var absTop = rect.top + (window.pageYOffset || document.documentElement.scrollTop || 0);
                  if (absTop > 60) {
                    return Math.max(0, absTop - 24);
                  }
                }
              }
            }
            return -1;
          }

          var attempts = 0;
          var didInitialJump = false;
          var timer = setInterval(function() {
            attempts++;
            if (userTouched || attempts > 26) {
              clearInterval(timer);
              return;
            }
            var targetY = findDownloadSectionTop();
            if (targetY > 0) {
              window.__ytAutoScrolledForPath = location.pathname + location.search;
              window.scrollTo({ top: targetY, behavior: 'smooth' });
              if (attempts >= 5) {
                clearInterval(timer);
              }
            } else if (!didInitialJump && !${if (shouldAutoPaste) "true" else "false"} && document.documentElement.scrollHeight > window.innerHeight + 140) {
              didInitialJump = true;
              var fallbackY = Math.round(window.innerHeight * 0.45);
              window.scrollTo({ top: fallbackY, behavior: 'smooth' });
            }
          }, 250);
        })();
        """.trimIndent()
      } else {
        ""
      }

    return """
      (function() {
        try {
          var sid = 'sos-clean-style';
          if (!document.getElementById(sid)) {
            var st = document.createElement('style');
            st.id = sid;
            st.textContent = '*, *::before, *::after { -webkit-tap-highlight-color: transparent !important; outline: none !important; } *:focus, *:active { outline: none !important; box-shadow: none !important; }';
            (document.head || document.documentElement).appendChild(st);
          }
          $popupHandlingJs
          $directDownloadAnchorInterceptJs
          $autoPasteJs
          $autoScrollJs
        } catch(e) {}
      })();
    """.trimIndent()
  }

  fun switchDownloadSource(newSource: DownloadSource, makePermanentDefault: Boolean = false) {
    activeSource = newSource
    activeSourceRef.set(newSource)
    if (makePermanentDefault) {
      onSelectDefaultSource(newSource.id)
    }
    val isRewrite = newSource.mode == DownloadSourceMode.SOS_DOMAIN_REWRITE
    firstConverterPopupAllowed.set(!isRewrite)
    val initialHost =
      if (!isRewrite) {
        runCatching { Uri.parse(newSource.baseUrl).host?.lowercase().orEmpty() }.getOrDefault("")
      } else {
        ""
      }
    activeConverterHostRef.set(initialHost)

    if (newSource.mode == DownloadSourceMode.AUTO_PASTE_TEXTBOX) {
      copyRawLinkToSystemClipboard(context, currentRawYoutubeUrl)
      Toast.makeText(
        context,
        "Copied video link & pasting into ${newSource.name}...",
        Toast.LENGTH_SHORT,
      ).show()
    }

    val targetUrl = buildDownloadSourceUrl(newSource, currentRawYoutubeUrl)
    currentDisplayUrl = targetUrl
    showSourceSwitcher = false
    popupWebView?.loadUrl(targetUrl)
  }

  var isWebViewReady by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    withFrameNanos {}
    isWebViewReady = true
  }

  fun createPopupWebView(hostCtx: Context): WebView =
    WebView(hostCtx).apply {
      layoutParams =
        ViewGroup.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT,
        )
      setLayerType(View.LAYER_TYPE_HARDWARE, null)
      overScrollMode = View.OVER_SCROLL_NEVER

      CookieManager.getInstance().setAcceptCookie(true)
      CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

      settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        useWideViewPort = true
        loadWithOverviewMode = true
        setSupportMultipleWindows(true)
        javaScriptCanOpenWindowsAutomatically = true
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        userAgentString = userAgentString.replace("; wv", "")
      }

      addJavascriptInterface(
        SosBlobBridge(
          onBlobFetched = { blobUrl, dataUri, mime ->
            post {
              val fileName = currentGuessFileName(blobUrl, null, mime, currentTitle)
              currentOnDownloadRequested(
                PendingWebDownload(
                  url = blobUrl,
                  userAgent = settings.userAgentString,
                  contentDisposition = "",
                  mimeType = mime.ifBlank { "video/mp4" },
                  contentLength = 0L,
                  suggestedFileName = fileName,
                  cookies = null,
                  refererUrl = url ?: currentDisplayUrl,
                ),
                dataUri,
              )
            }
          },
          onDirectDownloadClick = { directUrl, mime ->
            post {
              triggerPendingDownload(
                url = directUrl,
                userAgent = settings.userAgentString,
                contentDisposition = null,
                mimeType = mime,
                contentLength = 0L,
                refererUrl = url ?: currentDisplayUrl,
              )
            }
          },
        ),
        "SosBlobBridge",
      )

      addJavascriptInterface(
        object {
          @JavascriptInterface
          fun onBlocked() {
            post { blockedCount += 1 }
          }
        },
        "SosUiNotify",
      )

      setDownloadListener { dlUrl, userAgent, contentDisposition, mimetype, contentLength ->
        if (dlUrl.startsWith("blob:", ignoreCase = true)) {
          val safeBlob = dlUrl.replace("'", "\\'")
          val safeMime = mimetype.orEmpty().replace("'", "\\'")
          evaluateJavascript(
            """
            (function(){
              fetch('$safeBlob').then(function(r){ return r.blob(); }).then(function(b){
                var rd = new FileReader();
                rd.onloadend = function(){
                  if (window.SosBlobBridge) {
                    window.SosBlobBridge.onBlobReady('$safeBlob', rd.result || '', b.type || '$safeMime');
                  }
                };
                rd.readAsDataURL(b);
              }).catch(function(){});
            })();
            """.trimIndent(),
            null,
          )
        } else {
          triggerPendingDownload(
            url = dlUrl,
            userAgent = userAgent.ifBlank { settings.userAgentString },
            contentDisposition = contentDisposition,
            mimeType = mimetype,
            contentLength = contentLength,
            refererUrl = url ?: currentDisplayUrl,
          )
        }
      }

      webViewClient =
        object : WebViewClient() {
          override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?,
          ): WebResourceResponse? {
            val reqUrl = request?.url?.toString() ?: return null
            if (isSosYouTubeUrl(reqUrl)) {
              return super.shouldInterceptRequest(view, request)
            }
            if (blockPopupsAtomic.get() && isKnownAdHost(reqUrl)) {
              return YouTubeOptimizationScripts.emptyResponse()
            }
            return super.shouldInterceptRequest(view, request)
          }

          override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?,
          ): Boolean {
            val reqUrl = request?.url?.toString() ?: return false
            // Never block sosyoutube.com whatsoever
            if (isSosYouTubeUrl(reqUrl)) {
              return false
            }

            // If this is a direct video/audio stream URL (e.g. googlevideo.com/videoplayback),
            // intercept it directly into our download dialog instead of playing inline or blocking.
            if (isDirectMediaStreamDownloadUrl(reqUrl)) {
              val mime =
                if (reqUrl.contains("mime=audio", ignoreCase = true)) "audio/mp4" else "video/mp4"
              triggerPendingDownload(
                url = reqUrl,
                userAgent = view?.settings?.userAgentString.orEmpty(),
                contentDisposition = null,
                mimeType = mime,
                contentLength = 0L,
                refererUrl = view?.url ?: currentDisplayUrl,
              )
              return true
            }

            val currentUrl = view?.url ?: currentDisplayUrl
            val isFromSos = isSosYouTubeUrl(currentUrl)

            // If navigating away from sosyoutube.com for the first time, allow it and record converter host
            if (isFromSos || !firstConverterPopupAllowed.get()) {
              if (!isKnownAdHost(reqUrl)) {
                firstConverterPopupAllowed.set(true)
                val targetHost =
                  runCatching { Uri.parse(reqUrl).host?.lowercase().orEmpty() }.getOrDefault("")
                if (targetHost.isNotBlank()) {
                  activeConverterHostRef.set(targetHost)
                }
                return false
              }
            }

            if (blockPopupsAtomic.get()) {
              if (isKnownAdHost(reqUrl)) {
                blockedCount += 1
                return true
              }
              val converterHost = activeConverterHostRef.get()
              if (
                request?.isForMainFrame == true &&
                  !isLikelyDownloadOrConverterUrl(reqUrl, converterHost, customSourcesRef.get())
              ) {
                blockedCount += 1
                return true
              }
            }
            return false
          }

          override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            if (!url.isNullOrBlank()) {
              currentDisplayUrl = url
              if (!isSosYouTubeUrl(url) && !isKnownAdHost(url)) {
                firstConverterPopupAllowed.set(true)
                val host =
                  runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
                if (host.isNotBlank() && activeConverterHostRef.get().isBlank()) {
                  activeConverterHostRef.set(host)
                }
              }
            }
            canGoBack = view?.canGoBack() == true
          }

          override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (!url.isNullOrBlank()) currentDisplayUrl = url
            canGoBack = view?.canGoBack() == true
            view?.evaluateJavascript(
              buildInjectedScript(
                blockSubsequentPopups = blockPopupsAtomic.get(),
                enableAutoScroll = autoScrollAtomic.get(),
                source = activeSourceRef.get(),
                rawVideoUrlToPaste = currentRawYoutubeUrl,
              ),
              null,
            )
          }
        }

      webChromeClient =
        object : WebChromeClient() {
          override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            loadProgress = newProgress
            canGoBack = view?.canGoBack() == true
          }

          override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?,
          ): Boolean {
            val currentUrl = view?.url ?: currentDisplayUrl
            val isOnSos = isSosYouTubeUrl(currentUrl)
            val allowAsFirstConverterPopup = isOnSos || !firstConverterPopupAllowed.get()

            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            val tempWebView = WebView(context)
            tempWebView.settings.javaScriptEnabled = true
            tempWebView.settings.domStorageEnabled = true
            tempWebView.settings.userAgentString = settings.userAgentString

            tempWebView.setDownloadListener { dlUrl, ua, disposition, mime, len ->
              triggerPendingDownload(
                url = dlUrl,
                userAgent = ua.ifBlank { settings.userAgentString },
                contentDisposition = disposition,
                mimeType = mime,
                contentLength = len,
                refererUrl = currentUrl,
              )
              runCatching { tempWebView.destroy() }
            }

            fun handlePopupTargetUrl(wv: WebView?, target: String) {
              if (target.isBlank() || target == "about:blank") return
              if (isKnownAdHost(target)) {
                blockedCount += 1
                runCatching { wv?.destroy() }
                return
              }
              if (isDirectMediaStreamDownloadUrl(target)) {
                val mime =
                  if (target.contains("mime=audio", ignoreCase = true)) "audio/mp4" else "video/mp4"
                triggerPendingDownload(
                  url = target,
                  userAgent = settings.userAgentString,
                  contentDisposition = null,
                  mimeType = mime,
                  contentLength = 0L,
                  refererUrl = currentUrl,
                )
                runCatching { wv?.destroy() }
                return
              }
              if (allowAsFirstConverterPopup) {
                firstConverterPopupAllowed.set(true)
                val host =
                  runCatching { Uri.parse(target).host?.lowercase().orEmpty() }.getOrDefault("")
                if (host.isNotBlank() && !isSosYouTubeUrl(target)) {
                  activeConverterHostRef.set(host)
                }
                view?.loadUrl(target)
                runCatching { wv?.destroy() }
                return
              }
              val converterHost = activeConverterHostRef.get()
              if (
                !blockPopupsAtomic.get() ||
                  isLikelyDownloadOrConverterUrl(target, converterHost, customSourcesRef.get())
              ) {
                view?.loadUrl(target)
              } else {
                blockedCount += 1
              }
              runCatching { wv?.destroy() }
            }

            tempWebView.webViewClient =
              object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                  wv: WebView?,
                  req: WebResourceRequest?,
                ): Boolean {
                  val target = req?.url?.toString().orEmpty()
                  if (target.isNotBlank()) {
                    handlePopupTargetUrl(wv, target)
                  }
                  return true
                }

                override fun onPageStarted(wv: WebView?, url: String?, favicon: Bitmap?) {
                  if (!url.isNullOrBlank() && url != "about:blank") {
                    handlePopupTargetUrl(wv, url)
                  }
                }
              }
            transport.webView = tempWebView
            resultMsg.sendToTarget()
            return true
          }
        }

      if (activeSource.mode == DownloadSourceMode.AUTO_PASTE_TEXTBOX) {
        copyRawLinkToSystemClipboard(context, cleanRawYoutubeUrl)
      }
      loadUrl(initialTargetUrl)
    }

  LaunchedEffect(targetYoutubeUrl) {
    val isRewrite = activeSource.mode == DownloadSourceMode.SOS_DOMAIN_REWRITE
    firstConverterPopupAllowed.set(!isRewrite)
    activeConverterHostRef.set(
      if (!isRewrite) {
        runCatching { Uri.parse(activeSource.baseUrl).host?.lowercase().orEmpty() }.getOrDefault("")
      } else {
        ""
      }
    )
    if (activeSource.mode == DownloadSourceMode.AUTO_PASTE_TEXTBOX) {
      copyRawLinkToSystemClipboard(context, cleanRawYoutubeUrl)
    }
    val newUrl = buildDownloadSourceUrl(activeSource, cleanRawYoutubeUrl)
    currentDisplayUrl = newUrl
    popupWebView?.loadUrl(newUrl)
  }

  LaunchedEffect(popupWebView, blockPopups, autoScrollEnabled, activeSource) {
    popupWebView?.evaluateJavascript(
      buildInjectedScript(
        blockSubsequentPopups = blockPopups,
        enableAutoScroll = autoScrollEnabled,
        source = activeSource,
        rawVideoUrlToPaste = cleanRawYoutubeUrl,
      ),
      null,
    )
  }

  DisposableEffect(Unit) {
    onDispose {
      popupWebView?.let { wv ->
        wv.stopLoading()
        wv.destroy()
      }
      popupWebView = null
    }
  }

  // Press back to go back to previous site inside the same popup window
  BackHandler(enabled = true) {
    if (showSourceSwitcher) {
      showSourceSwitcher = false
    } else if (popupWebView?.canGoBack() == true) {
      popupWebView?.goBack()
    } else {
      onDismiss()
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties =
      DialogProperties(
        usePlatformDefaultWidth = false,
        dismissOnBackPress = false,
        dismissOnClickOutside = false,
        decorFitsSystemWindows = false,
      ),
  ) {
    Box(
      modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 8.dp, vertical = 10.dp),
      contentAlignment = Alignment.Center,
    ) {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth(0.98f).fillMaxHeight(0.94f),
      ) {
      Column(modifier = Modifier.fillMaxSize()) {
        // Popup Top Toolbar
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(MaterialTheme.colorScheme.surfaceVariant)
              .padding(horizontal = 6.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = {
              if (popupWebView?.canGoBack() == true) {
                popupWebView?.goBack()
              } else {
                onDismiss()
              }
            },
            modifier = Modifier.testTag("popup_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = "Back",
            )
          }

          // Clickable Weblink & Source Switcher Pill
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
            border =
              BorderStroke(
                1.dp,
                if (showSourceSwitcher) YouTubeRed
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
              ),
            modifier =
              Modifier.weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable { showSourceSwitcher = !showSourceSwitcher }
                .testTag("popup_weblink_button"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Rounded.Language,
                contentDescription = "Switch download source",
                tint = YouTubeRed,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Text(
                    text = activeSource.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = YouTubeRed,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text =
                      runCatching { Uri.parse(currentDisplayUrl).host }.getOrNull()
                        ?: "sosyoutube.com",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Text(
                  text =
                    if (blockedCount > 0 && blockPopups) {
                      "$blockedCount pop-up${if (blockedCount == 1) "" else "s"} blocked • Tap link to switch source"
                    } else {
                      "Tap link to switch source (SSYouTube / SaveFrom)"
                    },
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Icon(
                imageVector =
                  if (showSourceSwitcher) Icons.Rounded.KeyboardArrowUp
                  else Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Toggle source list",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
              )
            }
          }

          // Pop-up Blocker Toggle (ON by default)
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(start = 4.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Shield,
              contentDescription = "Block pop-ups",
              tint = if (blockPopups) YouTubeRed else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(15.dp),
            )
            Switch(
              checked = blockPopups,
              onCheckedChange = { blockPopups = it },
              colors =
                SwitchDefaults.colors(
                  checkedThumbColor = Color.White,
                  checkedTrackColor = YouTubeRed,
                ),
              modifier = Modifier.scale(0.72f).testTag("block_popups_switch"),
            )
          }

          IconButton(
            onClick = { popupWebView?.reload() },
            modifier = Modifier.size(36.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = "Reload",
              modifier = Modifier.size(19.dp),
            )
          }

          IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(36.dp).testTag("close_popup_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = "Close",
              modifier = Modifier.size(20.dp),
            )
          }
        }

        // Expandable Download Source Switcher Panel when user clicks the weblink
        AnimatedVisibility(visible = showSourceSwitcher) {
          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
            modifier = Modifier.fillMaxWidth().testTag("popup_source_switcher_panel"),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "Select Download Source",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.Bold,
                )
                TextButton(
                  onClick = { showAddCustomSourceDialog = true },
                  modifier = Modifier.testTag("popup_add_custom_source_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = YouTubeRed,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Add Custom Source", color = YouTubeRed, fontWeight = FontWeight.Bold)
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                allSources.forEach { src ->
                  val isSelected = activeSource.id == src.id
                  val isPermanentDefault = defaultSourceId == src.id
                  FilterChip(
                    selected = isSelected,
                    onClick = { switchDownloadSource(src) },
                    label = {
                      Text(
                        text = if (isPermanentDefault) "${src.name} (Default)" else src.name,
                        fontWeight = FontWeight.SemiBold,
                      )
                    },
                    leadingIcon =
                      if (isSelected) {
                        {
                          Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                          )
                        }
                      } else {
                        null
                      },
                    trailingIcon =
                      if (!src.isBuiltIn) {
                        {
                          IconButton(
                            onClick = { onRemoveCustomSource(src.id) },
                            modifier = Modifier.size(18.dp),
                          ) {
                            Icon(
                              imageVector = Icons.Rounded.DeleteOutline,
                              contentDescription = "Remove ${src.name}",
                              modifier = Modifier.size(14.dp),
                            )
                          }
                        }
                      } else {
                        null
                      },
                    colors =
                      FilterChipDefaults.filterChipColors(
                        selectedContainerColor = YouTubeRed,
                        selectedLabelColor = Color.White,
                        selectedLeadingIconColor = Color.White,
                      ),
                    modifier = Modifier.testTag("popup_source_chip_${src.id}"),
                  )
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                if (activeSource.id != defaultSourceId) {
                  OutlinedButton(
                    onClick = { onSelectDefaultSource(activeSource.id) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("popup_make_default_source_button"),
                  ) {
                    Text("Set ${activeSource.name} as Permanent Default")
                  }
                } else {
                  Text(
                    text = "${activeSource.name} is your default download source",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }

                if (activeSource.mode == DownloadSourceMode.AUTO_PASTE_TEXTBOX) {
                  TextButton(
                    onClick = {
                      copyRawLinkToSystemClipboard(context, cleanRawYoutubeUrl)
                      popupWebView?.evaluateJavascript(
                        buildInjectedScript(
                          blockSubsequentPopups = blockPopups,
                          enableAutoScroll = autoScrollEnabled,
                          source = activeSource,
                          rawVideoUrlToPaste = cleanRawYoutubeUrl,
                          forceRepaste = true,
                        ),
                        null,
                      )
                      showSourceSwitcher = false
                    },
                    modifier = Modifier.testTag("popup_repaste_link_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.ContentPaste,
                      contentDescription = null,
                      tint = YouTubeRed,
                      modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Copy & Paste Link", color = YouTubeRed, fontWeight = FontWeight.SemiBold)
                  }
                }
              }
            }
          }
        }

        if (loadProgress in 1..99) {
          LinearProgressIndicator(
            progress = { loadProgress / 100f },
            color = YouTubeRed,
            trackColor = Color.Transparent,
            modifier = Modifier.fillMaxWidth().height(2.5.dp),
          )
        } else {
          HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        }

        // Embedded sosyoutube.com / SaveFrom / Custom converter WebView (deferred by 1 frame so Dialog opens instantaneously)
        Box(
          modifier = Modifier.fillMaxWidth().weight(1f),
          contentAlignment = Alignment.Center,
        ) {
          if (!isWebViewReady) {
            CircularProgressIndicator(color = YouTubeRed)
          } else {
            AndroidView(
              factory = { ctx ->
                val created = popupWebView ?: createPopupWebView(ctx).also { popupWebView = it }
                FrameLayout(ctx).apply {
                  if (created.parent != null) {
                    (created.parent as ViewGroup).removeView(created)
                  }
                  addView(created)
                }
              },
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
      }
    }
    }
  }

  if (showAddCustomSourceDialog) {
    AddCustomDownloadSourceDialog(
      onDismiss = { showAddCustomSourceDialog = false },
      onConfirmAdd = { name, url, mode, makeDefault ->
        val created = onAddCustomSource(name, url, mode, makeDefault)
        showAddCustomSourceDialog = false
        if (created != null) {
          switchDownloadSource(created, makePermanentDefault = makeDefault)
        }
      },
    )
  }
}

@Composable
fun AddCustomDownloadSourceDialog(
  onDismiss: () -> Unit,
  onConfirmAdd: (name: String, url: String, mode: DownloadSourceMode, makeDefault: Boolean) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var url by remember { mutableStateOf("") }
  var selectedMode by remember { mutableStateOf(DownloadSourceMode.AUTO_PASTE_TEXTBOX) }
  var makeDefault by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = "Add Custom Download Source",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
      )
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Source Name (e.g. Y2Mate, Cobalt)") },
          singleLine = true,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth().testTag("custom_source_name_input"),
        )

        OutlinedTextField(
          value = url,
          onValueChange = {
            url = it
            if (it.contains("{url}") || it.contains("{id}")) {
              selectedMode = DownloadSourceMode.URL_TEMPLATE
            }
          },
          label = { Text("Website URL (e.g. https://en1.savefrom.net/)") },
          singleLine = true,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth().testTag("custom_source_url_input"),
        )

        Text(
          text = "How this site receives the YouTube link:",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(
            DownloadSourceMode.AUTO_PASTE_TEXTBOX to
              "Copy & Auto-Paste into Text Box (like SaveFrom)",
            DownloadSourceMode.URL_TEMPLATE to
              "URL Template (use {url} or {id} in URL)",
          ).forEach { (mode, desc) ->
            val selected = selectedMode == mode
            Surface(
              onClick = { selectedMode = mode },
              shape = RoundedCornerShape(10.dp),
              color =
                if (selected) YouTubeRed.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
              border =
                BorderStroke(
                  1.dp,
                  if (selected) YouTubeRed else Color.Transparent,
                ),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = Icons.Rounded.CheckCircle,
                  contentDescription = null,
                  tint = if (selected) YouTubeRed else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = desc,
                  style = MaterialTheme.typography.bodySmall,
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                )
              }
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "Set as permanent default source",
            style = MaterialTheme.typography.bodyMedium,
          )
          Switch(
            checked = makeDefault,
            onCheckedChange = { makeDefault = it },
            colors =
              SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = YouTubeRed,
              ),
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (name.isNotBlank() && url.isNotBlank()) {
            onConfirmAdd(name.trim(), url.trim(), selectedMode, makeDefault)
          }
        },
        enabled = name.isNotBlank() && url.isNotBlank(),
        colors = ButtonDefaults.buttonColors(containerColor = YouTubeRed),
        modifier = Modifier.testTag("confirm_add_custom_source_button"),
      ) {
        Text("Add Source", color = Color.White, fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    },
  )
}
