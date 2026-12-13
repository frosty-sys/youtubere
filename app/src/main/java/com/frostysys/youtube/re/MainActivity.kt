package com.frostysys.youtube.re

import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.frostysys.youtube.re.playback.FloatingOverlayService
import com.frostysys.youtube.re.playback.OverlayPermissionHelper
import com.frostysys.youtube.re.ui.YouTubeApp
import com.frostysys.youtube.re.ui.theme.YouTubeLiteTheme
import com.frostysys.youtube.re.viewmodel.MainViewModel
import com.frostysys.youtube.re.webview.SharedWebViewHost
import java.lang.ref.WeakReference

class MainActivity : ComponentActivity() {

  private val viewModel: MainViewModel by viewModels()
  private var webViewRef: WeakReference<WebView>? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleIncomingIntent(intent)

    setContent {
      YouTubeLiteTheme {
        YouTubeApp(
          viewModel = viewModel,
          onBindWebView = { wv -> webViewRef = wv?.let { WeakReference(it) } },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  private fun handleIncomingIntent(incomingIntent: Intent?) {
    if (incomingIntent == null) return
    if (incomingIntent.getBooleanExtra(FloatingOverlayService.EXTRA_ENTER_FULLSCREEN, false)) {
      incomingIntent.removeExtra(FloatingOverlayService.EXTRA_ENTER_FULLSCREEN)
      viewModel.requestEnterFullscreen()
    }
    val expandLocalUri = incomingIntent.getStringExtra(FloatingOverlayService.EXTRA_EXPAND_LOCAL_URI)
    if (!expandLocalUri.isNullOrBlank()) {
      viewModel.requestExpandLocalItem(expandLocalUri)
      incomingIntent.removeExtra(FloatingOverlayService.EXTRA_EXPAND_LOCAL_URI)
      return
    }
    val action = incomingIntent.action
    val rawUrl =
      when (action) {
        Intent.ACTION_VIEW -> incomingIntent.dataString
        Intent.ACTION_SEND -> incomingIntent.getStringExtra(Intent.EXTRA_TEXT)
        else -> null
      }
    if (!rawUrl.isNullOrBlank()) {
      viewModel.openExternalYoutubeUrl(rawUrl)
    }
  }

  override fun onUserLeaveHint() {
    super.onUserLeaveHint()
    val shouldLaunchOverlay = viewModel.onHomeButtonPressed()
    if (shouldLaunchOverlay) {
      val pb = viewModel.playbackState.value
      val shouldAutoResume = pb.isPlaying || (viewModel.uiState.value.isWatchPage && pb.durationSec == 0)
      if (shouldAutoResume) {
        (webViewRef?.get() ?: SharedWebViewHost.getWebViewOrNull())?.evaluateJavascript(
          "if (window.__ytLiteProtectOverlayPlayback) window.__ytLiteProtectOverlayPlayback(3500);",
          null,
        )
      }
      if (OverlayPermissionHelper.canDrawOverlays(this)) {
        viewModel.launchSystemOverlayForActiveMedia()
      }
    }
  }

  override fun onResume() {
    super.onResume()
    // Ensure the floating overlay never lingers when returning to the app
    FloatingOverlayService.hideOverlayForAppReturn(this)
    SharedWebViewHost.reattachToMainContainerIfAvailable(this)
    viewModel.clearOverlayOnReturnToApp()
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    viewModel.handleTrimMemory(level, webViewRef?.get())
  }
}
