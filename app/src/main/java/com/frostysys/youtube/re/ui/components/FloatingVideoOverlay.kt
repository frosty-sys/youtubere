package com.frostysys.youtube.re.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.frostysys.youtube.re.model.FloatingOverlaySource
import com.frostysys.youtube.re.ui.theme.YouTubeRed
import com.frostysys.youtube.re.webview.YouTubeOptimizationScripts
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Custom Jetpack Compose screen overlay (never uses default WebView controls/chrome).
 * - Automatically fits Shorts (9:16 portrait) and regular videos (16:9 landscape), aligning neatly
 *   in right landscape when the device is rotated or on wide screens.
 * - Supports two-finger pinch-to-resize and drag positioning bounded inside the viewport.
 * - Long-pressing (clicking and holding) or tapping Audio Only removes the overlay while keeping
 *   background audio playing with notification bar controls.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FloatingVideoOverlay(
  source: FloatingOverlaySource,
  isPlaying: Boolean,
  currentPositionSec: Int = 0,
  durationSec: Int = 0,
  onTogglePlayPause: () -> Unit,
  onSeekBySeconds: (Int) -> Unit = {},
  onNext: () -> Unit,
  onPrevious: () -> Unit,
  onExpandToFullPlayer: () -> Unit,
  onDismissKeepAudio: () -> Unit,
  onStopCompletely: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val density = LocalDensity.current

  var scaleFactor by remember { mutableFloatStateOf(1.0f) }
  var showControls by remember { mutableStateOf(true) }
  var fitFillCrop by remember { mutableStateOf(false) }
  var bottomPlayPauseAction by remember { mutableStateOf<(() -> Unit)?>(null) }
  var overlayPlaybackActive by remember(isPlaying) { mutableStateOf(isPlaying) }

  // Determine exact video aspect ratio (Shorts = 9:16, Videos = 16:9 or actual local dimensions)
  var localVideoWidth by remember(source) { mutableIntStateOf(16) }
  var localVideoHeight by remember(source) { mutableIntStateOf(9) }

  if (source is FloatingOverlaySource.LocalMedia) {
    LaunchedEffect(source.item.uriString) {
      withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        runCatching {
          val path = source.item.absolutePath
          if (!path.isNullOrBlank() && File(path).exists()) {
            retriever.setDataSource(path)
          } else {
            val uri = Uri.parse(source.item.uriString)
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
              retriever.setDataSource(pfd.fileDescriptor)
            } ?: retriever.setDataSource(context, uri)
          }
          val w =
            retriever
              .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
              ?.toIntOrNull() ?: 16
          val h =
            retriever
              .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
              ?.toIntOrNull() ?: 9
          if (w > 0 && h > 0) {
            localVideoWidth = w
            localVideoHeight = h
          }
        }
        runCatching { retriever.release() }
      }
    }
  }

  val isShortsOrVertical =
    when (source) {
      is FloatingOverlaySource.WebVideo ->
        source.isShorts || (source.videoHeight > source.videoWidth && source.videoWidth > 0)
      is FloatingOverlaySource.LocalMedia -> localVideoHeight > localVideoWidth
    }

  val videoAspect =
    when (source) {
      is FloatingOverlaySource.WebVideo ->
        YouTubeOptimizationScripts.computeVideoAspectRatio(
          isShorts = source.isShorts,
          videoWidth = source.videoWidth,
          videoHeight = source.videoHeight,
        )
      is FloatingOverlaySource.LocalMedia ->
        YouTubeOptimizationScripts.computeVideoAspectRatio(
          isShorts = localVideoHeight > localVideoWidth,
          videoWidth = localVideoWidth,
          videoHeight = localVideoHeight,
        )
    }

  LaunchedEffect(showControls) {
    if (showControls) {
      delay(4000L)
      showControls = false
    }
  }

  BoxWithConstraints(
    modifier = modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().zIndex(85f)
  ) {
    val screenWidthPx = with(density) { maxWidth.toPx() }
    val screenHeightPx = with(density) { maxHeight.toPx() }
    val isScreenLandscape = maxWidth > maxHeight
    val marginPx = with(density) { 12.dp.toPx() }

    // Fit width & height cleanly for both 9:16 Shorts and 16:9 Landscape videos
    val maxAllowedWidthDp =
      if (isShortsOrVertical) {
        if (isScreenLandscape) (maxHeight * 0.80f * videoAspect).coerceIn(120.dp, 210.dp)
        else 180.dp
      } else {
        if (isScreenLandscape) (maxWidth * 0.44f).coerceIn(220.dp, 360.dp)
        else (maxWidth * 0.72f).coerceIn(220.dp, 340.dp)
      }

    val overlayWidthDp = (maxAllowedWidthDp * scaleFactor).coerceIn(130.dp, maxWidth * 0.92f)
    val overlayWidthPx = with(density) { overlayWidthDp.toPx() }
    val estimatedVideoHeightDp = overlayWidthDp / videoAspect
    val totalHeightPx = with(density) { (estimatedVideoHeightDp + 38.dp).toPx() }

    val maxX = (screenWidthPx - overlayWidthPx - marginPx).coerceAtLeast(marginPx)
    val maxY = (screenHeightPx - totalHeightPx - marginPx).coerceAtLeast(marginPx)

    // Default anchor: Right side in Landscape ("right landscape") and bottom-right in Portrait
    var offsetX by remember(isScreenLandscape, isShortsOrVertical) {
      mutableFloatStateOf(maxX)
    }
    var offsetY by remember(isScreenLandscape, isShortsOrVertical) {
      mutableFloatStateOf(
        if (isScreenLandscape) {
          ((screenHeightPx - totalHeightPx) / 2f).coerceIn(marginPx, maxY)
        } else {
          (maxY - with(density) { 48.dp.toPx() }).coerceIn(marginPx, maxY)
        }
      )
    }

    val clampedX = offsetX.coerceIn(marginPx, maxX)
    val clampedY = offsetY.coerceIn(marginPx, maxY)

    Surface(
      shape = RoundedCornerShape(22.dp),
      color = Color(0xF5121212),
      border = BorderStroke(1.5.dp, YouTubeRed.copy(alpha = 0.85f)),
      shadowElevation = 18.dp,
      modifier =
        Modifier.offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
          .width(overlayWidthDp)
          .clip(RoundedCornerShape(22.dp))
          .testTag("floating_video_overlay")
          .pointerInput(maxX, maxY) {
            detectTransformGestures { _, pan, zoom, _ ->
              offsetX = (offsetX + pan.x).coerceIn(marginPx, maxX)
              offsetY = (offsetY + pan.y).coerceIn(marginPx, maxY)
              if (zoom != 1f) {
                scaleFactor = (scaleFactor * zoom).coerceIn(0.7f, 1.55f)
              }
            }
          }
          .pointerInput(Unit) {
            detectTapGestures(
              onTap = { showControls = !showControls },
              onLongPress = { onDismissKeepAudio() },
            )
          },
    ) {
      Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))) {
        // Fitted Video Canvas (9:16 for Shorts, 16:9 / natural for regular landscape videos)
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .aspectRatio(videoAspect)
              .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
              .background(Color.Black),
          contentAlignment = Alignment.Center,
        ) {
          when (source) {
            is FloatingOverlaySource.WebVideo -> {
              var useYoutDashFallback by
                remember(source.videoId, source.forceYoutDash) {
                  mutableStateOf(source.forceYoutDash)
                }
              var nativeStreamFailed by
                remember(source.videoId, source.streamUrl) { mutableStateOf(false) }

              val hasDirectHttpStream =
                !nativeStreamFailed &&
                  !useYoutDashFallback &&
                  source.streamUrl.startsWith("http", ignoreCase = true)

              if (hasDirectHttpStream) {
                var webStreamPlayer by
                  remember(source.streamUrl) { mutableStateOf<MediaPlayer?>(null) }
                var nativePlaying by remember(source.streamUrl) { mutableStateOf(true) }

                DisposableEffect(source.streamUrl) {
                  val mp = MediaPlayer()
                  webStreamPlayer = mp
                  runCatching {
                    @Suppress("DEPRECATION")
                    mp.setAudioStreamType(AudioManager.STREAM_MUSIC)
                    mp.setDataSource(context, Uri.parse(source.streamUrl))
                    mp.setOnPreparedListener { player ->
                      if (source.currentPositionSec > 1) {
                        runCatching { player.seekTo(source.currentPositionSec * 1000) }
                      }
                      player.start()
                      nativePlaying = true
                    }
                    mp.setOnErrorListener { _, _, _ ->
                      nativeStreamFailed = true
                      useYoutDashFallback = true
                      true
                    }
                    mp.prepareAsync()
                  }.onFailure {
                    nativeStreamFailed = true
                    useYoutDashFallback = true
                  }
                  onDispose {
                    runCatching {
                      mp.setSurface(null)
                      if (mp.isPlaying) mp.stop()
                      mp.release()
                    }
                    webStreamPlayer = null
                  }
                }

                AndroidView(
                  factory = { ctx ->
                    TextureView(ctx).apply {
                      isOpaque = false
                      applyTopRoundedOutline(this, 22f)
                      surfaceTextureListener =
                        object : TextureView.SurfaceTextureListener {
                          override fun onSurfaceTextureAvailable(
                            st: SurfaceTexture,
                            width: Int,
                            height: Int,
                          ) {
                            runCatching { webStreamPlayer?.setSurface(Surface(st)) }
                          }

                          override fun onSurfaceTextureSizeChanged(
                            st: SurfaceTexture,
                            width: Int,
                            height: Int,
                          ) {}

                          override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            runCatching { webStreamPlayer?.setSurface(null) }
                            return true
                          }

                          override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                        }
                    }
                  },
                  modifier = Modifier.fillMaxSize(),
                )

                val toggleNativeStream = {
                  webStreamPlayer?.let { mp ->
                    runCatching {
                      if (mp.isPlaying) {
                        mp.pause()
                        nativePlaying = false
                        overlayPlaybackActive = false
                      } else {
                        mp.start()
                        nativePlaying = true
                        overlayPlaybackActive = true
                      }
                    }
                  } ?: onTogglePlayPause()
                  Unit
                }
                LaunchedEffect(webStreamPlayer, nativePlaying) {
                  overlayPlaybackActive = nativePlaying
                  bottomPlayPauseAction = toggleNativeStream
                }

                Box(
                  modifier =
                    Modifier.fillMaxSize().pointerInput(Unit) {
                      detectTapGestures(
                        onTap = { showControls = !showControls },
                        onLongPress = { onDismissKeepAudio() },
                      )
                    }
                )

                CustomOverlayControlsLayer(
                  visible = showControls,
                  title = source.title,
                  isPlaying = nativePlaying,
                  timeBadge = formatOverlayTimeRemaining(currentPositionSec, durationSec),
                  onTogglePlayPause = toggleNativeStream,
                  onSeekBack = {
                    webStreamPlayer?.let { mp ->
                      runCatching {
                        mp.seekTo((mp.currentPosition - 10_000).coerceAtLeast(0))
                      }
                    } ?: onSeekBySeconds(-10)
                  },
                  onSeekForward = {
                    webStreamPlayer?.let { mp ->
                      runCatching {
                        mp.seekTo((mp.currentPosition + 10_000).coerceAtMost(mp.duration))
                      }
                    } ?: onSeekBySeconds(10)
                  },
                  onToggleAspectFill = { fitFillCrop = !fitFillCrop },
                )
              } else if (useYoutDashFallback) {
                val fallbackUrl =
                  remember(source.videoId, source.watchUrl) {
                    YouTubeOptimizationScripts.toYoutDashOverlayUrl(
                      source.watchUrl,
                      source.videoId,
                    )
                  }
                var fallbackWebView by remember(fallbackUrl) { mutableStateOf<WebView?>(null) }
                var fallbackPlaying by remember(fallbackUrl) { mutableStateOf(true) }

                AndroidView(
                  factory = { ctx ->
                    WebView(ctx).apply {
                      layoutParams =
                        ViewGroup.LayoutParams(
                          ViewGroup.LayoutParams.MATCH_PARENT,
                          ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                      overScrollMode = View.OVER_SCROLL_NEVER
                      isVerticalScrollBarEnabled = false
                      isHorizontalScrollBarEnabled = false
                      applyTopRoundedOutline(this, 22f)
                      CookieManager.getInstance().setAcceptCookie(true)
                      CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                      settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                      }
                      webViewClient =
                        object : WebViewClient() {
                          override fun onPageStarted(
                            view: WebView?,
                            url: String?,
                            favicon: Bitmap?,
                          ) {
                            super.onPageStarted(view, url, favicon)
                            view?.evaluateJavascript(
                              YouTubeOptimizationScripts.CUSTOM_OVERLAY_STRIP_JS,
                              null,
                            )
                          }

                          override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            view?.evaluateJavascript(
                              YouTubeOptimizationScripts.CUSTOM_OVERLAY_STRIP_JS,
                              null,
                            )
                          }

                          override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                          ) {
                            super.onReceivedError(view, request, error)
                          }
                        }
                      fallbackWebView = this
                      loadUrl(fallbackUrl)
                    }
                  },
                  modifier = Modifier.fillMaxSize(),
                )

                val toggleFallbackPlayback = {
                  fallbackWebView?.evaluateJavascript(
                    "(function(){var v=document.querySelector('video');if(v){if(v.paused){v.play();return '1';}else{v.pause();return '0';}}return '';})()"
                  ) { res ->
                    fallbackPlaying =
                      when {
                        res?.contains("1") == true -> true
                        res?.contains("0") == true -> false
                        else -> !fallbackPlaying
                      }
                    overlayPlaybackActive = fallbackPlaying
                  } ?: run {
                    fallbackPlaying = !fallbackPlaying
                    overlayPlaybackActive = fallbackPlaying
                  }
                  Unit
                }
                LaunchedEffect(fallbackWebView, fallbackPlaying) {
                  overlayPlaybackActive = fallbackPlaying
                  bottomPlayPauseAction = toggleFallbackPlayback
                }

                // Transparent tap catcher above WebView so WebView cannot eat taps to toggle controls
                Box(
                  modifier =
                    Modifier.fillMaxSize().pointerInput(Unit) {
                      detectTapGestures(
                        onTap = { showControls = !showControls },
                        onLongPress = { onDismissKeepAudio() },
                      )
                    }
                )

                // Render our own custom Compose overlay on top of the stripped video surface
                CustomOverlayControlsLayer(
                  visible = showControls,
                  title = source.title,
                  isPlaying = fallbackPlaying,
                  timeBadge = formatOverlayTimeRemaining(currentPositionSec, durationSec),
                  onTogglePlayPause = toggleFallbackPlayback,
                  onSeekBack = {
                    fallbackWebView?.evaluateJavascript(
                      "(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=Math.max(0,v.currentTime-10);}})()",
                      null,
                    ) ?: onPrevious()
                  },
                  onSeekForward = {
                    fallbackWebView?.evaluateJavascript(
                      "(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=Math.min(v.duration,v.currentTime+10);}})()",
                      null,
                    ) ?: onNext()
                  },
                  onToggleAspectFill = { fitFillCrop = !fitFillCrop },
                )
              } else {
                LaunchedEffect(source) { bottomPlayPauseAction = null }
                // Custom active stream controller overlay when continuing directly from YouTube without restarting
                Box(
                  modifier =
                    Modifier.fillMaxSize()
                      .background(
                        Brush.verticalGradient(
                          colors = listOf(Color(0xFF1F1F1F), Color(0xFF0A0A0A))
                        )
                      ),
                  contentAlignment = Alignment.Center,
                ) {
                  Column(
                    modifier = Modifier.fillMaxSize().padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                  ) {
                    Text(
                      text = if (isShortsOrVertical) "SHORTS" else "PLAYING",
                      color = YouTubeRed,
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.ExtraBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                      text = source.title,
                      color = Color.White,
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.Bold,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                    if (durationSec > 0) {
                      Spacer(modifier = Modifier.height(4.dp))
                      Text(
                        text = formatOverlayTimeRemaining(currentPositionSec, durationSec),
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall,
                      )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                      horizontalArrangement = Arrangement.spacedBy(10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Surface(
                        onClick = onPrevious,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.size(32.dp),
                      ) {
                        Box(contentAlignment = Alignment.Center) {
                          Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                          )
                        }
                      }
                      Surface(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        color = YouTubeRed,
                        modifier = Modifier.size(40.dp).testTag("overlay_play_pause_button"),
                      ) {
                        Box(contentAlignment = Alignment.Center) {
                          Icon(
                            imageVector =
                              if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                          )
                        }
                      }
                      Surface(
                        onClick = onNext,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.size(32.dp),
                      ) {
                        Box(contentAlignment = Alignment.Center) {
                          Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                          )
                        }
                      }
                    }
                  }
                }
              }
            }

            is FloatingOverlaySource.LocalMedia -> {
              var localPlayer by
                remember(source.item.uriString) { mutableStateOf<MediaPlayer?>(null) }
              var localPlaying by remember(source.item.uriString) { mutableStateOf(true) }
              var localPosSec by remember(source.item.uriString) { mutableIntStateOf(0) }
              var localDurSec by remember(source.item.uriString) { mutableIntStateOf(0) }

              DisposableEffect(source.item.uriString) {
                val mp = MediaPlayer()
                localPlayer = mp
                runCatching {
                  @Suppress("DEPRECATION")
                  mp.setAudioStreamType(AudioManager.STREAM_MUSIC)
                  val localPath = source.item.absolutePath
                  if (!localPath.isNullOrBlank() && File(localPath).exists()) {
                    FileInputStream(File(localPath)).use { mp.setDataSource(it.fd) }
                  } else {
                    val uri = Uri.parse(source.item.uriString)
                    val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    if (pfd != null) {
                      pfd.use { mp.setDataSource(it.fileDescriptor) }
                    } else {
                      mp.setDataSource(context, uri)
                    }
                  }
                  mp.setOnPreparedListener { player ->
                    localDurSec = (player.duration / 1000).coerceAtLeast(0)
                    if (source.startPositionMs > 0) {
                      runCatching { player.seekTo(source.startPositionMs) }
                    }
                    player.start()
                    localPlaying = true
                  }
                  mp.prepareAsync()
                }
                onDispose {
                  runCatching {
                    mp.setSurface(null)
                    if (mp.isPlaying) mp.stop()
                    mp.release()
                  }
                  localPlayer = null
                }
              }

              LaunchedEffect(localPlayer) {
                while (true) {
                  localPlayer?.let { mp ->
                    runCatching {
                      if (mp.isPlaying) {
                        localPosSec = (mp.currentPosition / 1000).coerceAtLeast(0)
                        localDurSec = (mp.duration / 1000).coerceAtLeast(0)
                      }
                    }
                  }
                  delay(500L)
                }
              }

              AndroidView(
                factory = { ctx ->
                  TextureView(ctx).apply {
                    isOpaque = false
                    applyTopRoundedOutline(this, 22f)
                    surfaceTextureListener =
                      object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                          st: SurfaceTexture,
                          width: Int,
                          height: Int,
                        ) {
                          runCatching { localPlayer?.setSurface(Surface(st)) }
                        }

                        override fun onSurfaceTextureSizeChanged(
                          st: SurfaceTexture,
                          width: Int,
                          height: Int,
                        ) {}

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                          runCatching { localPlayer?.setSurface(null) }
                          return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                      }
                  }
                },
                modifier = Modifier.fillMaxSize(),
              )

              val toggleLocalPlayback = {
                localPlayer?.let { mp ->
                  runCatching {
                    if (mp.isPlaying) {
                      mp.pause()
                      localPlaying = false
                      overlayPlaybackActive = false
                    } else {
                      mp.start()
                      localPlaying = true
                      overlayPlaybackActive = true
                    }
                  }
                }
                Unit
              }
              LaunchedEffect(localPlayer, localPlaying) {
                overlayPlaybackActive = localPlaying
                bottomPlayPauseAction = toggleLocalPlayback
              }

              Box(
                modifier =
                  Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures(
                      onTap = { showControls = !showControls },
                      onLongPress = { onDismissKeepAudio() },
                    )
                  }
              )

              CustomOverlayControlsLayer(
                visible = showControls,
                title = source.item.name,
                isPlaying = localPlaying,
                timeBadge = formatOverlayTimeRemaining(localPosSec, localDurSec),
                onTogglePlayPause = toggleLocalPlayback,
                onSeekBack = {
                  localPlayer?.let { mp ->
                    runCatching {
                      mp.seekTo((mp.currentPosition - 10_000).coerceAtLeast(0))
                    }
                  }
                },
                onSeekForward = {
                  localPlayer?.let { mp ->
                    runCatching {
                      mp.seekTo((mp.currentPosition + 10_000).coerceAtMost(mp.duration))
                    }
                  }
                },
                onToggleAspectFill = { fitFillCrop = !fitFillCrop },
              )
            }
          }
        }

        // Custom Compact Bottom Action Strip with always-visible Play/Pause control
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(Color(0xFF1A1A1A))
              .padding(horizontal = 6.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Surface(
            onClick = { bottomPlayPauseAction?.invoke() ?: onTogglePlayPause() },
            shape = CircleShape,
            color = YouTubeRed,
            modifier = Modifier.size(30.dp).testTag("overlay_bottom_play_pause_button"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector =
                  if (overlayPlaybackActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (overlayPlaybackActive) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
              )
            }
          }

          IconButton(
            onClick = onExpandToFullPlayer,
            modifier = Modifier.size(30.dp).testTag("overlay_expand_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.OpenInFull,
              contentDescription = "Expand player",
              tint = Color.White,
              modifier = Modifier.size(16.dp),
            )
          }

          Surface(
            onClick = onDismissKeepAudio,
            shape = RoundedCornerShape(10.dp),
            color = YouTubeRed.copy(alpha = 0.22f),
            modifier = Modifier.testTag("overlay_audio_only_button"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Rounded.Headphones,
                contentDescription = "Audio only",
                tint = YouTubeRed,
                modifier = Modifier.size(13.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text(
                text = "Audio",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
              )
            }
          }

          IconButton(
            onClick = onStopCompletely,
            modifier = Modifier.size(30.dp).testTag("overlay_close_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = "Stop playback",
              tint = Color.White.copy(alpha = 0.85f),
              modifier = Modifier.size(16.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CustomOverlayControlsLayer(
  visible: Boolean,
  title: String,
  isPlaying: Boolean,
  timeBadge: String,
  onTogglePlayPause: () -> Unit,
  onSeekBack: () -> Unit,
  onSeekForward: () -> Unit,
  onToggleAspectFill: () -> Unit,
) {
  AnimatedVisibility(
    visible = visible,
    enter = fadeIn(),
    exit = fadeOut(),
    modifier = Modifier.fillMaxSize(),
  ) {
    Box(
      modifier =
        Modifier.fillMaxSize()
          .background(Color.Black.copy(alpha = 0.42f))
          .padding(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = title,
          color = Color.White,
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onToggleAspectFill, modifier = Modifier.size(24.dp)) {
          Icon(
            imageVector = Icons.Rounded.AspectRatio,
            contentDescription = "Fit ratio",
            tint = Color.White,
            modifier = Modifier.size(15.dp),
          )
        }
      }

      Row(
        modifier = Modifier.align(Alignment.Center),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          onClick = onSeekBack,
          shape = CircleShape,
          color = Color.Black.copy(alpha = 0.55f),
          modifier = Modifier.size(30.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Replay10,
              contentDescription = "Back 10s",
              tint = Color.White,
              modifier = Modifier.size(18.dp),
            )
          }
        }

        Surface(
          onClick = onTogglePlayPause,
          shape = CircleShape,
          color = YouTubeRed.copy(alpha = 0.92f),
          modifier = Modifier.size(40.dp).testTag("overlay_play_pause_button"),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = if (isPlaying) "Pause" else "Play",
              tint = Color.White,
              modifier = Modifier.size(22.dp),
            )
          }
        }

        Surface(
          onClick = onSeekForward,
          shape = CircleShape,
          color = Color.Black.copy(alpha = 0.55f),
          modifier = Modifier.size(30.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Forward10,
              contentDescription = "Forward 10s",
              tint = Color.White,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }

      if (timeBadge.isNotBlank()) {
        Text(
          text = timeBadge,
          color = Color.White,
          style = MaterialTheme.typography.labelSmall,
          modifier =
            Modifier.align(Alignment.BottomStart)
              .clip(RoundedCornerShape(6.dp))
              .background(Color.Black.copy(alpha = 0.6f))
              .padding(horizontal = 5.dp, vertical = 2.dp),
        )
      }
    }
  }
}

private fun applyTopRoundedOutline(view: View, radiusDp: Float) {
  val radiusPx = view.resources.displayMetrics.density * radiusDp
  view.outlineProvider =
    object : ViewOutlineProvider() {
      override fun getOutline(target: View, outline: Outline) {
        outline.setRoundRect(
          0,
          0,
          target.width,
          target.height + radiusPx.toInt(),
          radiusPx,
        )
      }
    }
  view.clipToOutline = true
}

private fun formatOverlayTimeRemaining(currentSec: Int, durationSec: Int): String {
  if (durationSec <= 0) return ""
  val rem = (durationSec - currentSec).coerceAtLeast(0)
  val mins = rem / 60
  val secs = rem % 60
  return String.format(Locale.US, "%d:%02d left", mins, secs)
}
