package com.frostysys.youtube.re.webview

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.frostysys.youtube.re.model.YouTubeThemeMode

private const val YOUTUBE_MOBILE_URL = "https://m.youtube.com/"

/**
 * Custom WebView that keeps audio/media active in the background when the user presses Home
 * or switches to audio-only background play, controlled via the floating overlay or notification bar.
 */
class BackgroundPlayWebView(context: Context) : WebView(context) {
  var keepBackgroundAudioAlive: Boolean = true

  override fun onWindowVisibilityChanged(visibility: Int) {
    if (keepBackgroundAudioAlive && (visibility == View.GONE || visibility == View.INVISIBLE)) {
      super.onWindowVisibilityChanged(View.VISIBLE)
    } else {
      super.onWindowVisibilityChanged(visibility)
    }
  }

  override fun dispatchWindowVisibilityChanged(visibility: Int) {
    if (keepBackgroundAudioAlive && (visibility == View.GONE || visibility == View.INVISIBLE)) {
      super.dispatchWindowVisibilityChanged(View.VISIBLE)
    } else {
      super.dispatchWindowVisibilityChanged(visibility)
    }
  }

  override fun onVisibilityChanged(changedView: View, visibility: Int) {
    if (keepBackgroundAudioAlive && (visibility == View.GONE || visibility == View.INVISIBLE)) {
      super.onVisibilityChanged(changedView, View.VISIBLE)
    } else {
      super.onVisibilityChanged(changedView, visibility)
    }
  }

  override fun onVisibilityAggregated(isVisible: Boolean) {
    if (keepBackgroundAudioAlive && !isVisible) {
      super.onVisibilityAggregated(true)
    } else {
      super.onVisibilityAggregated(isVisible)
    }
  }

  override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
    if (keepBackgroundAudioAlive && SharedWebViewHost.isHostedInOverlay) {
      super.onWindowFocusChanged(true)
    } else {
      super.onWindowFocusChanged(hasWindowFocus)
    }
  }
}

class YouTubeJsBridge(
  private val onMetadata: (String) -> Unit,
  private val onNavigateUrl: (String) -> Unit,
  private val onOverlayFullscreenRequested: () -> Unit = {},
) {
  @JavascriptInterface
  fun onPageMetadata(jsonPayload: String) {
    onMetadata(jsonPayload)
  }

  @JavascriptInterface
  fun navigateToUrl(targetUrl: String) {
    onNavigateUrl(targetUrl)
  }

  @JavascriptInterface
  fun onOverlayFullscreenRequested() {
    onOverlayFullscreenRequested.invoke()
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeWebViewContainer(
  modifier: Modifier = Modifier,
  initialUrl: String = YOUTUBE_MOBILE_URL,
  keepBackgroundAudioAlive: Boolean = true,
  youtubeThemeMode: YouTubeThemeMode = YouTubeThemeMode.SYSTEM_AUTO,
  systemIsDark: Boolean = false,
  onWebViewReady: (WebView) -> Unit,
  onProgressChanged: (Int) -> Unit,
  onPageStarted: (String) -> Unit,
  onUrlVisited: (String, Boolean) -> Unit,
  onPageFinished: (String, Boolean) -> Unit,
  onMainFrameError: () -> Unit,
  onMetadataJson: (String) -> Unit,
  onFullscreenToggle: (View?, WebChromeClient.CustomViewCallback?) -> Unit,
) {
  val context = LocalContext.current

  val currentOnProgress by rememberUpdatedState(onProgressChanged)
  val currentOnPageStarted by rememberUpdatedState(onPageStarted)
  val currentOnUrlVisited by rememberUpdatedState(onUrlVisited)
  val currentOnPageFinished by rememberUpdatedState(onPageFinished)
  val currentOnMainFrameError by rememberUpdatedState(onMainFrameError)
  val currentOnMetadataJson by rememberUpdatedState(onMetadataJson)
  val currentOnFullscreenToggle by rememberUpdatedState(onFullscreenToggle)

  val callbacks = remember {
    object : SharedWebViewHost.Callbacks {
      override fun onProgressChanged(progress: Int) = currentOnProgress(progress)

      override fun onPageStarted(url: String) = currentOnPageStarted(url)

      override fun onUrlVisited(url: String, canGoBack: Boolean) =
        currentOnUrlVisited(url, canGoBack)

      override fun onPageFinished(url: String, canGoBack: Boolean) =
        currentOnPageFinished(url, canGoBack)

      override fun onMainFrameError() = currentOnMainFrameError()

      override fun onMetadataJson(json: String) = currentOnMetadataJson(json)

      override fun onFullscreenToggle(view: View?, callback: WebChromeClient.CustomViewCallback?) =
        currentOnFullscreenToggle(view, callback)
    }
  }

  val webView = remember {
    SharedWebViewHost.updateCallbacks(callbacks)
    SharedWebViewHost.applyThemeMode(
      mode = youtubeThemeMode,
      systemIsDark = systemIsDark,
      allowReloadWhenNonWatch = false,
    )
    SharedWebViewHost.getOrCreateWebView(context, initialUrl.ifBlank { YOUTUBE_MOBILE_URL })
  }

  DisposableEffect(callbacks) {
    SharedWebViewHost.updateCallbacks(callbacks)
    onDispose {
      // Keep the WebView alive in SharedWebViewHost for seamless floating overlay playback
    }
  }

  LaunchedEffect(keepBackgroundAudioAlive) {
    SharedWebViewHost.setKeepBackgroundAudioAlive(keepBackgroundAudioAlive)
  }

  LaunchedEffect(youtubeThemeMode, systemIsDark) {
    SharedWebViewHost.applyThemeMode(
      mode = youtubeThemeMode,
      systemIsDark = systemIsDark,
      allowReloadWhenNonWatch = true,
    )
  }

  LaunchedEffect(webView) { onWebViewReady(webView) }

  Box(modifier = modifier.fillMaxSize()) {
    AndroidView(
      factory = { ctx ->
        FrameLayout(ctx).apply { SharedWebViewHost.attachToMainContainer(this) }
      },
      update = { container -> SharedWebViewHost.attachToMainContainer(container) },
      modifier = Modifier.fillMaxSize(),
    )
  }
}
