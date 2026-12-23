package com.frostysys.youtube.re.playback

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.frostysys.youtube.re.MainActivity
import com.frostysys.youtube.re.R
import com.frostysys.youtube.re.model.PlaybackState
import com.frostysys.youtube.re.model.SavedDownloadItem
import com.frostysys.youtube.re.webview.BackgroundPlayWebView
import com.frostysys.youtube.re.webview.SharedWebViewHost
import com.frostysys.youtube.re.webview.YouTubeJsBridge
import com.frostysys.youtube.re.webview.YouTubeOptimizationScripts
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Modern system-level floating video player built on [WindowManager] (`SYSTEM_ALERT_WINDOW`).
 *
 * - Supports interactive pinch-to-resize ([ScaleGestureDetector]), smooth drag positioning,
 *   rounded corners, and modern custom Material-Rounded vector icons.
 * - Supports both Custom Floating Controls mode and Native YouTube Controls mode (for subtitles,
 *   quality, and native player controls; tapping YouTube's fullscreen button opens the app
 *   directly in fullscreen).
 * - Supports privacy-enhanced No-Cookie YouTube embeds (`youtube-nocookie.com`) and offline
 *   local media playback via [TextureView] + [MediaPlayer].
 */
class FloatingOverlayService : Service() {

  companion object {
    const val ACTION_START_WEB = "com.frostysys.youtube.re.overlay.START_WEB"
    const val ACTION_START_LOCAL = "com.frostysys.youtube.re.overlay.START_LOCAL"
    const val ACTION_HIDE_FOR_APP_RETURN = "com.frostysys.youtube.re.overlay.HIDE_FOR_APP_RETURN"
    const val ACTION_STOP_ALL = "com.frostysys.youtube.re.overlay.STOP_ALL"
    const val ACTION_AUDIO_ONLY = "com.frostysys.youtube.re.overlay.AUDIO_ONLY"

    const val EXTRA_VIDEO_ID = "extra_video_id"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_WATCH_URL = "extra_watch_url"
    const val EXTRA_IS_SHORTS = "extra_is_shorts"
    const val EXTRA_VIDEO_WIDTH = "extra_video_width"
    const val EXTRA_VIDEO_HEIGHT = "extra_video_height"
    const val EXTRA_FORCE_YOUT_DASH = "extra_force_yout_dash"
    const val EXTRA_AUTO_RESUME = "extra_auto_resume"
    const val EXTRA_USE_CUSTOM_CONTROLS = "extra_use_custom_controls"
    const val EXTRA_SHOW_NEXT_PREV = "extra_show_next_prev"
    const val EXTRA_DEFAULT_VIDEO_SIZE_PCT = "extra_default_video_size_pct"
    const val EXTRA_DEFAULT_SHORTS_SIZE_PCT = "extra_default_shorts_size_pct"

    const val EXTRA_LOCAL_URI = "extra_local_uri"
    const val EXTRA_LOCAL_PATH = "extra_local_path"
    const val EXTRA_LOCAL_START_MS = "extra_local_start_ms"

    const val EXTRA_EXPAND_LOCAL_URI = "extra_expand_local_uri"
    const val EXTRA_EXPAND_LOCAL_POS_MS = "extra_expand_local_pos_ms"
    const val EXTRA_ENTER_FULLSCREEN = "extra_enter_fullscreen"

    private val _isOverlayRunning = MutableStateFlow(false)
    val isOverlayRunning: StateFlow<Boolean> = _isOverlayRunning.asStateFlow()

    @Volatile private var activeInstance: FloatingOverlayService? = null

    fun unwrapJsJsonString(raw: String?): String? {
      if (raw.isNullOrBlank() || raw == "null" || raw == "undefined") return null
      val trimmed = raw.trim()
      if (!(trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length >= 2)) {
        return trimmed
      }
      val inner = trimmed.substring(1, trimmed.length - 1)
      val sb = StringBuilder(inner.length)
      var i = 0
      while (i < inner.length) {
        val c = inner[i]
        if (c == '\\' && i + 1 < inner.length) {
          when (val next = inner[i + 1]) {
            '"' -> { sb.append('"'); i += 2 }
            '\\' -> { sb.append('\\'); i += 2 }
            '/' -> { sb.append('/'); i += 2 }
            'n' -> { sb.append('\n'); i += 2 }
            'r' -> { sb.append('\r'); i += 2 }
            't' -> { sb.append('\t'); i += 2 }
            'u' -> {
              if (i + 5 < inner.length) {
                val hex = inner.substring(i + 2, i + 6).toIntOrNull(16)
                if (hex != null) {
                  sb.append(hex.toChar())
                  i += 6
                } else {
                  sb.append(next); i += 2
                }
              } else {
                sb.append(next); i += 2
              }
            }
            else -> { sb.append(next); i += 2 }
          }
        } else {
          sb.append(c)
          i++
        }
      }
      return sb.toString()
    }

    fun decodeJsJsonObject(raw: String?): JSONObject? {
      val unwrapped = unwrapJsJsonString(raw) ?: return null
      return runCatching { JSONObject(unwrapped) }.getOrNull()
    }

    fun startWebOverlay(
      context: Context,
      videoId: String,
      title: String,
      watchUrl: String,
      isShorts: Boolean,
      videoWidth: Int,
      videoHeight: Int,
      forceYoutDash: Boolean,
      autoResume: Boolean = true,
      useCustomControls: Boolean = true,
      showNextPrev: Boolean = false,
      defaultVideoSizePercent: Int = 78,
      defaultShortsSizePercent: Int = 44,
    ) {
      val intent =
        Intent(context, FloatingOverlayService::class.java).apply {
          action = ACTION_START_WEB
          putExtra(EXTRA_VIDEO_ID, videoId)
          putExtra(EXTRA_TITLE, title)
          putExtra(EXTRA_WATCH_URL, watchUrl)
          putExtra(EXTRA_IS_SHORTS, isShorts)
          putExtra(EXTRA_VIDEO_WIDTH, videoWidth)
          putExtra(EXTRA_VIDEO_HEIGHT, videoHeight)
          putExtra(EXTRA_FORCE_YOUT_DASH, forceYoutDash)
          putExtra(EXTRA_AUTO_RESUME, autoResume)
          putExtra(EXTRA_USE_CUSTOM_CONTROLS, useCustomControls)
          putExtra(EXTRA_SHOW_NEXT_PREV, showNextPrev)
          putExtra(EXTRA_DEFAULT_VIDEO_SIZE_PCT, defaultVideoSizePercent.coerceIn(45, 95))
          putExtra(EXTRA_DEFAULT_SHORTS_SIZE_PCT, defaultShortsSizePercent.coerceIn(30, 82))
        }
      startServiceCompat(context, intent)
    }

    fun startLocalOverlay(
      context: Context,
      item: SavedDownloadItem,
      startPositionMs: Int = 0,
      defaultVideoSizePercent: Int = 78,
      defaultShortsSizePercent: Int = 44,
    ) {
      val intent =
        Intent(context, FloatingOverlayService::class.java).apply {
          action = ACTION_START_LOCAL
          putExtra(EXTRA_TITLE, item.name)
          putExtra(EXTRA_LOCAL_URI, item.uriString)
          putExtra(EXTRA_LOCAL_PATH, item.absolutePath)
          putExtra(EXTRA_LOCAL_START_MS, startPositionMs)
          putExtra(EXTRA_DEFAULT_VIDEO_SIZE_PCT, defaultVideoSizePercent.coerceIn(45, 95))
          putExtra(EXTRA_DEFAULT_SHORTS_SIZE_PCT, defaultShortsSizePercent.coerceIn(30, 82))
        }
      startServiceCompat(context, intent)
    }

    fun hideOverlayForAppReturn(context: Context) {
      val inst = activeInstance
      if (inst != null) {
        inst.returnToAppAndStop()
      } else {
        SharedWebViewHost.reattachToMainContainerIfAvailable(context)
        _isOverlayRunning.value = false
      }
    }

    fun stopAll(context: Context) {
      val inst = activeInstance
      if (inst != null) {
        inst.stopEverythingAndShutdown()
      } else {
        SharedWebViewHost.reattachToMainContainerIfAvailable(context)
        _isOverlayRunning.value = false
        BackgroundMediaController.cancelNotification(context)
      }
    }

    fun handleTransportPlayPause(): Boolean {
      val inst = activeInstance ?: return false
      inst.mainHandler.post { inst.togglePlayPause() }
      return true
    }

    fun handleTransportNext(): Boolean {
      val inst = activeInstance ?: return false
      inst.mainHandler.post { inst.triggerNextVideo() }
      return true
    }

    fun handleTransportPrev(): Boolean {
      val inst = activeInstance ?: return false
      inst.mainHandler.post { inst.triggerPrevVideo() }
      return true
    }

    fun handleTransportStop(): Boolean {
      val inst = activeInstance ?: return false
      inst.mainHandler.post { inst.stopEverythingAndShutdown() }
      return true
    }

    private fun startServiceCompat(context: Context, intent: Intent) {
      runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          ContextCompat.startForegroundService(context, intent)
        } else {
          context.startService(intent)
        }
      }
    }
  }

  private enum class OverlayMode {
    WEB_REPARENTED,
    WEB_NO_COOKIE,
    LOCAL_MEDIA,
  }

  private lateinit var windowManager: WindowManager
  private val mainHandler = Handler(Looper.getMainLooper())

  private var rootOverlayView: FrameLayout? = null
  private var videoHostFrame: FrameLayout? = null
  private var hudContainer: FrameLayout? = null
  private var titleTextView: TextView? = null
  private var timeTextView: TextView? = null
  private var playPauseIcon: ImageView? = null
  private var progressBar: ProgressBar? = null
  private var scaleBadgeView: TextView? = null
  private var windowParams: WindowManager.LayoutParams? = null

  private var mode: OverlayMode = OverlayMode.WEB_REPARENTED
  private var isAudioOnly: Boolean = false
  private var isShorts: Boolean = false
  private var videoAspectRatio: Float = 16f / 9f
  private var useCustomControls: Boolean = true
  private var showNextPrevControls: Boolean = false
  private var defaultVideoSizePercent: Int = 78
  private var defaultShortsSizePercent: Int = 44
  private var userPinchedWidthPx: Int? = null
  private var baseDefaultWidthPx: Int = 0
  private var hudVisible: Boolean = true

  private var activeTitle: String = "YouTube!"
  private var activeAuthor: String = ""
  private var activeVideoId: String = ""
  private var activeWatchUrl: String = ""
  private var isCurrentlyPlaying: Boolean = true
  private var userExplicitlyPaused: Boolean = false
  private var lastAutoRecoveryAtMs: Long = 0L
  private var consecutivePausedPolls: Int = 0
  private var dedicatedOverlayWebView: BackgroundPlayWebView? = null

  // Local playback state
  private var localMediaPlayer: MediaPlayer? = null
  private var localTextureView: TextureView? = null
  private var localUriString: String = ""
  private var localAbsolutePath: String? = null
  private var localStartPositionMs: Int = 0
  private var localIsPrepared: Boolean = false

  private val hideHudRunnable = Runnable {
    if (isCurrentlyPlaying && useCustomControls) {
      setHudVisible(false)
    }
  }

  private val hideScaleBadgeRunnable = Runnable {
    scaleBadgeView?.animate()?.alpha(0f)?.setDuration(220L)?.withEndAction {
      scaleBadgeView?.visibility = View.GONE
    }?.start()
  }

  private val autoResumeRunnables = mutableListOf<Runnable>()

  private val tickerRunnable =
    object : Runnable {
      override fun run() {
        pollAndSyncLiveState()
        mainHandler.postDelayed(this, 500L)
      }
    }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    activeInstance = this
    windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    _isOverlayRunning.value = true
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val action = intent?.action
    when (action) {
      ACTION_HIDE_FOR_APP_RETURN -> {
        returnToAppAndStop()
        return START_NOT_STICKY
      }
      ACTION_STOP_ALL -> {
        stopEverythingAndShutdown()
        return START_NOT_STICKY
      }
      ACTION_AUDIO_ONLY -> {
        enterAudioOnlyMode()
        return START_STICKY
      }
    }

    promoteToForeground()

    if (!OverlayPermissionHelper.canDrawOverlays(this)) {
      Toast.makeText(
        this,
        "Enable \"Display over other apps\" in Settings to show floating video",
        Toast.LENGTH_SHORT,
      ).show()
      stopSelf()
      return START_NOT_STICKY
    }

    cancelAutoResumeChecks()
    userPinchedWidthPx = null

    when (action) {
      ACTION_START_LOCAL -> {
        activeTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Downloaded Video" }
        activeAuthor = "Downloaded Video"
        localUriString = intent.getStringExtra(EXTRA_LOCAL_URI).orEmpty()
        localAbsolutePath = intent.getStringExtra(EXTRA_LOCAL_PATH)
        localStartPositionMs = intent.getIntExtra(EXTRA_LOCAL_START_MS, 0)
        isShorts = false
        videoAspectRatio = 16f / 9f
        useCustomControls = true
        showNextPrevControls = false
        defaultVideoSizePercent = intent.getIntExtra(EXTRA_DEFAULT_VIDEO_SIZE_PCT, 78).coerceIn(45, 95)
        defaultShortsSizePercent = intent.getIntExtra(EXTRA_DEFAULT_SHORTS_SIZE_PCT, 44).coerceIn(30, 82)
        isCurrentlyPlaying = true
        userExplicitlyPaused = false
        mode = OverlayMode.LOCAL_MEDIA
        isAudioOnly = false
        showVisualOverlay()
      }
      ACTION_START_WEB, null -> {
        activeVideoId = intent?.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
        activeTitle = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "YouTube!" }
        activeAuthor = BackgroundMediaController.latestPlayback.author
        activeWatchUrl = intent?.getStringExtra(EXTRA_WATCH_URL).orEmpty()
        isShorts = intent?.getBooleanExtra(EXTRA_IS_SHORTS, false) ?: false
        val w = intent?.getIntExtra(EXTRA_VIDEO_WIDTH, if (isShorts) 9 else 16) ?: 16
        val h = intent?.getIntExtra(EXTRA_VIDEO_HEIGHT, if (isShorts) 16 else 9) ?: 9
        val forceNoCookie = intent?.getBooleanExtra(EXTRA_FORCE_YOUT_DASH, false) ?: false
        val autoResume = intent?.getBooleanExtra(EXTRA_AUTO_RESUME, true) ?: true
        useCustomControls = intent?.getBooleanExtra(EXTRA_USE_CUSTOM_CONTROLS, true) ?: true
        showNextPrevControls = intent?.getBooleanExtra(EXTRA_SHOW_NEXT_PREV, false) ?: false
        defaultVideoSizePercent =
          (intent?.getIntExtra(EXTRA_DEFAULT_VIDEO_SIZE_PCT, 78) ?: 78).coerceIn(45, 95)
        defaultShortsSizePercent =
          (intent?.getIntExtra(EXTRA_DEFAULT_SHORTS_SIZE_PCT, 44) ?: 44).coerceIn(30, 82)
        isCurrentlyPlaying = autoResume
        userExplicitlyPaused = !autoResume
        lastAutoRecoveryAtMs = 0L
        consecutivePausedPolls = 0
        videoAspectRatio =
          YouTubeOptimizationScripts.computeVideoAspectRatio(
            isShorts = isShorts,
            videoWidth = w,
            videoHeight = h,
          )
        mode =
          if (forceNoCookie || SharedWebViewHost.getWebViewOrNull() == null) {
            OverlayMode.WEB_NO_COOKIE
          } else {
            OverlayMode.WEB_REPARENTED
          }
        isAudioOnly = false
        showVisualOverlay()
      }
    }

    mainHandler.removeCallbacks(tickerRunnable)
    mainHandler.postDelayed(tickerRunnable, 350L)
    return START_STICKY
  }

  private fun promoteToForeground() {
    val notification = BackgroundMediaController.buildForegroundNotification(this)
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ServiceCompat.startForeground(
          this,
          BackgroundMediaController.NOTIFICATION_ID,
          notification,
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
      } else {
        startForeground(BackgroundMediaController.NOTIFICATION_ID, notification)
      }
    }
  }

  private fun overlayWindowType(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
      @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
    }

  private fun computeBoundsForWidth(desiredWidthPx: Int): Pair<Int, Int> {
    val dm = resources.displayMetrics
    val screenW = dm.widthPixels
    val screenH = dm.heightPixels
    val vertical = isShorts || videoAspectRatio < 0.85f
    val minW = if (vertical) dp(128) else dp(164)
    val (maxWFrac, maxHFrac) = YouTubeOptimizationScripts.overlayMaxFractions(vertical)
    val maxW = (screenW * maxWFrac).roundToInt().coerceAtLeast(if (vertical) dp(196) else dp(220))
    val maxH = (screenH * maxHFrac).roundToInt()
    val ratio = if (vertical) videoAspectRatio.coerceIn(0.45f, 0.82f) else videoAspectRatio.coerceIn(1.22f, 2.25f)

    var w = desiredWidthPx.coerceIn(minW, maxW)
    var h = (w / ratio).roundToInt()
    if (h > maxH) {
      h = maxH
      w = (h * ratio).roundToInt().coerceIn(minW, maxW)
    }
    return w to h.coerceAtLeast(dp(100))
  }

  private fun computeWindowDimensions(): Pair<Int, Int> {
    val dm = resources.displayMetrics
    val screenW = dm.widthPixels
    val screenH = dm.heightPixels
    val isDeviceLandscape = screenW > screenH
    val vertical = isShorts || videoAspectRatio < 0.85f

    val defaultFraction =
      YouTubeOptimizationScripts.computeDefaultOverlayWidthFraction(
        vertical = vertical,
        isDeviceLandscape = isDeviceLandscape,
        videoDefaultPercent = defaultVideoSizePercent,
        shortsDefaultPercent = defaultShortsSizePercent,
      )
    val defaultW = (screenW * defaultFraction).roundToInt()
    baseDefaultWidthPx = computeBoundsForWidth(defaultW).first

    val targetW = userPinchedWidthPx ?: defaultW
    return computeBoundsForWidth(targetW)
  }

  private fun showVisualOverlay() {
    removeCurrentWindowViewOnly()
    releaseDedicatedWebView()
    if (mode != OverlayMode.LOCAL_MEDIA) {
      releaseLocalMediaPlayer()
    }

    val (wPx, hPx) = computeWindowDimensions()
    val dm = resources.displayMetrics
    val marginPx = dp(12)
    val initialX = (dm.widthPixels - wPx - marginPx).coerceAtLeast(marginPx)
    val initialY =
      if (dm.widthPixels > dm.heightPixels) {
        ((dm.heightPixels - hPx) / 2).coerceAtLeast(dp(24))
      } else {
        (dm.heightPixels - hPx - dp(96)).coerceAtLeast(dp(48))
      }

    val params =
      WindowManager.LayoutParams(
        wPx,
        hPx,
        overlayWindowType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = initialX
        y = initialY
      }
    windowParams = params

    val root = buildOverlayViewTree()
    rootOverlayView = root

    attachMediaSourceToHost()

    runCatching { windowManager.addView(root, params) }
      .onFailure {
        Toast.makeText(this, "Could not open floating overlay", Toast.LENGTH_SHORT).show()
        returnToAppAndStop()
        return
      }

    if (mode == OverlayMode.WEB_REPARENTED) {
      val liveWv = SharedWebViewHost.getWebViewOrNull()
      if (liveWv != null) {
        liveWv.onResume()
        liveWv.resumeTimers()
        applyOverlayWebLayoutAndResumeGuard(liveWv)
      }
    }

    if (useCustomControls || mode == OverlayMode.LOCAL_MEDIA) {
      setHudVisible(true, animate = false)
      updatePlayPauseIcon(isCurrentlyPlaying)
      if (isCurrentlyPlaying) {
        scheduleAutoHideHud()
      }
    }
  }

  private fun applyOverlayWebLayoutAndResumeGuard(wv: BackgroundPlayWebView) {
    val keepNative = !useCustomControls && mode != OverlayMode.LOCAL_MEDIA
    SharedWebViewHost.overlayKeepNativeControls = keepNative
    SharedWebViewHost.onOverlayNativeFullscreenCallback = {
      mainHandler.post { expandBackToApp(enterFullscreen = true) }
    }
    val script =
      if (!userExplicitlyPaused) {
        "if (window.__ytLiteSetPipMode) window.__ytLiteSetPipMode(true, $keepNative); " +
          "if (window.__ytLiteProtectOverlayPlayback) window.__ytLiteProtectOverlayPlayback(3200);"
      } else {
        "if (window.__ytLiteSetPipMode) window.__ytLiteSetPipMode(true, $keepNative); " +
          "if (window.__ytLiteGetState) window.__ytLiteGetState();"
      }
    wv.post {
      wv.onResume()
      wv.resumeTimers()
      wv.evaluateJavascript(script) { raw -> applyWebStateJson(raw) }
    }

    if (!userExplicitlyPaused) {
      cancelAutoResumeChecks()
      listOf(200L, 560L, 1100L).forEach { delayMs ->
        val r = Runnable {
          if (userExplicitlyPaused || activeInstance !== this) return@Runnable
          val target = activeWebView() ?: return@Runnable
          target.onResume()
          target.resumeTimers()
          target.evaluateJavascript(
            "if (window.__ytLiteSetPipMode) window.__ytLiteSetPipMode(true, $keepNative); " +
              "if (window.__ytLiteProtectOverlayPlayback) window.__ytLiteProtectOverlayPlayback(2000);",
          ) { raw ->
            applyWebStateJson(raw)
          }
        }
        autoResumeRunnables.add(r)
        mainHandler.postDelayed(r, delayMs)
      }
    }
  }

  private fun cancelAutoResumeChecks() {
    autoResumeRunnables.forEach { mainHandler.removeCallbacks(it) }
    autoResumeRunnables.clear()
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun buildOverlayViewTree(): FrameLayout {
    val cornerRadiusPx = dp(22).toFloat()

    val root =
      FrameLayout(this).apply {
        background =
          GradientDrawable().apply {
            setColor(Color.parseColor("#0B0B0D"))
            cornerRadius = cornerRadiusPx
            setStroke(dp(1), Color.parseColor("#38FFFFFF"))
          }
        elevation = dp(14).toFloat()
        outlineProvider =
          object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
              outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
            }
          }
        clipToOutline = true
      }

    val videoHost =
      FrameLayout(this).apply {
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )
        setBackgroundColor(Color.BLACK)
      }
    videoHostFrame = videoHost
    root.addView(videoHost)

    val nativeControlsMode = !useCustomControls && mode != OverlayMode.LOCAL_MEDIA

    if (nativeControlsMode) {
      buildNativeControlsChrome(root)
    } else {
      buildCustomModernHud(root)
    }

    // Live interactive scale indicator pill shown during pinch-to-resize
    val badge =
      TextView(this).apply {
        text = "100%"
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(12), dp(5), dp(12), dp(5))
        background =
          GradientDrawable().apply {
            setColor(Color.parseColor("#CC141418"))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.parseColor("#55FFFFFF"))
          }
        visibility = View.GONE
        alpha = 0f
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
          )
      }
    scaleBadgeView = badge
    root.addView(badge)

    return root
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun buildNativeControlsChrome(root: FrameLayout) {
    // Sleek compact top drag/pinch/action bar so YouTube's own controls & subtitles below stay 100% interactive
    val topBar =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(4), dp(6), dp(4))
        background =
          GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#CC0A0A0C"), Color.parseColor("#000A0A0C")),
          )
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(36),
            Gravity.TOP,
          )
      }
    attachDragPinchTouchListener(topBar, toggleHudOnTap = false)

    // Subtle pill grab indicator
    val dragPill =
      View(this).apply {
        background =
          GradientDrawable().apply {
            setColor(Color.parseColor("#77FFFFFF"))
            cornerRadius = dp(3).toFloat()
          }
        layoutParams =
          LinearLayout.LayoutParams(dp(26), dp(4)).apply {
            marginEnd = dp(8)
          }
      }
    topBar.addView(dragPill)

    val titleTv =
      TextView(this).apply {
        text = activeTitle
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
      }
    titleTextView = titleTv
    topBar.addView(titleTv)

    topBar.addView(
      createModernIconButton(
        iconRes = R.drawable.ic_overlay_headphones,
        desc = "Background audio only",
        sizeDp = 30,
      ) {
        enterAudioOnlyMode()
      }
    )

    topBar.addView(
      createModernIconButton(
        iconRes = R.drawable.ic_overlay_fullscreen,
        desc = "Open in fullscreen",
        sizeDp = 30,
      ) {
        expandBackToApp(enterFullscreen = true)
      }
    )

    topBar.addView(
      createModernIconButton(
        iconRes = R.drawable.ic_overlay_close,
        desc = "Close overlay",
        sizeDp = 30,
      ) {
        stopEverythingAndShutdown()
      }
    )
    root.addView(topBar)

    // Subtle bottom-right interactive resize handle for single-finger drag resize in Native Controls mode
    val resizeGrip =
      ImageView(this).apply {
        setImageResource(R.drawable.ic_overlay_resize)
        contentDescription = "Drag to resize overlay"
        setColorFilter(Color.parseColor("#CCFFFFFF"))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(5)
        setPadding(pad, pad, pad, pad)
        background =
          GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#77101014"))
          }
        layoutParams =
          FrameLayout.LayoutParams(dp(26), dp(26), Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(6), dp(6))
          }
      }
    attachCornerResizeTouchListener(resizeGrip)
    root.addView(resizeGrip)
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun buildCustomModernHud(root: FrameLayout) {
    // Full-surface gesture layer (drag, pinch-to-resize, tap to toggle HUD, long-press for audio-only)
    val gestureLayer =
      View(this).apply {
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )
        setBackgroundColor(Color.TRANSPARENT)
      }
    attachDragPinchTouchListener(gestureLayer, toggleHudOnTap = true)
    root.addView(gestureLayer)

    // Modern HUD Controls Layer with sleek top/bottom gradient scrims
    val hud =
      FrameLayout(this).apply {
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )
        setBackgroundColor(Color.parseColor("#3D000000"))
      }
    attachDragPinchTouchListener(hud, toggleHudOnTap = true)

    // Top bar with subtle gradient: Title + Audio-Only + Fullscreen + Close
    val topBar =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(8), dp(8), dp(12))
        background =
          GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#CC08080A"), Color.parseColor("#0008080A")),
          )
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP,
          )
      }

    val titleTv =
      TextView(this).apply {
        text = activeTitle
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
      }
    titleTextView = titleTv
    topBar.addView(titleTv)

    topBar.addView(
      createModernIconButton(
        iconRes = R.drawable.ic_overlay_headphones,
        desc = "Background audio only",
        sizeDp = 32,
      ) {
        enterAudioOnlyMode()
      }
    )

    topBar.addView(
      createModernIconButton(
        iconRes = R.drawable.ic_overlay_fullscreen,
        desc = "Open in fullscreen",
        sizeDp = 32,
      ) {
        expandBackToApp(enterFullscreen = true)
      }
    )

    topBar.addView(
      createModernIconButton(
        iconRes = R.drawable.ic_overlay_close,
        desc = "Close overlay",
        sizeDp = 32,
      ) {
        stopEverythingAndShutdown()
      }
    )
    hud.addView(topBar)

    // Center transport cluster: [Optional Prev] + Rewind 10s + Play/Pause + Forward 10s + [Optional Next]
    val centerRow =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
          )
      }

    if (showNextPrevControls && mode != OverlayMode.LOCAL_MEDIA) {
      val prevBtn =
        createGlassCircleControl(
          iconRes = R.drawable.ic_overlay_skip_previous,
          desc = "Previous video",
          circleDp = 34,
          bgColor = Color.parseColor("#88141418"),
        ) {
          triggerPrevVideo()
          if (isCurrentlyPlaying) scheduleAutoHideHud()
        }
      (prevBtn.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
      centerRow.addView(prevBtn)
    }

    centerRow.addView(
      createGlassCircleControl(
        iconRes = R.drawable.ic_overlay_replay_10,
        desc = "Rewind 10 seconds",
        circleDp = 40,
        bgColor = Color.parseColor("#99141418"),
      ) {
        seekBySeconds(-10)
        if (isCurrentlyPlaying) scheduleAutoHideHud()
      }
    )

    val playBtn =
      createGlassCircleControl(
        iconRes =
          if (isCurrentlyPlaying) R.drawable.ic_overlay_pause else R.drawable.ic_overlay_play,
        desc = "Play or pause",
        circleDp = 52,
        bgColor = Color.parseColor("#FF0033"),
        strokeColor = Color.parseColor("#55FFFFFF"),
      ) {
        togglePlayPause()
      }
    (playBtn.layoutParams as LinearLayout.LayoutParams).setMargins(dp(12), 0, dp(12), 0)
    playBtn.elevation = dp(6).toFloat()
    playPauseIcon = playBtn
    centerRow.addView(playBtn)

    centerRow.addView(
      createGlassCircleControl(
        iconRes = R.drawable.ic_overlay_forward_10,
        desc = "Forward 10 seconds",
        circleDp = 40,
        bgColor = Color.parseColor("#99141418"),
      ) {
        seekBySeconds(10)
        if (isCurrentlyPlaying) scheduleAutoHideHud()
      }
    )

    if (showNextPrevControls && mode != OverlayMode.LOCAL_MEDIA) {
      val nextBtn =
        createGlassCircleControl(
          iconRes = R.drawable.ic_overlay_skip_next,
          desc = "Next video",
          circleDp = 34,
          bgColor = Color.parseColor("#88141418"),
        ) {
          triggerNextVideo()
          if (isCurrentlyPlaying) scheduleAutoHideHud()
        }
      (nextBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
      centerRow.addView(nextBtn)
    }

    hud.addView(centerRow)

    // Bottom bar with gradient scrim: Clean time readout pill
    val bottomBar =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        setPadding(dp(12), dp(10), dp(12), dp(8))
        background =
          GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(Color.parseColor("#CC08080A"), Color.parseColor("#0008080A")),
          )
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
          )
      }

    val timeTv =
      TextView(this).apply {
        text = ""
        setTextColor(Color.parseColor("#F5F5F7"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.END
        maxLines = 1
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
      }
    timeTextView = timeTv
    bottomBar.addView(timeTv)
    hud.addView(bottomBar)

    hudContainer = hud
    root.addView(hud)

    // Slim bottom YouTube Red progress bar (always visible even when HUD hides)
    val progress =
      ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        progress = 0
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(3),
            Gravity.BOTTOM,
          )
      }
    progress.progressTintList =
      android.content.res.ColorStateList.valueOf(Color.parseColor("#FF0033"))
    progress.progressBackgroundTintList =
      android.content.res.ColorStateList.valueOf(Color.parseColor("#38FFFFFF"))
    progressBar = progress
    root.addView(progress)
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun attachPressFeedback(view: View) {
    view.setOnTouchListener { v, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          v.animate().scaleX(0.90f).scaleY(0.90f).alpha(0.75f).setDuration(80L).start()
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(110L).start()
        }
      }
      false
    }
  }

  private fun createModernIconButton(
    iconRes: Int,
    desc: String,
    sizeDp: Int,
    onClick: () -> Unit,
  ): ImageView =
    ImageView(this).apply {
      setImageResource(iconRes)
      contentDescription = desc
      setColorFilter(Color.WHITE)
      scaleType = ImageView.ScaleType.CENTER_INSIDE
      val pad = dp(6)
      setPadding(pad, pad, pad, pad)
      background =
        GradientDrawable().apply {
          shape = GradientDrawable.OVAL
          setColor(Color.parseColor("#44141418"))
        }
      layoutParams =
        LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply {
          marginStart = dp(4)
        }
      attachPressFeedback(this)
      setOnClickListener { onClick() }
    }

  private fun createGlassCircleControl(
    iconRes: Int,
    desc: String,
    circleDp: Int,
    bgColor: Int,
    strokeColor: Int = Color.parseColor("#2EFFFFFF"),
    onClick: () -> Unit,
  ): ImageView =
    ImageView(this).apply {
      setImageResource(iconRes)
      contentDescription = desc
      setColorFilter(Color.WHITE)
      scaleType = ImageView.ScaleType.CENTER_INSIDE
      val pad = dp(if (circleDp >= 48) 12 else 9)
      setPadding(pad, pad, pad, pad)
      background =
        GradientDrawable().apply {
          shape = GradientDrawable.OVAL
          setColor(bgColor)
          setStroke(dp(1), strokeColor)
        }
      layoutParams = LinearLayout.LayoutParams(dp(circleDp), dp(circleDp))
      attachPressFeedback(this)
      setOnClickListener { onClick() }
    }

  private fun showScalePercentageBadge(currentWidthPx: Int) {
    val badge = scaleBadgeView ?: return
    val base = baseDefaultWidthPx.coerceAtLeast(1)
    val pct = ((currentWidthPx.toFloat() / base.toFloat()) * 100f).roundToInt().coerceIn(40, 260)
    badge.text = "$pct%"
    mainHandler.removeCallbacks(hideScaleBadgeRunnable)
    if (badge.visibility != View.VISIBLE || badge.alpha < 0.95f) {
      badge.visibility = View.VISIBLE
      badge.animate().cancel()
      badge.alpha = 1f
    }
  }

  private fun scheduleHideScaleBadge() {
    mainHandler.removeCallbacks(hideScaleBadgeRunnable)
    mainHandler.postDelayed(hideScaleBadgeRunnable, 550L)
  }

  private fun resizeOverlayCentered(desiredWidthPx: Int) {
    val lp = windowParams ?: return
    val root = rootOverlayView ?: return
    if (isAudioOnly) return
    val oldW = lp.width
    val oldH = lp.height
    val centerX = lp.x + oldW / 2
    val centerY = lp.y + oldH / 2
    val (newW, newH) = computeBoundsForWidth(desiredWidthPx)
    val dm = resources.displayMetrics
    val maxX = (dm.widthPixels - newW).coerceAtLeast(0)
    val maxY = (dm.heightPixels - newH).coerceAtLeast(0)
    lp.width = newW
    lp.height = newH
    lp.x = (centerX - newW / 2).coerceIn(0, maxX)
    lp.y = (centerY - newH / 2).coerceIn(0, maxY)
    userPinchedWidthPx = newW
    runCatching { windowManager.updateViewLayout(root, lp) }
    showScalePercentageBadge(newW)
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun attachCornerResizeTouchListener(handle: View) {
    var startRawX = 0f
    var startWidth = 0
    handle.setOnTouchListener { _, event ->
      val lp = windowParams ?: return@setOnTouchListener false
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          startRawX = event.rawX
          startWidth = lp.width
          true
        }
        MotionEvent.ACTION_MOVE -> {
          val dx = (event.rawX - startRawX).roundToInt()
          val (newW, newH) = computeBoundsForWidth(startWidth + dx)
          val dm = resources.displayMetrics
          val maxX = (dm.widthPixels - newW).coerceAtLeast(0)
          val maxY = (dm.heightPixels - newH).coerceAtLeast(0)
          lp.width = newW
          lp.height = newH
          lp.x = lp.x.coerceIn(0, maxX)
          lp.y = lp.y.coerceIn(0, maxY)
          userPinchedWidthPx = newW
          rootOverlayView?.let { root -> runCatching { windowManager.updateViewLayout(root, lp) } }
          showScalePercentageBadge(newW)
          true
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          scheduleHideScaleBadge()
          true
        }
        else -> false
      }
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun attachDragPinchTouchListener(targetView: View, toggleHudOnTap: Boolean) {
    val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
    var downX = 0f
    var downY = 0f
    var startParamX = 0
    var startParamY = 0
    var moved = false
    var longPressTriggered = false
    var pinchInProgress = false
    var scaleStartWidth = 0f
    var accumulatedScale = 1f

    val longPressRunnable = Runnable {
      if (!moved && !pinchInProgress) {
        longPressTriggered = true
        enterAudioOnlyMode()
      }
    }

    val scaleDetector =
      ScaleGestureDetector(
        this,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
          override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            val lp = windowParams ?: return false
            pinchInProgress = true
            moved = true
            mainHandler.removeCallbacks(longPressRunnable)
            scaleStartWidth = lp.width.toFloat()
            accumulatedScale = 1f
            return true
          }

          override fun onScale(detector: ScaleGestureDetector): Boolean {
            accumulatedScale = (accumulatedScale * detector.scaleFactor).coerceIn(0.45f, 2.4f)
            val targetW = (scaleStartWidth * accumulatedScale).roundToInt()
            resizeOverlayCentered(targetW)
            return true
          }

          override fun onScaleEnd(detector: ScaleGestureDetector) {
            scheduleHideScaleBadge()
          }
        },
      )

    targetView.setOnTouchListener { _, event ->
      val lp = windowParams ?: return@setOnTouchListener false
      val root = rootOverlayView ?: return@setOnTouchListener false

      scaleDetector.onTouchEvent(event)

      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          downX = event.rawX
          downY = event.rawY
          startParamX = lp.x
          startParamY = lp.y
          moved = false
          longPressTriggered = false
          pinchInProgress = false
          mainHandler.postDelayed(longPressRunnable, 650L)
          true
        }
        MotionEvent.ACTION_POINTER_DOWN -> {
          pinchInProgress = true
          moved = true
          mainHandler.removeCallbacks(longPressRunnable)
          true
        }
        MotionEvent.ACTION_MOVE -> {
          if (pinchInProgress || scaleDetector.isInProgress || event.pointerCount > 1) {
            return@setOnTouchListener true
          }
          val dx = event.rawX - downX
          val dy = event.rawY - downY
          if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
            moved = true
            mainHandler.removeCallbacks(longPressRunnable)
          }
          if (moved) {
            val dm = resources.displayMetrics
            val maxX = (dm.widthPixels - lp.width).coerceAtLeast(0)
            val maxY = (dm.heightPixels - lp.height).coerceAtLeast(0)
            lp.x = (startParamX + dx.roundToInt()).coerceIn(0, maxX)
            lp.y = (startParamY + dy.roundToInt()).coerceIn(0, maxY)
            runCatching { windowManager.updateViewLayout(root, lp) }
          }
          true
        }
        MotionEvent.ACTION_POINTER_UP -> {
          // Reset single-finger anchor when second finger lifts so window doesn't jump
          if (event.pointerCount <= 2) {
            val remainIdx = if (event.actionIndex == 0) 1 else 0
            if (remainIdx < event.pointerCount) {
              downX = event.rawX
              downY = event.rawY
              startParamX = lp.x
              startParamY = lp.y
            }
          }
          true
        }
        MotionEvent.ACTION_UP -> {
          mainHandler.removeCallbacks(longPressRunnable)
          if (pinchInProgress) {
            pinchInProgress = false
            scheduleHideScaleBadge()
          } else if (toggleHudOnTap && !moved && !longPressTriggered) {
            setHudVisible(!hudVisible, animate = true)
            if (hudVisible && isCurrentlyPlaying) scheduleAutoHideHud()
          }
          true
        }
        MotionEvent.ACTION_CANCEL -> {
          mainHandler.removeCallbacks(longPressRunnable)
          pinchInProgress = false
          scheduleHideScaleBadge()
          true
        }
        else -> false
      }
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  private fun attachMediaSourceToHost() {
    val host = videoHostFrame ?: return
    host.removeAllViews()

    when (mode) {
      OverlayMode.WEB_REPARENTED -> {
        val liveWebView = SharedWebViewHost.detachForOverlay(this)
        if (liveWebView != null) {
          host.addView(
            liveWebView,
            FrameLayout.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT,
            ),
          )
        } else {
          mode = OverlayMode.WEB_NO_COOKIE
          attachDedicatedNoCookieWebView(host)
        }
      }
      OverlayMode.WEB_NO_COOKIE -> {
        attachDedicatedNoCookieWebView(host)
      }
      OverlayMode.LOCAL_MEDIA -> {
        attachLocalTexturePlayer(host)
      }
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  private fun attachDedicatedNoCookieWebView(host: FrameLayout) {
    val keepNative = !useCustomControls
    val targetUrl =
      YouTubeOptimizationScripts.toNoCookieEmbedUrl(
        url = activeWatchUrl,
        videoIdFallback = activeVideoId,
        showControls = keepNative,
      )
    val wv =
      BackgroundPlayWebView(applicationContext).apply {
        keepBackgroundAudioAlive = true
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        setBackgroundColor(Color.BLACK)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        settings.apply {
          javaScriptEnabled = true
          domStorageEnabled = true
          mediaPlaybackRequiresUserGesture = false
          useWideViewPort = true
          loadWithOverviewMode = true
          mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
          userAgentString = userAgentString.replace("; wv", "")
        }
        addJavascriptInterface(
          YouTubeJsBridge(
            onMetadata = { payload ->
              post {
                runCatching { applyParsedWebState(JSONObject(payload)) }
              }
            },
            onNavigateUrl = { url -> post { loadUrl(url) } },
            onOverlayFullscreenRequested = {
              post { expandBackToApp(enterFullscreen = true) }
            },
          ),
          "YtLiteBridge",
        )
        webChromeClient =
          object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
              runCatching { callback?.onCustomViewHidden() }
              mainHandler.post { expandBackToApp(enterFullscreen = true) }
            }
          }
        webViewClient =
          object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
              super.onPageFinished(view, url)
              view?.evaluateJavascript(YouTubeOptimizationScripts.CORE_INJECTION_JS, null)
              val protectJs =
                if (!userExplicitlyPaused) {
                  "if (window.__ytLiteProtectOverlayPlayback) window.__ytLiteProtectOverlayPlayback(3200);"
                } else {
                  "if (window.__ytLiteGetState) window.__ytLiteGetState();"
                }
              view?.evaluateJavascript(
                "if (window.__ytLiteSetPipMode) window.__ytLiteSetPipMode(true, $keepNative); $protectJs",
              ) { raw ->
                applyWebStateJson(raw)
              }
            }
          }
        loadUrl(
          targetUrl,
          mapOf("Referer" to "https://www.youtube-nocookie.com/"),
        )
      }
    dedicatedOverlayWebView = wv
    host.addView(
      wv,
      FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
      ),
    )
  }

  private fun attachLocalTexturePlayer(host: FrameLayout) {
    val tv =
      TextureView(this).apply {
        layoutParams =
          FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.CENTER,
          )
      }
    localTextureView = tv
    host.addView(tv)

    tv.surfaceTextureListener =
      object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
          val surface = Surface(st)
          val existingPlayer = localMediaPlayer
          if (existingPlayer != null && localIsPrepared) {
            runCatching { existingPlayer.setSurface(surface) }
            return
          }
          startLocalMediaPlayer(surface)
        }

        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}

        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
          runCatching { localMediaPlayer?.setSurface(null) }
          return true
        }

        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
      }
  }

  private fun startLocalMediaPlayer(surface: Surface) {
    releaseLocalMediaPlayer()
    localIsPrepared = false
    runCatching {
      val mp =
        MediaPlayer().apply {
          setAudioAttributes(
            AudioAttributes.Builder()
              .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
              .setUsage(AudioAttributes.USAGE_MEDIA)
              .build()
          )
          val path = localAbsolutePath
          if (!path.isNullOrBlank() && File(path).exists()) {
            setDataSource(path)
          } else {
            setDataSource(applicationContext, Uri.parse(localUriString))
          }
          setSurface(surface)
          setOnPreparedListener { player ->
            localIsPrepared = true
            val vw = player.videoWidth
            val vh = player.videoHeight
            if (vw > 0 && vh > 0) {
              videoAspectRatio = vw.toFloat() / vh.toFloat()
              isShorts = vh > vw
              applyCurrentDimensionsLayout()
            }
            if (localStartPositionMs > 0 && localStartPositionMs < player.duration) {
              player.seekTo(localStartPositionMs)
            }
            player.start()
            isCurrentlyPlaying = true
            userExplicitlyPaused = false
            syncLocalPlaybackNotification()
            updatePlayPauseIcon(true)
            scheduleAutoHideHud()
          }
          setOnCompletionListener {
            isCurrentlyPlaying = false
            syncLocalPlaybackNotification()
            updatePlayPauseIcon(false)
            setHudVisible(true, animate = true)
          }
          prepareAsync()
        }
      localMediaPlayer = mp
    }
  }

  private fun enterAudioOnlyMode() {
    if (isAudioOnly) return
    isAudioOnly = true
    mainHandler.removeCallbacks(hideHudRunnable)

    val liveWv = activeWebView()

    removeCurrentWindowViewOnly()

    if (mode != OverlayMode.LOCAL_MEDIA && liveWv != null) {
      val tinyHost =
        FrameLayout(this).apply {
          setBackgroundColor(Color.TRANSPARENT)
          alpha = 0f
        }
      (liveWv.parent as? ViewGroup)?.removeView(liveWv)
      tinyHost.addView(liveWv, FrameLayout.LayoutParams(1, 1))
      val tinyParams =
        WindowManager.LayoutParams(
          1,
          1,
          overlayWindowType(),
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
          PixelFormat.TRANSLUCENT,
        ).apply {
          gravity = Gravity.TOP or Gravity.START
          x = 0
          y = 0
        }
      rootOverlayView = tinyHost
      windowParams = tinyParams
      runCatching { windowManager.addView(tinyHost, tinyParams) }
      if (!userExplicitlyPaused) {
        applyOverlayWebLayoutAndResumeGuard(liveWv)
      }
    }

    Toast.makeText(this, "Playing audio in background", Toast.LENGTH_SHORT).show()
  }

  private fun applyCurrentDimensionsLayout() {
    val lp = windowParams ?: return
    val root = rootOverlayView ?: return
    if (isAudioOnly) return
    val (wPx, hPx) = computeWindowDimensions()
    val dm = resources.displayMetrics
    lp.width = wPx
    lp.height = hPx
    lp.x = lp.x.coerceIn(0, (dm.widthPixels - wPx).coerceAtLeast(0))
    lp.y = lp.y.coerceIn(0, (dm.heightPixels - hPx).coerceAtLeast(0))
    runCatching { windowManager.updateViewLayout(root, lp) }
  }

  private fun setHudVisible(visible: Boolean, animate: Boolean = true) {
    hudVisible = visible
    val hud = hudContainer ?: return
    if (!animate) {
      hud.animate().cancel()
      hud.alpha = if (visible) 1f else 0f
      hud.visibility = if (visible) View.VISIBLE else View.GONE
      return
    }
    if (visible) {
      hud.visibility = View.VISIBLE
      hud.animate().cancel()
      hud.animate().alpha(1f).setDuration(170L).start()
    } else {
      hud.animate().cancel()
      hud.animate().alpha(0f).setDuration(190L).withEndAction {
        if (!hudVisible) {
          hud.visibility = View.GONE
        }
      }.start()
    }
  }

  private fun scheduleAutoHideHud() {
    mainHandler.removeCallbacks(hideHudRunnable)
    if (isCurrentlyPlaying && useCustomControls) {
      mainHandler.postDelayed(hideHudRunnable, 3200L)
    }
  }

  private fun updatePlayPauseIcon(playing: Boolean) {
    isCurrentlyPlaying = playing
    playPauseIcon?.setImageResource(
      if (playing) R.drawable.ic_overlay_pause else R.drawable.ic_overlay_play
    )
    if (!playing) {
      mainHandler.removeCallbacks(hideHudRunnable)
    }
  }

  private fun activeWebView(): BackgroundPlayWebView? =
    when (mode) {
      OverlayMode.WEB_REPARENTED -> SharedWebViewHost.getWebViewOrNull()
      OverlayMode.WEB_NO_COOKIE -> dedicatedOverlayWebView
      OverlayMode.LOCAL_MEDIA -> null
    }

  private fun togglePlayPause() {
    cancelAutoResumeChecks()
    if (mode == OverlayMode.LOCAL_MEDIA) {
      val mp = localMediaPlayer ?: return
      if (!localIsPrepared) return
      val nowPlaying =
        runCatching {
          if (mp.isPlaying) {
            mp.pause()
            false
          } else {
            mp.start()
            true
          }
        }.getOrDefault(false)
      userExplicitlyPaused = !nowPlaying
      updatePlayPauseIcon(nowPlaying)
      if (nowPlaying) scheduleAutoHideHud() else setHudVisible(true, animate = true)
      syncLocalPlaybackNotification()
      return
    }

    val wv = activeWebView() ?: return
    consecutivePausedPolls = 0
    lastAutoRecoveryAtMs = 0L
    wv.onResume()
    wv.resumeTimers()
    wv.evaluateJavascript(
      "if (window.__ytLiteTogglePlayPause) window.__ytLiteTogglePlayPause();",
    ) { raw ->
      val obj = decodeJsJsonObject(raw)
      if (obj != null) {
        val nowPlaying = obj.optBoolean("isPlaying", !isCurrentlyPlaying)
        userExplicitlyPaused = !nowPlaying
        applyParsedWebState(obj)
        if (nowPlaying) scheduleAutoHideHud() else setHudVisible(true, animate = true)
      }
    }
  }

  private fun seekBySeconds(deltaSec: Int) {
    if (mode == OverlayMode.LOCAL_MEDIA) {
      val mp = localMediaPlayer ?: return
      if (!localIsPrepared) return
      runCatching {
        val target = (mp.currentPosition + deltaSec * 1000).coerceIn(0, mp.duration.coerceAtLeast(0))
        mp.seekTo(target)
      }
      pollAndSyncLiveState()
      return
    }
    activeWebView()?.evaluateJavascript(
      "if (window.__ytLiteSeekBy) window.__ytLiteSeekBy($deltaSec);",
    ) { raw ->
      applyWebStateJson(raw)
    }
  }

  private fun triggerPrevVideo() {
    activeWebView()?.evaluateJavascript(
      "if (window.__ytLitePrevVideo) window.__ytLitePrevVideo();",
      null,
    )
  }

  private fun triggerNextVideo() {
    activeWebView()?.evaluateJavascript(
      "if (window.__ytLiteNextVideo) window.__ytLiteNextVideo();",
      null,
    )
  }

  private fun syncLocalPlaybackNotification() {
    val mp = localMediaPlayer ?: return
    if (!localIsPrepared) return
    val isPlaying = runCatching { mp.isPlaying }.getOrDefault(false)
    val curSec = runCatching { mp.currentPosition / 1000 }.getOrDefault(0)
    val durSec = runCatching { mp.duration / 1000 }.getOrDefault(0)
    BackgroundMediaController.updateNotification(
      context = applicationContext,
      playback =
        PlaybackState(
          isPlaying = isPlaying,
          title = activeTitle,
          author = "Downloaded Video",
          currentPositionSec = curSec,
          durationSec = durSec,
          isLocalMedia = true,
        ),
      settings = BackgroundMediaController.latestSettings,
    )
  }

  private fun pollAndSyncLiveState() {
    if (mode == OverlayMode.LOCAL_MEDIA) {
      val mp = localMediaPlayer
      val playing = localIsPrepared && runCatching { mp?.isPlaying == true }.getOrDefault(false)
      val curSec =
        if (localIsPrepared) runCatching { (mp?.currentPosition ?: 0) / 1000 }.getOrDefault(0)
        else 0
      val durSec =
        if (localIsPrepared) runCatching { (mp?.duration ?: 0) / 1000 }.getOrDefault(0) else 0
      updatePlayPauseIcon(playing)
      timeTextView?.text = formatTimePair(curSec, durSec)
      progressBar?.progress =
        if (durSec > 0) ((curSec.toFloat() / durSec.toFloat()) * 1000f).roundToInt().coerceIn(0, 1000)
        else 0
      if (localIsPrepared) syncLocalPlaybackNotification()
      return
    }

    val wv = activeWebView() ?: return
    wv.evaluateJavascript("if (window.__ytLiteGetState) window.__ytLiteGetState();") { raw ->
      applyWebStateJson(raw)
    }
  }

  private fun applyWebStateJson(raw: String?) {
    val obj = decodeJsJsonObject(raw) ?: return
    applyParsedWebState(obj)
  }

  private fun applyParsedWebState(obj: JSONObject) {
    val hasVideo = obj.optBoolean("hasVideo", false)
    val playing = obj.optBoolean("isPlaying", isCurrentlyPlaying)
    val ended = obj.optBoolean("ended", false)
    val hasError = obj.optBoolean("hasError", false)
    val curSec = obj.optInt("currentSec", 0).coerceAtLeast(0)
    val durSec = obj.optInt("durationSec", 0).coerceAtLeast(0)
    val title = obj.optString("title", activeTitle).ifBlank { activeTitle }
    val author = obj.optString("author", activeAuthor)
    val vid = obj.optString("videoId", activeVideoId).ifBlank { activeVideoId }
    val url = obj.optString("url", activeWatchUrl).ifBlank { activeWatchUrl }
    val newIsShorts = obj.optBoolean("isShorts", isShorts)
    val vw = obj.optInt("videoWidth", if (newIsShorts) 9 else 16).coerceAtLeast(1)
    val vh = obj.optInt("videoHeight", if (newIsShorts) 16 else 9).coerceAtLeast(1)

    activeTitle = title
    activeAuthor = author
    activeVideoId = vid
    activeWatchUrl = url

    titleTextView?.text = title

    var effectivePlaying = if (hasVideo) playing else isCurrentlyPlaying
    if (hasVideo) {
      if (ended) {
        consecutivePausedPolls = 0
        userExplicitlyPaused = true
        effectivePlaying = false
        updatePlayPauseIcon(false)
        setHudVisible(true, animate = true)
      } else if (playing) {
        consecutivePausedPolls = 0
        updatePlayPauseIcon(true)
      } else if (!userExplicitlyPaused && !hasError && mode != OverlayMode.LOCAL_MEDIA) {
        consecutivePausedPolls++
        val now = SystemClock.elapsedRealtime()
        if (now - lastAutoRecoveryAtMs >= 800L) {
          lastAutoRecoveryAtMs = now
          activeWebView()?.let { wv ->
            wv.onResume()
            wv.resumeTimers()
            wv.evaluateJavascript(
              "if (window.__ytLiteEnsureOverlayPlaying) window.__ytLiteEnsureOverlayPlaying();",
              null,
            )
          }
        }
        if (consecutivePausedPolls >= 4) {
          effectivePlaying = false
          updatePlayPauseIcon(false)
        } else {
          effectivePlaying = true
        }
      } else {
        consecutivePausedPolls = 0
        effectivePlaying = false
        updatePlayPauseIcon(false)
      }
    }

    timeTextView?.text = formatTimePair(curSec, durSec)
    progressBar?.progress =
      if (durSec > 0) {
        ((curSec.toFloat() / durSec.toFloat()) * 1000f).roundToInt().coerceIn(0, 1000)
      } else {
        0
      }

    val computedRatio =
      YouTubeOptimizationScripts.computeVideoAspectRatio(newIsShorts, vw, vh)
    if (!isAudioOnly && (newIsShorts != isShorts || abs(computedRatio - videoAspectRatio) > 0.22f)) {
      if (newIsShorts != isShorts) {
        userPinchedWidthPx = null
      }
      isShorts = newIsShorts
      videoAspectRatio = computedRatio
      applyCurrentDimensionsLayout()
    }

    BackgroundMediaController.updateNotification(
      context = applicationContext,
      playback =
        PlaybackState(
          isPlaying = effectivePlaying,
          videoId = vid,
          title = title,
          author = author,
          watchUrl = url,
          isShorts = newIsShorts,
          videoWidth = vw,
          videoHeight = vh,
          currentPositionSec = curSec,
          durationSec = durSec,
          isLocalMedia = false,
        ),
      settings = BackgroundMediaController.latestSettings,
    )
  }

  private fun formatTimePair(curSec: Int, durSec: Int): String {
    fun fmt(sec: Int): String {
      val s = sec.coerceAtLeast(0)
      val m = s / 60
      val r = s % 60
      return String.format(Locale.US, "%d:%02d", m, r)
    }
    return if (durSec > 0) "${fmt(curSec)} / ${fmt(durSec)}" else fmt(curSec)
  }

  private fun expandBackToApp(enterFullscreen: Boolean = false) {
    val expandIntent =
      Intent(this, MainActivity::class.java).apply {
        flags =
          Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (enterFullscreen) {
          putExtra(EXTRA_ENTER_FULLSCREEN, true)
        }
        if (mode == OverlayMode.LOCAL_MEDIA && localUriString.isNotBlank()) {
          putExtra(EXTRA_EXPAND_LOCAL_URI, localUriString)
          val pos =
            if (localIsPrepared) runCatching { localMediaPlayer?.currentPosition ?: 0 }.getOrDefault(0)
            else localStartPositionMs
          putExtra(EXTRA_EXPAND_LOCAL_POS_MS, pos)
        }
      }
    returnToAppAndStop()
    runCatching { startActivity(expandIntent) }
  }

  private fun returnToAppAndStop() {
    cancelAutoResumeChecks()
    mainHandler.removeCallbacks(hideHudRunnable)
    mainHandler.removeCallbacks(hideScaleBadgeRunnable)
    mainHandler.removeCallbacks(tickerRunnable)
    removeCurrentWindowViewOnly()
    releaseDedicatedWebView()
    releaseLocalMediaPlayer()
    SharedWebViewHost.reattachToMainContainerIfAvailable()
    _isOverlayRunning.value = false
    runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH) }
    stopSelf()
  }

  private fun stopEverythingAndShutdown() {
    cancelAutoResumeChecks()
    mainHandler.removeCallbacks(hideHudRunnable)
    mainHandler.removeCallbacks(hideScaleBadgeRunnable)
    mainHandler.removeCallbacks(tickerRunnable)
    SharedWebViewHost.getWebViewOrNull()?.post {
      SharedWebViewHost.getWebViewOrNull()?.evaluateJavascript(
        "if (window.__ytLitePauseVideo) window.__ytLitePauseVideo();",
        null,
      )
    }
    removeCurrentWindowViewOnly()
    releaseDedicatedWebView()
    releaseLocalMediaPlayer()
    SharedWebViewHost.reattachToMainContainerIfAvailable()
    _isOverlayRunning.value = false
    BackgroundMediaController.cancelNotification(this)
    runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
    stopSelf()
  }

  private fun removeCurrentWindowViewOnly() {
    val view = rootOverlayView
    if (view != null) {
      val liveWv = SharedWebViewHost.getWebViewOrNull()
      if (liveWv != null && (liveWv.parent == videoHostFrame || liveWv.parent == view)) {
        (liveWv.parent as? ViewGroup)?.removeView(liveWv)
      }
      runCatching { windowManager.removeViewImmediate(view) }
    }
    rootOverlayView = null
    videoHostFrame = null
    hudContainer = null
    titleTextView = null
    timeTextView = null
    playPauseIcon = null
    progressBar = null
    scaleBadgeView = null
  }

  private fun releaseDedicatedWebView() {
    dedicatedOverlayWebView?.let { wv ->
      (wv.parent as? ViewGroup)?.removeView(wv)
      runCatching {
        wv.stopLoading()
        wv.destroy()
      }
    }
    dedicatedOverlayWebView = null
  }

  private fun releaseLocalMediaPlayer() {
    localMediaPlayer?.let { mp ->
      runCatching {
        if (mp.isPlaying) mp.stop()
        mp.release()
      }
    }
    localMediaPlayer = null
    localTextureView = null
    localIsPrepared = false
  }

  override fun onDestroy() {
    cancelAutoResumeChecks()
    mainHandler.removeCallbacks(hideHudRunnable)
    mainHandler.removeCallbacks(hideScaleBadgeRunnable)
    mainHandler.removeCallbacks(tickerRunnable)
    removeCurrentWindowViewOnly()
    releaseDedicatedWebView()
    releaseLocalMediaPlayer()
    SharedWebViewHost.reattachToMainContainerIfAvailable()
    _isOverlayRunning.value = false
    if (activeInstance === this) {
      activeInstance = null
    }
    super.onDestroy()
  }

  private fun dp(value: Int): Int =
    TypedValue.applyDimension(
      TypedValue.COMPLEX_UNIT_DIP,
      value.toFloat(),
      resources.displayMetrics,
    ).roundToInt()
}
