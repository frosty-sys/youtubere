package com.frostysys.youtube.re.ui.components

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.SurfaceTexture
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.frostysys.youtube.re.model.SavedDownloadItem
import com.frostysys.youtube.re.ui.theme.YouTubeRed
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import kotlinx.coroutines.delay

enum class VideoScaleMode(val label: String) {
  FIT("Fit"),
  CROP("Zoom"),
  STRETCH("Stretch"),
}

@Composable
fun OfflinePlayerDialog(
  item: SavedDownloadItem,
  playlist: List<SavedDownloadItem> = emptyList(),
  onSelectItem: (SavedDownloadItem) -> Unit = {},
  onOpenInOverlay: (SavedDownloadItem, Int) -> Unit = { _, _ -> },
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val hostView = LocalView.current
  val configuration = LocalConfiguration.current
  val activity = context as? Activity

  val isDeviceInLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

  val isAudioOnly = remember(item.mimeType, item.name) {
    item.mimeType.startsWith("audio/") ||
      item.name.endsWith(".m4a", ignoreCase = true) ||
      item.name.endsWith(".mp3", ignoreCase = true) ||
      item.name.endsWith(".ogg", ignoreCase = true)
  }

  var isPrepared by remember(item.uriString) { mutableStateOf(false) }
  var isPlaying by remember(item.uriString) { mutableStateOf(false) }
  var currentPositionMs by remember(item.uriString) { mutableIntStateOf(0) }
  var durationMs by remember(item.uriString) { mutableIntStateOf(0) }
  var isScrubbing by remember(item.uriString) { mutableStateOf(false) }
  var scrubPositionMs by remember(item.uriString) { mutableIntStateOf(0) }
  var errorMessage by remember(item.uriString) { mutableStateOf<String?>(null) }

  var videoWidth by remember(item.uriString) { mutableIntStateOf(16) }
  var videoHeight by remember(item.uriString) { mutableIntStateOf(9) }
  var scaleMode by remember { mutableStateOf(VideoScaleMode.FIT) }

  // Supports both manual fullscreen landscape lock and automatic sensor rotation
  var forceLandscape by remember { mutableStateOf(false) }
  val isLandscapeActive = forceLandscape || isDeviceInLandscape

  var controlsVisible by remember { mutableStateOf(true) }
  var isControlsLocked by remember { mutableStateOf(false) }
  var showSpeedBar by remember { mutableStateOf(false) }
  var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
  var isLooping by remember { mutableStateOf(false) }
  var isMuted by remember { mutableStateOf(false) }
  var seekFeedbackText by remember { mutableStateOf<String?>(null) }
  var interactionTick by remember { mutableLongStateOf(0L) }

  var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
  var activeSurface by remember { mutableStateOf<Surface?>(null) }

  val currentIndex = remember(item.uriString, playlist) {
    playlist.indexOfFirst { it.uriString == item.uriString }
  }
  val hasPrevious = currentIndex > 0
  val hasNext = currentIndex >= 0 && currentIndex < playlist.lastIndex

  // Handle orientation changes automatically via sensor or explicit landscape fullscreen lock
  DisposableEffect(forceLandscape) {
    if (activity != null) {
      activity.requestedOrientation =
        if (forceLandscape) {
          ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
          ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
    }
    onDispose {}
  }

  DisposableEffect(Unit) {
    onDispose {
      activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
      val window = activity?.window
      if (window != null) {
        WindowCompat.getInsetsController(window, hostView)
          .show(WindowInsetsCompat.Type.systemBars())
      }
    }
  }

  // Hide system bars automatically in landscape mode or when overlay controls are hidden
  LaunchedEffect(controlsVisible, isLandscapeActive) {
    val window = activity?.window ?: return@LaunchedEffect
    val controller = WindowCompat.getInsetsController(window, hostView)
    controller.systemBarsBehavior =
      WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (isLandscapeActive || !controlsVisible) {
      controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
      controller.show(WindowInsetsCompat.Type.systemBars())
    }
  }

  // Auto-hide controls after 3.2 seconds while playing
  LaunchedEffect(controlsVisible, isPlaying, isScrubbing, showSpeedBar, interactionTick) {
    if (controlsVisible && isPlaying && !isScrubbing && !showSpeedBar) {
      delay(3200L)
      controlsVisible = false
    }
  }

  // Clear seek double-tap indicator after 650ms
  LaunchedEffect(seekFeedbackText) {
    if (seekFeedbackText != null) {
      delay(650L)
      seekFeedbackText = null
    }
  }

  // Initialize and prepare MediaPlayer for the selected item
  DisposableEffect(item.uriString) {
    val mp = MediaPlayer()
    mediaPlayerRef = mp
    isPrepared = false
    errorMessage = null

    runCatching {
      @Suppress("DEPRECATION")
      mp.setAudioStreamType(AudioManager.STREAM_MUSIC)

      val localPath = item.absolutePath
      if (!localPath.isNullOrBlank() && File(localPath).exists()) {
        FileInputStream(File(localPath)).use { fis ->
          mp.setDataSource(fis.fd)
        }
      } else {
        val uri = Uri.parse(item.uriString)
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
        if (pfd != null) {
          pfd.use { mp.setDataSource(it.fileDescriptor) }
        } else {
          mp.setDataSource(context, uri)
        }
      }

      activeSurface?.let { surf ->
        if (surf.isValid && !isAudioOnly) {
          mp.setSurface(surf)
        }
      }

      mp.isLooping = isLooping
      mp.setVolume(if (isMuted) 0f else 1f, if (isMuted) 0f else 1f)

      mp.setOnVideoSizeChangedListener { _, w, h ->
        if (w > 0 && h > 0) {
          videoWidth = w
          videoHeight = h
        }
      }

      mp.setOnPreparedListener { player ->
        isPrepared = true
        durationMs = player.duration.coerceAtLeast(0)
        if (player.videoWidth > 0 && player.videoHeight > 0) {
          videoWidth = player.videoWidth
          videoHeight = player.videoHeight
        }
        runCatching {
          if (playbackSpeed != 1.0f) {
            player.playbackParams = PlaybackParams().setSpeed(playbackSpeed)
          }
        }
        player.start()
        isPlaying = true
      }

      mp.setOnCompletionListener {
        isPlaying = false
        currentPositionMs = durationMs
        controlsVisible = true
      }

      mp.setOnErrorListener { _, what, extra ->
        errorMessage = "Unable to play media (code $what/$extra)"
        isPlaying = false
        controlsVisible = true
        true
      }

      mp.prepareAsync()
    }.onFailure { err ->
      errorMessage = err.localizedMessage ?: "Failed to open media file."
    }

    onDispose {
      runCatching {
        mp.setSurface(null)
        if (mp.isPlaying) mp.stop()
        mp.release()
      }
      mediaPlayerRef = null
    }
  }

  // Re-bind TextureView Surface whenever available
  LaunchedEffect(activeSurface, mediaPlayerRef, isAudioOnly) {
    val mp = mediaPlayerRef ?: return@LaunchedEffect
    val surf = activeSurface
    if (!isAudioOnly && surf != null && surf.isValid) {
      runCatching { mp.setSurface(surf) }
    }
  }

  // Poll playback progress smoothly
  LaunchedEffect(isPrepared, isPlaying, isScrubbing) {
    while (isPrepared) {
      if (!isScrubbing) {
        mediaPlayerRef?.let { mp ->
          runCatching {
            if (mp.isPlaying) {
              currentPositionMs = mp.currentPosition.coerceAtLeast(0)
              if (durationMs <= 0) durationMs = mp.duration.coerceAtLeast(0)
            }
          }
        }
      }
      delay(180L)
    }
  }

  fun seekBy(deltaMs: Int) {
    val mp = mediaPlayerRef ?: return
    if (!isPrepared) return
    val target = (currentPositionMs + deltaMs).coerceIn(0, durationMs.coerceAtLeast(1))
    currentPositionMs = target
    runCatching { mp.seekTo(target) }
    seekFeedbackText = if (deltaMs > 0) "+10s" else "-10s"
    interactionTick++
  }

  fun togglePlayPause() {
    val mp = mediaPlayerRef ?: return
    if (!isPrepared) return
    runCatching {
      if (mp.isPlaying) {
        mp.pause()
        isPlaying = false
      } else {
        if (currentPositionMs >= durationMs && durationMs > 0) {
          mp.seekTo(0)
          currentPositionMs = 0
        }
        mp.start()
        isPlaying = true
      }
    }
    interactionTick++
  }

  fun toggleFullscreenLandscape() {
    if (isLandscapeActive) {
      forceLandscape = false
      activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
      activity?.window?.decorView?.postDelayed(
        { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR },
        1200L,
      )
    } else {
      forceLandscape = true
    }
    interactionTick++
  }

  fun applySpeed(speed: Float) {
    playbackSpeed = speed
    val mp = mediaPlayerRef ?: return
    if (isPrepared) {
      runCatching {
        val wasPlaying = mp.isPlaying
        mp.playbackParams = PlaybackParams().setSpeed(speed)
        if (!wasPlaying) mp.pause()
      }
    }
    interactionTick++
  }

  BoxWithConstraints(
    modifier =
      Modifier.fillMaxSize()
        .zIndex(50f)
        .background(Color.Black)
        .pointerInput(isControlsLocked) {
          detectTapGestures(
            onTap = {
              controlsVisible = !controlsVisible
              showSpeedBar = false
              interactionTick++
            },
            onDoubleTap = { offset ->
              if (!isControlsLocked) {
                if (offset.x < size.width / 2f) {
                  seekBy(-10_000)
                } else {
                  seekBy(10_000)
                }
              }
            },
          )
        }
  ) {
    val containerWidth = maxWidth
    val containerHeight = maxHeight

    // 1. Video or Audio Surface Viewport
    Box(
      modifier = Modifier.fillMaxSize().clipToBounds(),
      contentAlignment = Alignment.Center,
    ) {
      if (errorMessage != null) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          modifier = Modifier.padding(24.dp),
        ) {
          Text(
            text = errorMessage.orEmpty(),
            color = Color(0xFFFF8A80),
            style = MaterialTheme.typography.bodyLarge,
          )
        }
      } else if (isAudioOnly) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          Box(
            modifier =
              Modifier.size(148.dp)
                .clip(CircleShape)
                .background(
                  Brush.radialGradient(
                    colors = listOf(YouTubeRed.copy(alpha = 0.35f), Color(0xFF1A1A1A))
                  )
                ),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.MusicNote,
              contentDescription = null,
              tint = YouTubeRed,
              modifier = Modifier.size(72.dp),
            )
          }
          Spacer(modifier = Modifier.height(16.dp))
          Text(
            text = item.name,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 32.dp),
          )
        }
      } else {
        val videoAspect =
          if (videoHeight > 0 && videoWidth > 0) videoWidth.toFloat() / videoHeight.toFloat()
          else 16f / 9f
        val screenAspect =
          if (containerHeight.value > 0f) containerWidth.value / containerHeight.value else 16f / 9f

        val (targetW, targetH) =
          when (scaleMode) {
            VideoScaleMode.STRETCH -> containerWidth to containerHeight
            VideoScaleMode.CROP -> {
              if (videoAspect > screenAspect) {
                (containerHeight * videoAspect) to containerHeight
              } else {
                containerWidth to (containerWidth / videoAspect)
              }
            }
            VideoScaleMode.FIT -> {
              if (videoAspect > screenAspect) {
                containerWidth to (containerWidth / videoAspect)
              } else {
                (containerHeight * videoAspect) to containerHeight
              }
            }
          }

        AndroidView(
          factory = { ctx ->
            TextureView(ctx).apply {
              isOpaque = false
              keepScreenOn = true
              surfaceTextureListener =
                object : TextureView.SurfaceTextureListener {
                  override fun onSurfaceTextureAvailable(
                    surfaceTexture: SurfaceTexture,
                    width: Int,
                    height: Int,
                  ) {
                    val surf = Surface(surfaceTexture)
                    activeSurface = surf
                    mediaPlayerRef?.let { mp -> runCatching { mp.setSurface(surf) } }
                  }

                  override fun onSurfaceTextureSizeChanged(
                    surfaceTexture: SurfaceTexture,
                    width: Int,
                    height: Int,
                  ) {}

                  override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                    mediaPlayerRef?.let { mp -> runCatching { mp.setSurface(null) } }
                    activeSurface?.release()
                    activeSurface = null
                    return true
                  }

                  override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {}
                }
            }
          },
          modifier = Modifier.size(targetW, targetH),
        )
      }

      if (!isPrepared && errorMessage == null) {
        CircularProgressIndicator(
          color = YouTubeRed,
          modifier = Modifier.size(44.dp),
        )
      }

      // Double-tap seek feedback pill
      AnimatedVisibility(
        visible = seekFeedbackText != null,
        enter = fadeIn(),
        exit = fadeOut(),
      ) {
        Surface(
          shape = RoundedCornerShape(24.dp),
          color = Color.Black.copy(alpha = 0.78f),
          border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
        ) {
          Text(
            text = seekFeedbackText.orEmpty(),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
          )
        }
      }
    }

    // 2. Locked Controls Mode
    AnimatedVisibility(
      visible = controlsVisible && isControlsLocked,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 16.dp),
    ) {
      Surface(
        onClick = {
          isControlsLocked = false
          interactionTick++
        },
        shape = RoundedCornerShape(24.dp),
        color = Color.Black.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, YouTubeRed),
        modifier = Modifier.testTag("unlock_controls_button"),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.LockOpen,
            contentDescription = "Unlock controls",
            tint = YouTubeRed,
            modifier = Modifier.size(20.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "Unlock",
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }

    // 3. Redesigned Custom Overlay Controls (Top bar, Center Play/Pause & Seek, Bottom Seek & Fullscreen)
    AnimatedVisibility(
      visible = controlsVisible && !isControlsLocked,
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
                    Color.Black.copy(alpha = 0.80f),
                    Color.Black.copy(alpha = 0.20f),
                    Color.Black.copy(alpha = 0.20f),
                    Color.Black.copy(alpha = 0.86f),
                  )
              )
            )
      ) {
        // TOP BAR
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .align(Alignment.TopCenter)
              .statusBarsPadding()
              .padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag("close_offline_player"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = "Close player",
              tint = Color.White,
            )
          }

          Text(
            text = item.name,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
          )

          IconButton(
            onClick = { onOpenInOverlay(item, currentPositionMs) },
            modifier = Modifier.testTag("offline_player_overlay_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.PictureInPictureAlt,
              contentDescription = "Open in floating overlay",
              tint = Color.White,
            )
          }

          IconButton(
            onClick = { controlsVisible = false },
            modifier = Modifier.testTag("hide_controls_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.VisibilityOff,
              contentDescription = "Hide controls",
              tint = Color.White,
            )
          }

          IconButton(
            onClick = {
              isControlsLocked = true
              showSpeedBar = false
            },
            modifier = Modifier.testTag("lock_controls_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = "Lock controls",
              tint = Color.White,
            )
          }

          IconButton(
            onClick = ::toggleFullscreenLandscape,
            modifier = Modifier.testTag("toggle_landscape_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.ScreenRotation,
              contentDescription = "Toggle landscape mode",
              tint = if (isLandscapeActive) YouTubeRed else Color.White,
            )
          }
        }

        // CENTER OVERLAY CONTROLS: Previous, Seek -10s, Play/Pause, Seek +10s, Next
        Row(
          modifier = Modifier.align(Alignment.Center),
          horizontalArrangement = Arrangement.spacedBy(20.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (playlist.size > 1) {
            Surface(
              onClick = { if (hasPrevious) onSelectItem(playlist[currentIndex - 1]) },
              enabled = hasPrevious,
              shape = CircleShape,
              color = Color.Black.copy(alpha = 0.45f),
              modifier = Modifier.size(48.dp),
            ) {
              Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                  imageVector = Icons.Rounded.SkipPrevious,
                  contentDescription = "Previous video",
                  tint = if (hasPrevious) Color.White else Color.White.copy(alpha = 0.3f),
                  modifier = Modifier.size(28.dp),
                )
              }
            }
          }

          Surface(
            onClick = { seekBy(-10_000) },
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.size(52.dp).testTag("offline_player_seek_backward"),
          ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
              Icon(
                imageVector = Icons.Rounded.Replay10,
                contentDescription = "Rewind 10 seconds",
                tint = Color.White,
                modifier = Modifier.size(28.dp),
              )
            }
          }

          Surface(
            onClick = ::togglePlayPause,
            shape = CircleShape,
            color = YouTubeRed,
            shadowElevation = 10.dp,
            modifier = Modifier.size(68.dp).testTag("offline_player_play_pause"),
          ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
              Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier.size(38.dp),
              )
            }
          }

          Surface(
            onClick = { seekBy(10_000) },
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.size(52.dp).testTag("offline_player_seek_forward"),
          ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
              Icon(
                imageVector = Icons.Rounded.Forward10,
                contentDescription = "Forward 10 seconds",
                tint = Color.White,
                modifier = Modifier.size(28.dp),
              )
            }
          }

          if (playlist.size > 1) {
            Surface(
              onClick = { if (hasNext) onSelectItem(playlist[currentIndex + 1]) },
              enabled = hasNext,
              shape = CircleShape,
              color = Color.Black.copy(alpha = 0.45f),
              modifier = Modifier.size(48.dp),
            ) {
              Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                  imageVector = Icons.Rounded.SkipNext,
                  contentDescription = "Next video",
                  tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.3f),
                  modifier = Modifier.size(28.dp),
                )
              }
            }
          }
        }

        // BOTTOM SEEK & FULLSCREEN OVERLAY
        Column(
          modifier =
            Modifier.fillMaxWidth()
              .align(Alignment.BottomCenter)
              .navigationBarsPadding()
              .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { interactionTick++ },
              )
              .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
          AnimatedVisibility(visible = showSpeedBar) {
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .horizontalScroll(rememberScrollState())
                  .padding(bottom = 6.dp)
                  .testTag("playback_speed_overlay_row"),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              listOf(
                0.5f to "0.5x",
                0.75f to "0.75x",
                1.0f to "1x",
                1.25f to "1.25x",
                1.5f to "1.5x",
                2.0f to "2x",
              ).forEach { (spd, label) ->
                FilterChip(
                  selected = playbackSpeed == spd,
                  onClick = { applySpeed(spd) },
                  label = { Text(label, color = Color.White, fontWeight = FontWeight.SemiBold) },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      containerColor = Color.Black.copy(alpha = 0.65f),
                      selectedContainerColor = YouTubeRed,
                    ),
                  modifier = Modifier.testTag("speed_chip_$label"),
                )
              }
            }
          }

          val displayPos = if (isScrubbing) scrubPositionMs else currentPositionMs

          AnimatedVisibility(
            visible = isScrubbing,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp),
          ) {
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = YouTubeRed,
            ) {
              Text(
                text = formatDurationMs(scrubPositionMs),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              )
            }
          }

          Slider(
            value =
              if (durationMs > 0) (displayPos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
              else 0f,
            onValueChange = { frac ->
              isScrubbing = true
              scrubPositionMs = (frac * durationMs).toInt()
              interactionTick++
            },
            onValueChangeFinished = {
              currentPositionMs = scrubPositionMs
              runCatching { mediaPlayerRef?.seekTo(scrubPositionMs) }
              isScrubbing = false
              interactionTick++
            },
            colors =
              SliderDefaults.colors(
                thumbColor = YouTubeRed,
                activeTrackColor = YouTubeRed,
                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
              ),
            modifier = Modifier.fillMaxWidth().height(28.dp).testTag("offline_player_seek_slider"),
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = Color.Black.copy(alpha = 0.45f),
            ) {
              Text(
                text = "${formatDurationMs(displayPos)} / ${formatDurationMs(durationMs)}",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              )
            }

            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              IconButton(
                onClick = {
                  isMuted = !isMuted
                  val vol = if (isMuted) 0f else 1f
                  runCatching { mediaPlayerRef?.setVolume(vol, vol) }
                  interactionTick++
                }
              ) {
                Icon(
                  imageVector =
                    if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff
                    else Icons.AutoMirrored.Rounded.VolumeUp,
                  contentDescription = if (isMuted) "Unmute" else "Mute",
                  tint = if (isMuted) YouTubeRed else Color.White,
                  modifier = Modifier.size(22.dp),
                )
              }

              IconButton(
                onClick = {
                  isLooping = !isLooping
                  runCatching { mediaPlayerRef?.isLooping = isLooping }
                  interactionTick++
                }
              ) {
                Icon(
                  imageVector = if (isLooping) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                  contentDescription = "Toggle loop",
                  tint = if (isLooping) YouTubeRed else Color.White,
                  modifier = Modifier.size(22.dp),
                )
              }

              Surface(
                onClick = {
                  showSpeedBar = !showSpeedBar
                  interactionTick++
                },
                shape = RoundedCornerShape(12.dp),
                color =
                  if (playbackSpeed != 1.0f || showSpeedBar) YouTubeRed
                  else Color.Black.copy(alpha = 0.45f),
                modifier = Modifier.testTag("offline_player_speed_button"),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = "Playback speed",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(4.dp))
                  val speedLabel =
                    when (playbackSpeed) {
                      1.0f -> "1x"
                      2.0f -> "2x"
                      else -> "${playbackSpeed}x"
                    }
                  Text(
                    text = speedLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }

              if (!isAudioOnly) {
                IconButton(
                  onClick = {
                    val entries = VideoScaleMode.entries
                    scaleMode = entries[(scaleMode.ordinal + 1) % entries.size]
                    interactionTick++
                  },
                  modifier = Modifier.testTag("aspect_ratio_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.AspectRatio,
                    contentDescription = "Resize mode: ${scaleMode.label}",
                    tint = if (scaleMode != VideoScaleMode.FIT) YouTubeRed else Color.White,
                    modifier = Modifier.size(22.dp),
                  )
                }
              }

              IconButton(
                onClick = ::toggleFullscreenLandscape,
                modifier = Modifier.testTag("bottom_fullscreen_landscape_button"),
              ) {
                Icon(
                  imageVector =
                    if (isLandscapeActive) Icons.Rounded.FullscreenExit
                    else Icons.Rounded.Fullscreen,
                  contentDescription =
                    if (isLandscapeActive) "Exit fullscreen" else "Enter fullscreen",
                  tint = Color.White,
                  modifier = Modifier.size(26.dp),
                )
              }
            }
          }
        }
      }
    }
  }
}

private fun formatDurationMs(ms: Int): String {
  val totalSec = (ms / 1000).coerceAtLeast(0)
  val hours = totalSec / 3600
  val mins = (totalSec % 3600) / 60
  val secs = totalSec % 60
  return if (hours > 0) {
    String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
  } else {
    String.format(Locale.US, "%d:%02d", mins, secs)
  }
}
