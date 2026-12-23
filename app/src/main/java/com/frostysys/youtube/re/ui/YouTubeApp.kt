package com.frostysys.youtube.re.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.frostysys.youtube.re.model.DownloadTaskState
import com.frostysys.youtube.re.model.FloatingOverlaySource
import com.frostysys.youtube.re.model.PendingWebDownload
import com.frostysys.youtube.re.model.SavedDownloadItem
import com.frostysys.youtube.re.model.SettingsCategory
import com.frostysys.youtube.re.ui.components.BottomLeftDownloadControls
import com.frostysys.youtube.re.ui.components.FloatingVideoOverlay
import com.frostysys.youtube.re.ui.components.FullSettingsDialog
import com.frostysys.youtube.re.ui.components.OfflinePlayerDialog
import com.frostysys.youtube.re.ui.components.SaveFilenameDialog
import com.frostysys.youtube.re.ui.components.SavedDownloadsSheet
import com.frostysys.youtube.re.ui.components.SetupWizardDialog
import com.frostysys.youtube.re.ui.components.SosYouTubePopupDialog
import com.frostysys.youtube.re.ui.components.TopDownloadNotificationBanner
import com.frostysys.youtube.re.ui.components.UpdateAvailableReminderDialog
import com.frostysys.youtube.re.ui.screens.LoadingScreen
import com.frostysys.youtube.re.ui.screens.NoInternetScreen
import com.frostysys.youtube.re.ui.theme.YouTubeRed
import com.frostysys.youtube.re.viewmodel.MainViewModel
import com.frostysys.youtube.re.webview.YouTubeOptimizationScripts
import com.frostysys.youtube.re.webview.YouTubeWebViewContainer
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun YouTubeApp(
  viewModel: MainViewModel,
  onBindWebView: (WebView?) -> Unit,
) {
  val context = LocalContext.current
  val hostView = LocalView.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val updateState by viewModel.updateState.collectAsStateWithLifecycle()
  val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
  val downloadQueue by viewModel.downloadQueue.collectAsStateWithLifecycle()
  val savedDownloads by viewModel.savedDownloads.collectAsStateWithLifecycle()
  val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
  val floatingOverlaySource by viewModel.floatingOverlaySource.collectAsStateWithLifecycle()
  val pendingExpandLocalUri by viewModel.pendingExpandLocalUri.collectAsStateWithLifecycle()
  val pendingEnterFullscreen by viewModel.pendingEnterFullscreen.collectAsStateWithLifecycle()
  val initialUrl = remember { viewModel.consumeInitialUrl() }
  val systemIsDark = isSystemInDarkTheme()

  var webView by remember { mutableStateOf<WebView?>(null) }
  var showSosPopup by remember { mutableStateOf(false) }
  var showSavedDownloadsSheet by remember { mutableStateOf(false) }
  var activeSettingsCategory by remember { mutableStateOf<SettingsCategory?>(null) }
  var forceShowSetupWizard by remember { mutableStateOf(false) }
  var activeOfflineItem by remember { mutableStateOf<SavedDownloadItem?>(null) }

  var pendingWebDownload by remember { mutableStateOf<PendingWebDownload?>(null) }
  var pendingBlobDataUri by remember { mutableStateOf<String?>(null) }

  var fullscreenView by remember { mutableStateOf<View?>(null) }
  var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
  var fullscreenForceLandscape by remember(fullscreenView) {
    mutableStateOf(!(playbackState.isShorts || uiState.videoMetadata.isShorts))
  }

  val safLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
      if (uri != null) {
        viewModel.completeSafDownload(uri)
      }
    }

  val legacyStoragePermLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
      viewModel.runPendingDefaultDownload()
    }

  LaunchedEffect(pendingExpandLocalUri) {
    if (!pendingExpandLocalUri.isNullOrBlank()) {
      viewModel.downloader.refreshSavedDownloads()
      viewModel.consumePendingExpandLocalItem()?.let { item ->
        activeOfflineItem = item
      }
    }
  }

  LaunchedEffect(pendingEnterFullscreen, webView) {
    if (pendingEnterFullscreen && webView != null) {
      viewModel.consumePendingEnterFullscreen()
      delay(260L)
      webView?.evaluateJavascript(
        "if (window.__ytLiteRequestFullscreen) window.__ytLiteRequestFullscreen();",
        null,
      )
    }
  }

  DisposableEffect(fullscreenView, fullscreenForceLandscape, settings.customFullscreenPlayerEnabled) {
    val activity = context as? Activity
    val window = activity?.window
    if (window != null) {
      val controller = WindowCompat.getInsetsController(window, hostView)
      if (fullscreenView != null) {
        activity.requestedOrientation =
          if (fullscreenForceLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
          } else {
            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
          }
        controller.systemBarsBehavior =
          WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        if (settings.customFullscreenPlayerEnabled) {
          webView?.evaluateJavascript(YouTubeOptimizationScripts.CUSTOM_OVERLAY_STRIP_JS, null)
        } else {
          webView?.evaluateJavascript(
            "if (window.__ytLiteClearOverlayStrip) window.__ytLiteClearOverlayStrip();",
            null,
          )
        }
      } else {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        controller.show(WindowInsetsCompat.Type.systemBars())
        webView?.evaluateJavascript(
          "if (window.__ytLiteClearOverlayStrip) window.__ytLiteClearOverlayStrip();",
          null,
        )
      }
    }
    onDispose {}
  }

  BackHandler(
    enabled =
      activeSettingsCategory != null ||
        activeOfflineItem != null ||
        showSavedDownloadsSheet ||
        fullscreenView != null ||
        uiState.canGoBack
  ) {
    when {
      activeSettingsCategory != null -> activeSettingsCategory = null
      activeOfflineItem != null -> activeOfflineItem = null
      showSavedDownloadsSheet -> showSavedDownloadsSheet = false
      fullscreenView != null -> {
        fullscreenCallback?.onCustomViewHidden()
        fullscreenView = null
        fullscreenCallback = null
        viewModel.setFullscreenVideo(false)
      }
      webView?.canGoBack() == true -> {
        viewModel.onUserBackNavigation()
        webView?.goBack()
      }
    }
  }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
  ) {
    val containerModifier =
      if (fullscreenView == null) {
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
      } else {
        Modifier.fillMaxSize()
      }

    YouTubeWebViewContainer(
      modifier = containerModifier,
      initialUrl = initialUrl,
      keepBackgroundAudioAlive =
        settings.mediaNotificationEnabled || settings.backgroundOverlayEnabled,
      youtubeThemeMode = settings.youtubeThemeMode,
      systemIsDark = systemIsDark,
      onWebViewReady = { wv ->
        webView = wv
        viewModel.bindWebView(wv)
        onBindWebView(wv)
      },
      onProgressChanged = viewModel::onWebProgressChanged,
      onPageStarted = viewModel::onPageStarted,
      onUrlVisited = viewModel::onUrlVisited,
      onPageFinished = viewModel::onPageFinished,
      onMainFrameError = viewModel::onReceivedMainFrameError,
      onMetadataJson = viewModel::onPageMetadataJson,
      onFullscreenToggle = { view, callback ->
        if (view != null) {
          fullscreenView = view
          fullscreenCallback = callback
          viewModel.setFullscreenVideo(true)
        } else {
          fullscreenView = null
          fullscreenCallback = null
          viewModel.setFullscreenVideo(false)
        }
      },
    )

    // Fullscreen Web Video: use CustomWebFullscreenOverlay when enabled, or raw native fullscreen when disabled
    fullscreenView?.let { customView ->
      if (settings.customFullscreenPlayerEnabled) {
        val isShorts = playbackState.isShorts || uiState.videoMetadata.isShorts
        val videoAspect =
          YouTubeOptimizationScripts.computeVideoAspectRatio(
            isShorts = isShorts,
            videoWidth = playbackState.videoWidth,
            videoHeight = playbackState.videoHeight,
          )
        CustomWebFullscreenOverlay(
          customView = customView,
          title = playbackState.title.ifBlank { uiState.videoMetadata.title },
          videoAspect = videoAspect,
          isPlaying = playbackState.isPlaying,
          currentPositionSec = playbackState.currentPositionSec,
          durationSec = playbackState.durationSec,
          isLandscape = fullscreenForceLandscape,
          onTogglePlayPause = viewModel::onNotificationPlayPause,
          onSeekBySeconds = viewModel::seekBySeconds,
          onSpeedSelected = viewModel::setWebVideoSpeed,
          onToggleOrientation = { fullscreenForceLandscape = !fullscreenForceLandscape },
          onOpenFloatingOverlay = {
            fullscreenCallback?.onCustomViewHidden()
            fullscreenView = null
            fullscreenCallback = null
            viewModel.setFullscreenVideo(false)
            viewModel.openWebVideoInOverlay()
          },
          onExitFullscreen = {
            fullscreenCallback?.onCustomViewHidden()
            fullscreenView = null
            fullscreenCallback = null
            viewModel.setFullscreenVideo(false)
          },
        )
      } else {
        Box(
          modifier = Modifier.fillMaxSize().background(Color.Black).zIndex(55f),
          contentAlignment = Alignment.Center,
        ) {
          AndroidView(
            factory = { ctx ->
              FrameLayout(ctx).apply {
                (customView.parent as? ViewGroup)?.removeView(customView)
                addView(
                  customView,
                  FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                  ),
                )
              }
            },
            modifier = Modifier.fillMaxSize(),
          )
        }
      }
    }

    // Small clickable bottom-left Download (opens sosyoutube.com popup) & Saved Downloads library buttons
    AnimatedVisibility(
      visible = !uiState.isOffline && !uiState.isInitialLoading && fullscreenView == null,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.BottomStart),
    ) {
      val isDownloading =
        downloadState is DownloadTaskState.Preparing ||
          downloadState is DownloadTaskState.Downloading
      BottomLeftDownloadControls(
        showDownloadAction = uiState.isWatchPage,
        isDownloading = isDownloading,
        savedCount = savedDownloads.size,
        onDownloadClick = { showSosPopup = true },
        onOpenDownloadsClick = {
          viewModel.downloader.refreshSavedDownloads()
          showSavedDownloadsSheet = true
        },
      )
    }

    if (
      !uiState.isInitialLoading &&
        uiState.isPageLoading &&
        !uiState.isOffline &&
        fullscreenView == null
    ) {
      LinearProgressIndicator(
        progress = { (uiState.loadProgress / 100f).coerceIn(0.05f, 1f) },
        color = YouTubeRed,
        trackColor = Color.Transparent,
        modifier =
          Modifier.fillMaxWidth().statusBarsPadding().height(2.5.dp).align(Alignment.TopCenter),
      )
    }

    AnimatedVisibility(
      visible = uiState.isInitialLoading && !uiState.isOffline,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      LoadingScreen(
        progress = uiState.loadProgress,
        logoAnimationEnabled = settings.logoAnimationEnabled,
      )
    }

    AnimatedVisibility(
      visible = uiState.isOffline,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      NoInternetScreen(
        savedDownloadsCount = savedDownloads.size,
        onRetry = { viewModel.retryConnection(webView) },
        onOpenDownloads = {
          viewModel.downloader.refreshSavedDownloads()
          showSavedDownloadsSheet = true
        },
      )
    }

    // In-app Fallback Floating Video Overlay (used when system overlay permission is not granted)
    floatingOverlaySource?.let { overlaySrc ->
      FloatingVideoOverlay(
        source = overlaySrc,
        isPlaying = playbackState.isPlaying,
        currentPositionSec = playbackState.currentPositionSec,
        durationSec = playbackState.durationSec,
        onTogglePlayPause = viewModel::onNotificationPlayPause,
        onSeekBySeconds = viewModel::seekBySeconds,
        onNext = viewModel::onNotificationNext,
        onPrevious = viewModel::onNotificationPrev,
        onExpandToFullPlayer = {
          when (overlaySrc) {
            is FloatingOverlaySource.LocalMedia -> {
              viewModel.dismissOverlayKeepAudio()
              activeOfflineItem = overlaySrc.item
            }
            is FloatingOverlaySource.WebVideo -> {
              viewModel.dismissOverlayKeepAudio()
            }
          }
        },
        onDismissKeepAudio = { viewModel.dismissOverlayKeepAudio() },
        onStopCompletely = { viewModel.stopOverlayAndAudio() },
      )
    }

    // Chrome-style top floating download progress & 5-second auto-dismiss completion notification
    TopDownloadNotificationBanner(
      downloadState = downloadState,
      onCancel = { viewModel.downloader.cancelActiveDownload() },
      onDismiss = { viewModel.downloader.resetState() },
      onOpenCompleted = { item ->
        viewModel.downloader.resetState()
        if (isPlayableMediaItem(item)) {
          activeOfflineItem = item
        } else {
          openDownloadedFileExternally(context, item)
        }
      },
      modifier = Modifier.align(Alignment.TopCenter).zIndex(30f),
    )

    // Material 3 Expressive Setup Wizard (never flashes on startup once completed)
    if (!settings.setupWizardCompleted || forceShowSetupWizard) {
      SetupWizardDialog(
        settings = settings,
        onToggleBackgroundOverlay = { viewModel.settingsRepo.setBackgroundOverlayEnabled(it) },
        onToggleMediaNotification = { viewModel.setMediaNotificationEnabled(it) },
        onGoogleLoginDetected = { viewModel.onGoogleLoginSuccess(webView) },
        onCompleteSetup = {
          forceShowSetupWizard = false
          viewModel.completeSetupWizard()
        },
      )
    }

    // In-app Update Reminder Dialog (respects 3-day initial grace period & description change tracking)
    if (
      settings.setupWizardCompleted &&
        !forceShowSetupWizard &&
        updateState.shouldShowReminder &&
        activeSettingsCategory == null
    ) {
      UpdateAvailableReminderDialog(
        description = updateState.latestDescription,
        onDownloadNow = {
          viewModel.updateManager.dismissUpdateReminder()
          activeSettingsCategory = SettingsCategory.UPDATES
          viewModel.updateManager.startSeamlessUpdateDownload()
        },
        onDismiss = { viewModel.updateManager.dismissUpdateReminder() },
      )
    }

    // Almost-fullscreen download popup (SSYouTube / SaveFrom / Custom Sources) with pop-up blocker & auto-scroll
    if (showSosPopup) {
      SosYouTubePopupDialog(
        targetYoutubeUrl = uiState.currentUrl,
        videoTitle = uiState.videoMetadata.title,
        autoScrollEnabled = settings.autoScrollEnabled,
        defaultSourceId = settings.defaultDownloadSourceId,
        customSources = settings.customDownloadSources,
        onSelectDefaultSource = { sourceId ->
          viewModel.settingsRepo.setDefaultDownloadSourceId(sourceId)
        },
        onAddCustomSource = { name, url, mode, makeDefault ->
          viewModel.settingsRepo.addCustomDownloadSource(name, url, mode, makeDefault)
        },
        onRemoveCustomSource = { sourceId ->
          viewModel.settingsRepo.removeCustomDownloadSource(sourceId)
        },
        onDismiss = { showSosPopup = false },
        onDownloadRequested = { pending, blobData ->
          pendingWebDownload = pending
          pendingBlobDataUri = blobData
        },
        guessFileName = { url, disposition, mime, title ->
          viewModel.downloader.guessDownloadFileName(url, disposition, mime, title)
        },
      )
    }

    // Filename & format prompt triggered when the user initiates a download
    pendingWebDownload?.let { pending ->
      SaveFilenameDialog(
        pendingDownload = pending,
        defaultFormat = settings.defaultFormat,
        onFormatSelected = { fmt -> viewModel.setDefaultFormat(fmt) },
        onDismiss = {
          pendingWebDownload = null
          pendingBlobDataUri = null
        },
        onConfirmDefaultLocation = { chosenName ->
          val blob = pendingBlobDataUri
          pendingWebDownload = null
          pendingBlobDataUri = null
          showSosPopup = false

          if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
              ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
              ) != PackageManager.PERMISSION_GRANTED
          ) {
            viewModel.setPendingDefaultDownload(pending, chosenName, blob)
            legacyStoragePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
          } else {
            viewModel.startWebDownload(pending, chosenName, null, blob)
          }
        },
        onConfirmSaveAs = { chosenName ->
          val blob = pendingBlobDataUri
          pendingWebDownload = null
          pendingBlobDataUri = null
          showSosPopup = false
          viewModel.prepareSafDownload(pending, chosenName, blob)
          safLauncher.launch(chosenName)
        },
      )
    }

    // Saved Downloads section with Download Queue Manager, Overlay button, and Settings launcher
    if (showSavedDownloadsSheet) {
      SavedDownloadsSheet(
        savedDownloads = savedDownloads,
        downloadQueue = downloadQueue,
        autoScrollEnabled = settings.autoScrollEnabled,
        onAutoScrollChanged = { viewModel.setAutoScrollEnabled(it) },
        defaultFormat = settings.defaultFormat,
        onDefaultFormatChanged = { viewModel.setDefaultFormat(it) },
        defaultDownloadSourceId = settings.defaultDownloadSourceId,
        customDownloadSources = settings.customDownloadSources,
        onDefaultDownloadSourceChanged = { sourceId ->
          viewModel.settingsRepo.setDefaultDownloadSourceId(sourceId)
        },
        onAddCustomDownloadSource = { name, url, mode, makeDefault ->
          viewModel.settingsRepo.addCustomDownloadSource(name, url, mode, makeDefault)
        },
        onOpenFullSettings = { category ->
          showSavedDownloadsSheet = false
          activeSettingsCategory = category
        },
        onCancelQueuedTask = { taskId -> viewModel.downloader.cancelQueuedTask(taskId) },
        onRetryQueuedTask = { taskId -> viewModel.downloader.retryQueuedTask(taskId) },
        onRemoveQueuedTask = { taskId -> viewModel.downloader.removeTaskFromQueue(taskId) },
        onClearFinishedQueue = { viewModel.downloader.clearFinishedQueueTasks() },
        onDismiss = { showSavedDownloadsSheet = false },
        onPlaySavedItem = { item ->
          showSavedDownloadsSheet = false
          activeOfflineItem = item
        },
        onOpenInOverlaySavedItem = { item ->
          showSavedDownloadsSheet = false
          viewModel.openLocalItemInOverlay(item, 0)
        },
        onOpenExternalSavedItem = { item -> openDownloadedFileExternally(context, item) },
        onDeleteSavedItem = { item -> viewModel.downloader.deleteSavedDownload(item) },
      )
    }

    // Categorized Full Settings Dialog
    activeSettingsCategory?.let { initialCat ->
      FullSettingsDialog(
        initialCategory = initialCat,
        settings = settings,
        updateState = updateState,
        downloader = viewModel.downloader,
        onDismiss = { activeSettingsCategory = null },
        onOpenSetupWizard = { forceShowSetupWizard = true },
        onGoogleLoginSuccess = { viewModel.onGoogleLoginSuccess(webView) },
        onLogoAnimationChanged = { viewModel.settingsRepo.setLogoAnimationEnabled(it) },
        onAutoScrollChanged = { viewModel.setAutoScrollEnabled(it) },
        onDefaultFormatChanged = { viewModel.setDefaultFormat(it) },
        onDefaultDownloadSourceChanged = { sourceId ->
          viewModel.settingsRepo.setDefaultDownloadSourceId(sourceId)
        },
        onAddCustomDownloadSource = { name, url, mode, makeDefault ->
          viewModel.settingsRepo.addCustomDownloadSource(name, url, mode, makeDefault)
        },
        onRemoveCustomDownloadSource = { sourceId ->
          viewModel.settingsRepo.removeCustomDownloadSource(sourceId)
        },
        onBackgroundOverlayChanged = { viewModel.settingsRepo.setBackgroundOverlayEnabled(it) },
        onOverlayCustomControlsChanged = { viewModel.setOverlayCustomControlsEnabled(it) },
        onOverlayShowNextPrevChanged = { viewModel.setOverlayShowNextPrev(it) },
        onOverlayDefaultVideoSizeChanged = { viewModel.setOverlayDefaultVideoSizePercent(it) },
        onOverlayDefaultShortsSizeChanged = { viewModel.setOverlayDefaultShortsSizePercent(it) },
        onCustomFullscreenPlayerChanged = { viewModel.setCustomFullscreenPlayerEnabled(it) },
        onForceYoutDashChanged = { viewModel.settingsRepo.setForceYoutDashOverlayLink(it) },
        onYouTubeThemeModeChanged = { viewModel.setYouTubeThemeMode(it) },
        onMediaNotificationChanged = { viewModel.setMediaNotificationEnabled(it) },
        onNotifThumbnailChanged = { viewModel.setNotifShowThumbnail(it) },
        onNotifTimeLeftChanged = { viewModel.setNotifShowTimeLeft(it) },
        onNotifNextPrevChanged = { viewModel.setNotifShowNextPrev(it) },
        onInAppUpdateRemindersChanged = {
          viewModel.settingsRepo.setInAppUpdateRemindersEnabled(it)
        },
        onSystemUpdateNotifChanged = {
          viewModel.settingsRepo.setSystemUpdateNotificationEnabled(it)
        },
        onCheckForUpdates = { viewModel.updateManager.checkForUpdates(settings) },
        onStartUpdateDownload = { viewModel.updateManager.startSeamlessUpdateDownload() },
        onCancelUpdateDownload = { viewModel.updateManager.cancelUpdateDownload() },
        onInstallDownloadedUpdate = {
          viewModel.updateManager.openDownloadedUpdatePackage(context)
        },
        onOpenUpdateInBrowser = {
          viewModel.updateManager.openUpdateUrlInBrowser(context)
        },
        onMarkUpdateInstalled = { viewModel.updateManager.markCurrentUpdateInstalled() },
      )
    }

    activeOfflineItem?.let { item ->
      OfflinePlayerDialog(
        item = item,
        playlist = savedDownloads.filter { isPlayableMediaItem(it) },
        onSelectItem = { nextItem -> activeOfflineItem = nextItem },
        onOpenInOverlay = { overlayItem, positionMs ->
          activeOfflineItem = null
          viewModel.openLocalItemInOverlay(overlayItem, positionMs)
        },
        onDismiss = { activeOfflineItem = null },
      )
    }
  }
}

@Composable
private fun CustomWebFullscreenOverlay(
  customView: View,
  title: String,
  videoAspect: Float,
  isPlaying: Boolean,
  currentPositionSec: Int,
  durationSec: Int,
  isLandscape: Boolean,
  onTogglePlayPause: () -> Unit,
  onSeekBySeconds: (Int) -> Unit,
  onSpeedSelected: (Float) -> Unit,
  onToggleOrientation: () -> Unit,
  onOpenFloatingOverlay: () -> Unit,
  onExitFullscreen: () -> Unit,
) {
  var controlsVisible by remember { mutableStateOf(true) }
  var isLocked by remember { mutableStateOf(false) }
  var showSpeedRow by remember { mutableStateOf(false) }
  var selectedSpeed by remember { mutableFloatStateOf(1.0f) }

  LaunchedEffect(controlsVisible, isPlaying, showSpeedRow) {
    if (controlsVisible && isPlaying && !showSpeedRow) {
      delay(3200L)
      controlsVisible = false
    }
  }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(Color.Black)
        .zIndex(55f)
        .pointerInput(isLocked) {
          detectTapGestures(
            onTap = {
              controlsVisible = !controlsVisible
              showSpeedRow = false
            },
            onDoubleTap = { offset ->
              if (!isLocked) {
                if (offset.x < size.width / 2f) onSeekBySeconds(-10) else onSeekBySeconds(10)
              }
            },
          )
        },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier.aspectRatio(videoAspect).fillMaxSize(),
      contentAlignment = Alignment.Center,
    ) {
      AndroidView(
        factory = { ctx ->
          FrameLayout(ctx).apply {
            (customView.parent as? ViewGroup)?.removeView(customView)
            addView(
              customView,
              FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              ),
            )
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    }

    AnimatedVisibility(
      visible = controlsVisible && isLocked,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 16.dp),
    ) {
      Surface(
        onClick = { isLocked = false },
        shape = RoundedCornerShape(24.dp),
        color = Color.Black.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, YouTubeRed),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.LockOpen,
            contentDescription = "Unlock",
            tint = YouTubeRed,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text("Unlock", color = Color.White, fontWeight = FontWeight.SemiBold)
        }
      }
    }

    AnimatedVisibility(
      visible = controlsVisible && !isLocked,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .background(
              Brush.verticalGradient(
                colors =
                  listOf(
                    Color.Black.copy(alpha = 0.78f),
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.82f),
                  )
              )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(onClick = onExitFullscreen) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = "Exit fullscreen",
              tint = Color.White,
            )
          }
          Text(
            text = title,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
          )
          IconButton(onClick = onOpenFloatingOverlay) {
            Icon(
              imageVector = Icons.Rounded.PictureInPictureAlt,
              contentDescription = "Floating overlay",
              tint = Color.White,
            )
          }
          IconButton(onClick = { isLocked = true }) {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = "Lock",
              tint = Color.White,
            )
          }
          IconButton(onClick = onToggleOrientation) {
            Icon(
              imageVector = Icons.Rounded.ScreenRotation,
              contentDescription = "Toggle orientation",
              tint = if (isLandscape) YouTubeRed else Color.White,
            )
          }
        }

        Row(
          modifier = Modifier.align(Alignment.Center),
          horizontalArrangement = Arrangement.spacedBy(24.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            onClick = { onSeekBySeconds(-10) },
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.55f),
            modifier = Modifier.size(52.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.Replay10,
                contentDescription = "Back 10s",
                tint = Color.White,
                modifier = Modifier.size(28.dp),
              )
            }
          }
          Surface(
            onClick = onTogglePlayPause,
            shape = CircleShape,
            color = YouTubeRed,
            modifier = Modifier.size(66.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier.size(36.dp),
              )
            }
          }
          Surface(
            onClick = { onSeekBySeconds(10) },
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.55f),
            modifier = Modifier.size(52.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.Forward10,
                contentDescription = "Forward 10s",
                tint = Color.White,
                modifier = Modifier.size(28.dp),
              )
            }
          }
        }

        Column(modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
          AnimatedVisibility(visible = showSpeedRow) {
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                FilterChip(
                  selected = selectedSpeed == spd,
                  onClick = {
                    selectedSpeed = spd
                    onSpeedSelected(spd)
                  },
                  label = {
                    val lbl = if (spd == 1.0f) "1x" else if (spd == 2.0f) "2x" else "${spd}x"
                    Text(lbl, color = Color.White)
                  },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      containerColor = Color.Black.copy(alpha = 0.65f),
                      selectedContainerColor = YouTubeRed,
                    ),
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = formatFullscreenTime(currentPositionSec, durationSec),
              color = Color.White,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
            )

            Surface(
              onClick = { showSpeedRow = !showSpeedRow },
              shape = RoundedCornerShape(12.dp),
              color = if (selectedSpeed != 1f || showSpeedRow) YouTubeRed else Color.Black.copy(alpha = 0.5f),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Speed,
                  contentDescription = "Speed",
                  tint = Color.White,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                val lbl =
                  if (selectedSpeed == 1.0f) "1x"
                  else if (selectedSpeed == 2.0f) "2x"
                  else "${selectedSpeed}x"
                Text(lbl, color = Color.White, style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }
      }
    }
  }
}

private fun formatFullscreenTime(currentSec: Int, durationSec: Int): String {
  fun fmt(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    val m = s / 60
    val r = s % 60
    return String.format(Locale.US, "%d:%02d", m, r)
  }
  return if (durationSec > 0) "${fmt(currentSec)} / ${fmt(durationSec)}" else fmt(currentSec)
}

private fun isPlayableMediaItem(item: SavedDownloadItem): Boolean =
  item.mimeType.startsWith("video/") ||
    item.mimeType.startsWith("audio/") ||
    item.name.endsWith(".mp4", ignoreCase = true) ||
    item.name.endsWith(".mkv", ignoreCase = true) ||
    item.name.endsWith(".webm", ignoreCase = true) ||
    item.name.endsWith(".mp3", ignoreCase = true) ||
    item.name.endsWith(".m4a", ignoreCase = true)

private fun openDownloadedFileExternally(context: android.content.Context, item: SavedDownloadItem) {
  val isApk =
    item.name.endsWith(".apk", ignoreCase = true) ||
      item.mimeType == "application/vnd.android.package-archive"

  if (
    isApk &&
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
      !runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
  ) {
    Toast.makeText(
      context,
      "Enable \"Allow from this source\" for YouTube!, then tap the APK again.",
      Toast.LENGTH_LONG,
    ).show()
    runCatching {
      context.startActivity(
        Intent(
          android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
          Uri.parse("package:${context.packageName}"),
        ).apply {
          if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      )
    }
    return
  }

  runCatching {
    val contentUri =
      if (item.absolutePath != null) {
        FileProvider.getUriForFile(
          context,
          "${context.packageName}.fileprovider",
          File(item.absolutePath),
        )
      } else {
        Uri.parse(item.uriString)
      }
    val mimeType =
      if (isApk) "application/vnd.android.package-archive" else item.mimeType
    val intent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(contentUri, mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is Activity || !isApk) {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      }
    if (isApk) {
      context.startActivity(intent)
    } else {
      context.startActivity(Intent.createChooser(intent, item.name))
    }
  }.onFailure {
    Toast.makeText(context, "No external app available to open ${item.name}", Toast.LENGTH_SHORT)
      .show()
  }
}
