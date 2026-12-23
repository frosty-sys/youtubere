package com.frostysys.youtube.re.viewmodel

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.frostysys.youtube.re.download.YouTubeDownloader
import com.frostysys.youtube.re.model.AppSettingsState
import com.frostysys.youtube.re.model.DownloadTaskState
import com.frostysys.youtube.re.model.FloatingOverlaySource
import com.frostysys.youtube.re.model.PendingWebDownload
import com.frostysys.youtube.re.model.PlaybackState
import com.frostysys.youtube.re.model.QueuedDownloadTask
import com.frostysys.youtube.re.model.SavedDownloadItem
import com.frostysys.youtube.re.model.UpdateCheckState
import com.frostysys.youtube.re.model.VideoMetadata
import com.frostysys.youtube.re.model.WebUiState
import com.frostysys.youtube.re.model.YouTubeThemeMode
import com.frostysys.youtube.re.network.NetworkMonitor
import com.frostysys.youtube.re.playback.BackgroundMediaController
import com.frostysys.youtube.re.playback.FloatingOverlayService
import com.frostysys.youtube.re.playback.OverlayPermissionHelper
import com.frostysys.youtube.re.settings.AppSettingsRepository
import com.frostysys.youtube.re.update.AppUpdateManager
import com.frostysys.youtube.re.webview.SharedWebViewHost
import com.frostysys.youtube.re.webview.YouTubeOptimizationScripts
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainViewModel(application: Application) :
  AndroidViewModel(application), BackgroundMediaController.TransportHandler {

  val networkMonitor = NetworkMonitor(application)
  val downloader = YouTubeDownloader(application)
  val settingsRepo = AppSettingsRepository(application)
  val updateManager = AppUpdateManager(application)

  private val activityManager =
    application.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

  private val _uiState =
    MutableStateFlow(
      WebUiState(
        isOffline = !networkMonitor.refresh(),
        isLowRamDevice = activityManager.isLowRamDevice,
      )
    )
  val uiState: StateFlow<WebUiState> = _uiState.asStateFlow()

  val settings: StateFlow<AppSettingsState> = settingsRepo.settings
  val updateState: StateFlow<UpdateCheckState> = updateManager.updateState
  val downloadState: StateFlow<DownloadTaskState> = downloader.downloadState
  val downloadQueue: StateFlow<List<QueuedDownloadTask>> = downloader.downloadQueue
  val savedDownloads: StateFlow<List<SavedDownloadItem>> = downloader.savedDownloads

  private val _playbackState = MutableStateFlow(PlaybackState())
  val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

  private val _floatingOverlaySource = MutableStateFlow<FloatingOverlaySource?>(null)
  val floatingOverlaySource: StateFlow<FloatingOverlaySource?> =
    _floatingOverlaySource.asStateFlow()

  private val _pendingExpandLocalUri = MutableStateFlow<String?>(null)
  val pendingExpandLocalUri: StateFlow<String?> = _pendingExpandLocalUri.asStateFlow()

  private val _pendingEnterFullscreen = MutableStateFlow(false)
  val pendingEnterFullscreen: StateFlow<Boolean> = _pendingEnterFullscreen.asStateFlow()

  private var webViewRef: WeakReference<WebView>? = null

  private var pendingDefaultFileName: String? = null
  private var pendingDefaultWebDownload: PendingWebDownload? = null
  private var pendingDefaultBlobData: String? = null

  private var pendingSafFileName: String? = null
  private var pendingSafWebDownload: PendingWebDownload? = null
  private var pendingSafBlobData: String? = null

  private var pendingWatchVideoId: String = ""
  private var pendingWatchUrl: String = ""
  private var pendingWatchDeadlineMs: Long = 0L
  private var pendingExternalUrl: String? = null

  init {
    BackgroundMediaController.transportHandler = this
    networkMonitor.start()
    viewModelScope.launch {
      networkMonitor.isOnline.collect { online ->
        _uiState.update { state ->
          if (!online) {
            state.copy(isOffline = true, isPageLoading = false)
          } else {
            state.copy(isOffline = false)
          }
        }
      }
    }

    if (settings.value.setupWizardCompleted) {
      updateManager.checkForUpdates(settings.value, isPostSetupWizardCheck = false)
    }
  }

  override fun onCleared() {
    super.onCleared()
    if (BackgroundMediaController.transportHandler === this) {
      BackgroundMediaController.transportHandler = null
    }
    networkMonitor.stop()
  }

  fun bindWebView(webView: WebView?) {
    webViewRef = webView?.let { WeakReference(it) }
  }

  fun requestExpandLocalItem(uriString: String) {
    _pendingExpandLocalUri.value = uriString
  }

  fun consumePendingExpandLocalItem(): SavedDownloadItem? {
    val uri = _pendingExpandLocalUri.value ?: return null
    _pendingExpandLocalUri.value = null
    return savedDownloads.value.firstOrNull { it.uriString == uri }
  }

  fun requestEnterFullscreen() {
    _pendingEnterFullscreen.value = true
  }

  fun consumePendingEnterFullscreen() {
    _pendingEnterFullscreen.value = false
  }

  fun completeSetupWizard() {
    settingsRepo.setSetupWizardCompleted(true)
    settingsRepo.refreshGoogleSignInStatus()
    updateManager.checkForUpdates(settingsRepo.settings.value, isPostSetupWizardCheck = true)
  }

  fun onGoogleLoginSuccess(webView: WebView?) {
    settingsRepo.markGoogleSignedIn(true)
    webView?.post {
      webView.loadUrl("https://m.youtube.com/")
    }
  }

  fun setAutoScrollEnabled(enabled: Boolean) {
    settingsRepo.setAutoScrollEnabled(enabled)
    downloader.setAutoScrollEnabled(enabled)
  }

  fun setDefaultFormat(format: String) {
    settingsRepo.setDefaultFormat(format)
    downloader.setDefaultFormat(format)
  }

  fun setCustomFullscreenPlayerEnabled(enabled: Boolean) {
    settingsRepo.setCustomFullscreenPlayerEnabled(enabled)
  }

  fun setOverlayCustomControlsEnabled(enabled: Boolean) {
    settingsRepo.setOverlayCustomControlsEnabled(enabled)
  }

  fun setOverlayShowNextPrev(enabled: Boolean) {
    settingsRepo.setOverlayShowNextPrev(enabled)
  }

  fun setOverlayDefaultVideoSizePercent(percent: Int) {
    settingsRepo.setOverlayDefaultVideoSizePercent(percent)
  }

  fun setOverlayDefaultShortsSizePercent(percent: Int) {
    settingsRepo.setOverlayDefaultShortsSizePercent(percent)
  }

  fun setYouTubeThemeMode(mode: YouTubeThemeMode) {
    settingsRepo.setYouTubeThemeMode(mode)
  }

  fun setMediaNotificationEnabled(enabled: Boolean) {
    settingsRepo.setMediaNotificationEnabled(enabled)
    syncMediaNotification()
  }

  fun setNotifShowThumbnail(enabled: Boolean) {
    settingsRepo.setNotifShowThumbnail(enabled)
    syncMediaNotification()
  }

  fun setNotifShowTimeLeft(enabled: Boolean) {
    settingsRepo.setNotifShowTimeLeft(enabled)
    syncMediaNotification()
  }

  fun setNotifShowNextPrev(enabled: Boolean) {
    settingsRepo.setNotifShowNextPrev(enabled)
    syncMediaNotification()
  }

  fun launchSystemOverlayForActiveMedia(): Boolean {
    val app = getApplication<Application>()
    if (!OverlayPermissionHelper.canDrawOverlays(app)) return false

    val pb = _playbackState.value
    val ui = _uiState.value
    val localOverlay = _floatingOverlaySource.value as? FloatingOverlaySource.LocalMedia
    val localItem = localOverlay?.item ?: pb.localItem
    if (pb.isLocalMedia && localItem != null) {
      _floatingOverlaySource.value = null
      FloatingOverlayService.startLocalOverlay(
        context = app,
        item = localItem,
        startPositionMs = localOverlay?.startPositionMs ?: (pb.currentPositionSec * 1000),
        defaultVideoSizePercent = settings.value.overlayDefaultVideoSizePercent,
        defaultShortsSizePercent = settings.value.overlayDefaultShortsSizePercent,
      )
      return true
    }

    val vid = pb.videoId.ifBlank { ui.currentVideoId }
    if (vid.isBlank()) return false

    _floatingOverlaySource.value = null
    val shouldAutoResume = pb.isPlaying || (ui.isWatchPage && pb.durationSec == 0)
    FloatingOverlayService.startWebOverlay(
      context = app,
      videoId = vid,
      title = pb.title.ifBlank { ui.videoMetadata.title },
      watchUrl = pb.watchUrl.ifBlank { ui.currentUrl },
      isShorts = pb.isShorts || ui.videoMetadata.isShorts,
      videoWidth = if (pb.videoWidth > 0) pb.videoWidth else ui.videoMetadata.videoWidth,
      videoHeight = if (pb.videoHeight > 0) pb.videoHeight else ui.videoMetadata.videoHeight,
      forceYoutDash = settings.value.forceYoutDashOverlayLink,
      autoResume = shouldAutoResume,
      useCustomControls = settings.value.overlayCustomControlsEnabled,
      showNextPrev = settings.value.overlayShowNextPrev,
      defaultVideoSizePercent = settings.value.overlayDefaultVideoSizePercent,
      defaultShortsSizePercent = settings.value.overlayDefaultShortsSizePercent,
    )
    return true
  }

  fun openWebVideoInOverlay() {
    val app = getApplication<Application>()
    val pb = _playbackState.value
    val ui = _uiState.value
    val vid = pb.videoId.ifBlank { ui.currentVideoId }
    if (vid.isBlank()) return

    if (OverlayPermissionHelper.canDrawOverlays(app)) {
      syncMediaNotification()
      launchSystemOverlayForActiveMedia()
      return
    }

    _floatingOverlaySource.value =
      FloatingOverlaySource.WebVideo(
        videoId = vid,
        title = pb.title.ifBlank { ui.videoMetadata.title },
        watchUrl = pb.watchUrl.ifBlank { ui.currentUrl },
        isShorts = pb.isShorts || ui.videoMetadata.isShorts,
        videoWidth = if (pb.videoWidth > 0) pb.videoWidth else ui.videoMetadata.videoWidth,
        videoHeight = if (pb.videoHeight > 0) pb.videoHeight else ui.videoMetadata.videoHeight,
        streamUrl = pb.streamUrl.ifBlank { ui.videoMetadata.streamUrl },
        currentPositionSec = pb.currentPositionSec,
        durationSec = pb.durationSec,
        forceYoutDash = settings.value.forceYoutDashOverlayLink,
      )
  }

  fun seekBySeconds(deltaSec: Int) {
    val targetWv = webViewRef?.get() ?: SharedWebViewHost.getWebViewOrNull()
    targetWv?.post {
      targetWv.evaluateJavascript(
        "if (window.__ytLiteSeekBy) window.__ytLiteSeekBy($deltaSec);",
        null,
      )
    }
  }

  fun setWebVideoSpeed(speed: Float) {
    val targetWv = webViewRef?.get() ?: SharedWebViewHost.getWebViewOrNull()
    targetWv?.post {
      targetWv.evaluateJavascript(
        "if (window.__ytLiteSetSpeed) window.__ytLiteSetSpeed($speed);",
        null,
      )
    }
  }

  fun openLocalItemInOverlay(item: SavedDownloadItem, startPositionMs: Int = 0) {
    val app = getApplication<Application>()
    _playbackState.value =
      PlaybackState(
        isPlaying = true,
        title = item.name,
        author = "Downloaded Video",
        isLocalMedia = true,
        localItem = item,
      )
    syncMediaNotification()
    if (OverlayPermissionHelper.canDrawOverlays(app)) {
      _floatingOverlaySource.value = null
      FloatingOverlayService.startLocalOverlay(
        context = app,
        item = item,
        startPositionMs = startPositionMs,
        defaultVideoSizePercent = settings.value.overlayDefaultVideoSizePercent,
        defaultShortsSizePercent = settings.value.overlayDefaultShortsSizePercent,
      )
      return
    }
    _floatingOverlaySource.value =
      FloatingOverlaySource.LocalMedia(
        item = item,
        startPositionMs = startPositionMs,
      )
  }

  /**
   * Dismisses the visual floating video overlay while keeping audio playing in the background
   * and keeping the notification bar transport controls active.
   */
  fun dismissOverlayKeepAudio() {
    _floatingOverlaySource.value = null
    val targetWv = webViewRef?.get() ?: SharedWebViewHost.getWebViewOrNull()
    targetWv?.post {
      targetWv.evaluateJavascript(
        "if (window.__ytLitePlayVideo) window.__ytLitePlayVideo();",
        null,
      )
    }
    syncMediaNotification()
  }

  fun stopOverlayAndAudio() {
    _floatingOverlaySource.value = null
    FloatingOverlayService.stopAll(getApplication())
    val targetWv = webViewRef?.get() ?: SharedWebViewHost.getWebViewOrNull()
    targetWv?.post {
      targetWv.evaluateJavascript(
        "if (window.__ytLitePauseVideo) window.__ytLitePauseVideo();",
        null,
      )
    }
    _playbackState.update { it.copy(isPlaying = false, isLocalMedia = false, localItem = null) }
    BackgroundMediaController.cancelNotification(getApplication())
  }

  fun consumeInitialUrl(): String {
    val ext = pendingExternalUrl
    pendingExternalUrl = null
    return ext ?: "https://m.youtube.com/"
  }

  fun openExternalYoutubeUrl(rawUrl: String) {
    val normalized =
      YouTubeOptimizationScripts.normalizeExternalYoutubeUrl(rawUrl)
        ?: return
    // Clear any floating overlay so the clicked external link opens directly in the app
    _floatingOverlaySource.value = null
    FloatingOverlayService.hideOverlayForAppReturn(getApplication())
    val videoId = YouTubeOptimizationScripts.extractVideoId(normalized)
    if (videoId.isNotEmpty()) {
      pendingWatchVideoId = videoId
      pendingWatchUrl = normalized
      pendingWatchDeadlineMs = SystemClock.elapsedRealtime() + 4500L
    }
    pendingExternalUrl = normalized
    val wv = webViewRef?.get() ?: SharedWebViewHost.getWebViewOrNull()
    if (wv != null) {
      pendingExternalUrl = null
      onPageStarted(normalized)
      wv.post { wv.loadUrl(normalized) }
    }
  }

  fun clearOverlayOnReturnToApp() {
    if (_floatingOverlaySource.value != null) {
      _floatingOverlaySource.value = null
    }
  }

  fun onHomeButtonPressed(): Boolean {
    if (!settings.value.backgroundOverlayEnabled) return false
    val ui = _uiState.value
    val pb = _playbackState.value
    if (ui.isWatchPage || pb.isPlaying || pb.isLocalMedia || _floatingOverlaySource.value != null) {
      syncMediaNotification()
      return true
    }
    return false
  }

  override fun onNotificationPlayPause() {
    if (FloatingOverlayService.handleTransportPlayPause()) return
    val targetWv = webViewRef?.get() ?: SharedWebViewHost.getWebViewOrNull()
    targetWv?.post {
      targetWv.evaluateJavascript(
        "if (window.__ytLiteTogglePlayPause) window.__ytLiteTogglePlayPause();",
      ) { raw ->
        val obj = FloatingOverlayService.decodeJsJsonObject(raw)
        val nowPlaying = obj?.optBoolean("isPlaying", !_playbackState.value.isPlaying)
          ?: !_playbackState.value.isPlaying
        _playbackState.update { it.copy(isPlaying = nowPlaying) }
        syncMediaNotification()
      }
    }
  }

  override fun onNotificationNext() {
    if (FloatingOverlayService.handleTransportNext()) return
    val targetWv = webViewRef?.get() ?: SharedWebViewHost.getWebViewOrNull()
    targetWv?.post {
      targetWv.evaluateJavascript(
        "if (window.__ytLiteNextVideo) window.__ytLiteNextVideo();",
        null,
      )
    }
  }

  override fun onNotificationPrev() {
    if (FloatingOverlayService.handleTransportPrev()) return
    val targetWv = webViewRef?.get() ?: SharedWebViewHost.getWebViewOrNull()
    targetWv?.post {
      targetWv.evaluateJavascript(
        "if (window.__ytLitePrevVideo) window.__ytLitePrevVideo();",
        null,
      )
    }
  }

  override fun onNotificationStop() {
    if (FloatingOverlayService.handleTransportStop()) {
      _playbackState.update { it.copy(isPlaying = false, isLocalMedia = false, localItem = null) }
      return
    }
    stopOverlayAndAudio()
  }

  private fun syncMediaNotification() {
    BackgroundMediaController.updateNotification(
      context = getApplication(),
      playback = _playbackState.value,
      settings = settings.value,
    )
  }

  fun onUserBackNavigation() {
    pendingWatchVideoId = ""
    pendingWatchUrl = ""
    pendingWatchDeadlineMs = 0L
  }

  fun onWebProgressChanged(progress: Int) {
    _uiState.update { state ->
      val clamped = progress.coerceIn(0, 100)
      val doneInitial = if (clamped >= 90 && !state.isOffline) false else state.isInitialLoading
      state.copy(
        loadProgress = clamped,
        isPageLoading = clamped < 100,
        isInitialLoading = doneInitial,
      )
    }
  }

  fun onPageStarted(url: String) {
    val videoId = YouTubeOptimizationScripts.extractVideoId(url)
    val now = SystemClock.elapsedRealtime()
    if (videoId.isNotEmpty()) {
      pendingWatchVideoId = videoId
      pendingWatchUrl = url
      pendingWatchDeadlineMs = now + 4500L
    }
    val effectiveVideoId =
      if (videoId.isNotEmpty()) {
        videoId
      } else if (now < pendingWatchDeadlineMs && pendingWatchVideoId.isNotEmpty()) {
        pendingWatchVideoId
      } else {
        ""
      }
    val effectiveUrl =
      if (videoId.isNotEmpty() || effectiveVideoId.isEmpty()) {
        url
      } else {
        pendingWatchUrl.ifBlank { url }
      }

    _uiState.update { state ->
      state.copy(
        currentUrl = effectiveUrl,
        isPageLoading = true,
        isWatchPage = effectiveVideoId.isNotEmpty(),
        currentVideoId = effectiveVideoId,
      )
    }
  }

  fun onUrlVisited(url: String, canGoBack: Boolean) {
    val videoId = YouTubeOptimizationScripts.extractVideoId(url)
    val now = SystemClock.elapsedRealtime()
    if (videoId.isNotEmpty()) {
      pendingWatchVideoId = videoId
      pendingWatchUrl = url
      pendingWatchDeadlineMs = now + 3000L
    }
    val effectiveVideoId =
      if (videoId.isNotEmpty()) {
        videoId
      } else if (now < pendingWatchDeadlineMs && pendingWatchVideoId.isNotEmpty()) {
        pendingWatchVideoId
      } else {
        ""
      }
    val effectiveUrl =
      if (videoId.isNotEmpty() || effectiveVideoId.isEmpty()) {
        url
      } else {
        pendingWatchUrl.ifBlank { url }
      }

    _uiState.update { state ->
      state.copy(
        currentUrl = effectiveUrl,
        canGoBack = canGoBack,
        isWatchPage = effectiveVideoId.isNotEmpty(),
        currentVideoId = effectiveVideoId,
      )
    }
  }

  fun onPageFinished(url: String, canGoBack: Boolean) {
    val videoId = YouTubeOptimizationScripts.extractVideoId(url)
    val now = SystemClock.elapsedRealtime()
    if (videoId.isNotEmpty() && videoId == pendingWatchVideoId) {
      pendingWatchDeadlineMs = 0L
    }
    val isPendingWatchInFlight =
      videoId.isEmpty() && now < pendingWatchDeadlineMs && pendingWatchVideoId.isNotEmpty()

    val effectiveVideoId =
      if (videoId.isNotEmpty()) {
        videoId
      } else if (isPendingWatchInFlight) {
        pendingWatchVideoId
      } else {
        pendingWatchVideoId = ""
        ""
      }
    val effectiveUrl =
      if (videoId.isNotEmpty() || effectiveVideoId.isEmpty()) {
        url
      } else {
        pendingWatchUrl.ifBlank { url }
      }

    _uiState.update { state ->
      state.copy(
        currentUrl = effectiveUrl,
        canGoBack = canGoBack,
        isPageLoading = isPendingWatchInFlight,
        isInitialLoading = if (state.isOffline) state.isInitialLoading else false,
        loadProgress = if (isPendingWatchInFlight) state.loadProgress else 100,
        isWatchPage = effectiveVideoId.isNotEmpty(),
        currentVideoId = effectiveVideoId,
      )
    }
  }

  fun onReceivedMainFrameError() {
    val online = networkMonitor.refresh()
    pendingWatchVideoId = ""
    pendingWatchDeadlineMs = 0L
    _uiState.update { state ->
      state.copy(
        isOffline = !online,
        isPageLoading = false,
        isInitialLoading = false,
      )
    }
  }

  fun onPageMetadataJson(jsonStr: String) {
    runCatching {
      val obj = JSONObject(jsonStr)
      val url = obj.optString("url", _uiState.value.currentUrl)
      val rawVideoId =
        obj.optString("videoId", "").ifBlank { YouTubeOptimizationScripts.extractVideoId(url) }
      val now = SystemClock.elapsedRealtime()

      if (rawVideoId.isEmpty() && now < pendingWatchDeadlineMs && pendingWatchVideoId.isNotEmpty()) {
        return
      }

      if (rawVideoId.isNotEmpty() && rawVideoId == pendingWatchVideoId) {
        pendingWatchDeadlineMs = 0L
      }

      val title = obj.optString("title", "YouTube Video").ifBlank { "YouTube Video" }
      val author = obj.optString("author", "")
      val isShorts =
        obj.optBoolean("isShorts", YouTubeOptimizationScripts.isShortsUrl(url))
      val videoWidth = obj.optInt("videoWidth", if (isShorts) 9 else 16).coerceAtLeast(1)
      val videoHeight = obj.optInt("videoHeight", if (isShorts) 16 else 9).coerceAtLeast(1)
      val streamUrl = obj.optString("streamUrl", "")
      val isPlaying = obj.optBoolean("isPlaying", false)
      val currentSec = obj.optInt("currentSec", 0).coerceAtLeast(0)
      val durationSec = obj.optInt("durationSec", 0).coerceAtLeast(0)

      val nextMeta =
        VideoMetadata(
          videoId = rawVideoId,
          title = title,
          author = author,
          watchUrl = url,
          isShorts = isShorts,
          videoWidth = videoWidth,
          videoHeight = videoHeight,
          streamUrl = streamUrl,
        )
      val currentUi = _uiState.value
      val nextIsWatch = rawVideoId.isNotEmpty()
      if (
        currentUi.currentUrl != url ||
          currentUi.isWatchPage != nextIsWatch ||
          currentUi.currentVideoId != rawVideoId ||
          currentUi.videoMetadata != nextMeta
      ) {
        _uiState.update { state ->
          state.copy(
            currentUrl = url,
            isWatchPage = nextIsWatch,
            currentVideoId = rawVideoId,
            videoMetadata = nextMeta,
          )
        }
      }

      if (rawVideoId.isNotEmpty()) {
        _playbackState.value =
          PlaybackState(
            isPlaying = isPlaying,
            videoId = rawVideoId,
            title = title,
            author = author,
            watchUrl = url,
            isShorts = isShorts,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            streamUrl = streamUrl,
            currentPositionSec = currentSec,
            durationSec = durationSec,
            isLocalMedia = false,
            localItem = null,
          )
        if (!FloatingOverlayService.isOverlayRunning.value) {
          syncMediaNotification()
        }
      } else if (!_playbackState.value.isLocalMedia && !FloatingOverlayService.isOverlayRunning.value) {
        _playbackState.value = PlaybackState()
        BackgroundMediaController.cancelNotification(getApplication())
      }
    }
  }

  fun setFullscreenVideo(fullscreen: Boolean) {
    _uiState.update { it.copy(isFullscreenVideo = fullscreen) }
  }

  fun retryConnection(webView: WebView?) {
    val online = networkMonitor.refresh()
    if (!online) {
      _uiState.update { it.copy(isOffline = true) }
      return
    }
    _uiState.update { state ->
      state.copy(
        isOffline = false,
        isInitialLoading = true,
        loadProgress = 12,
        isPageLoading = true,
      )
    }
    webView?.let { wv ->
      val target = _uiState.value.currentUrl.ifBlank { "https://m.youtube.com/" }
      if (wv.url.isNullOrBlank()) {
        wv.loadUrl(target)
      } else {
        wv.reload()
      }
    }
  }

  fun handleTrimMemory(level: Int, webView: WebView?) {
    if (FloatingOverlayService.isOverlayRunning.value) return
    if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
      webView?.clearCache(false)
    }
  }

  fun setPendingDefaultDownload(
    pending: PendingWebDownload,
    chosenFileName: String,
    blobData: String?,
  ) {
    pendingDefaultWebDownload = pending
    pendingDefaultFileName = chosenFileName
    pendingDefaultBlobData = blobData
  }

  fun runPendingDefaultDownload() {
    val pending = pendingDefaultWebDownload ?: return
    val name = pendingDefaultFileName ?: pending.suggestedFileName
    val blob = pendingDefaultBlobData
    pendingDefaultWebDownload = null
    pendingDefaultFileName = null
    pendingDefaultBlobData = null
    startWebDownload(pending, name, null, blob)
  }

  fun prepareSafDownload(
    pending: PendingWebDownload,
    chosenFileName: String,
    blobData: String?,
  ) {
    pendingSafWebDownload = pending
    pendingSafFileName = chosenFileName
    pendingSafBlobData = blobData
  }

  fun completeSafDownload(destinationUri: Uri) {
    val pending = pendingSafWebDownload ?: return
    val name = pendingSafFileName ?: pending.suggestedFileName
    val blob = pendingSafBlobData
    pendingSafWebDownload = null
    pendingSafFileName = null
    pendingSafBlobData = null
    startWebDownload(pending, name, destinationUri, blob)
  }

  fun startWebDownload(
    pending: PendingWebDownload,
    chosenFileName: String,
    customSafUri: Uri? = null,
    blobDataUriOrBase64: String? = null,
  ) {
    downloader.enqueueDownload(
      pending = pending,
      chosenFileName = chosenFileName,
      customSafUri = customSafUri,
      blobDataUriOrBase64 = blobDataUriOrBase64,
    )
  }
}
