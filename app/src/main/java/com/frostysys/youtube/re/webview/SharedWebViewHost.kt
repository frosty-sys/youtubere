package com.frostysys.youtube.re.webview

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.net.http.SslError
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.frostysys.youtube.re.model.YouTubeThemeMode
import java.lang.ref.WeakReference

private const val YOUTUBE_MOBILE_DEFAULT_URL = "https://m.youtube.com/"

/**
 * Holds a single persistent [BackgroundPlayWebView] backed by a [MutableContextWrapper] so the
 * live video stream can be reparented smoothly between [MainActivity] and
 * [com.frostysys.youtube.re.playback.FloatingOverlayService] with zero reload or restart.
 */
object SharedWebViewHost {

  interface Callbacks {
    fun onProgressChanged(progress: Int)
    fun onPageStarted(url: String)
    fun onUrlVisited(url: String, canGoBack: Boolean)
    fun onPageFinished(url: String, canGoBack: Boolean)
    fun onMainFrameError()
    fun onMetadataJson(json: String)
    fun onFullscreenToggle(view: View?, callback: WebChromeClient.CustomViewCallback?)
  }

  @Volatile private var webView: BackgroundPlayWebView? = null
  @Volatile private var contextWrapper: MutableContextWrapper? = null
  @Volatile private var callbacks: Callbacks? = null
  @Volatile private var mainContainerRef: WeakReference<FrameLayout>? = null
  @Volatile var isHostedInOverlay: Boolean = false
    private set
  @Volatile var overlayKeepNativeControls: Boolean = false
  @Volatile var onOverlayNativeFullscreenCallback: (() -> Unit)? = null
  @Volatile private var activeThemeMode: YouTubeThemeMode = YouTubeThemeMode.SYSTEM_AUTO
  @Volatile private var activeSystemIsDark: Boolean = false
  @Volatile private var lastAppliedCookieSignature: String? = null

  private val attemptedDotVideoIds = mutableSetOf<String>()
  @Volatile private var pendingDotFallbackUrl: String? = null

  private val defaultPoster: Bitmap by lazy {
    Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565).apply { eraseColor(Color.BLACK) }
  }

  fun updateCallbacks(newCallbacks: Callbacks?) {
    callbacks = newCallbacks
  }

  fun getWebViewOrNull(): BackgroundPlayWebView? = webView

  fun setKeepBackgroundAudioAlive(keepAlive: Boolean) {
    webView?.keepBackgroundAudioAlive = keepAlive
  }

  fun applyThemeMode(
    mode: YouTubeThemeMode,
    systemIsDark: Boolean,
    allowReloadWhenNonWatch: Boolean = false,
  ) {
    val previousSignature = lastAppliedCookieSignature
    val newSignature = "${mode.name}:$systemIsDark"
    activeThemeMode = mode
    activeSystemIsDark = systemIsDark
    lastAppliedCookieSignature = newSignature

    val wantDark =
      when (mode) {
        YouTubeThemeMode.DARK -> true
        YouTubeThemeMode.LIGHT -> false
        YouTubeThemeMode.SYSTEM_AUTO -> systemIsDark
      }

    syncYoutubeThemeCookie(mode)
    val wv = webView ?: return
    wv.post {
      applyWebViewDarkeningSetting(wv.settings, wantDark)
      wv.setBackgroundColor(if (wantDark) Color.parseColor("#0F0F0F") else Color.WHITE)
      val js =
        "if (window.__ytLiteApplyTheme) window.__ytLiteApplyTheme('${mode.jsKey}', $systemIsDark);"
      wv.evaluateJavascript(js) { _ ->
        if (allowReloadWhenNonWatch && previousSignature != null && previousSignature != newSignature) {
          val curUrl = wv.url.orEmpty()
          val isWatch = YouTubeOptimizationScripts.isWatchUrl(curUrl)
          if (!isWatch && !isHostedInOverlay && curUrl.contains("youtube.com")) {
            wv.reload()
          }
        }
      }
    }
  }

  private fun syncYoutubeThemeCookie(mode: YouTubeThemeMode) {
    runCatching {
      val cm = CookieManager.getInstance()
      val existingHeader =
        cm.getCookie("https://m.youtube.com")
          ?: cm.getCookie("https://www.youtube.com")
          ?: cm.getCookie("https://youtube.com")
      val existingPref = YouTubeOptimizationScripts.extractPrefCookieFromHeader(existingHeader)
      val updatedPref = YouTubeOptimizationScripts.updateYoutubePrefCookieValue(existingPref, mode)
      val cookieStr =
        "PREF=$updatedPref; domain=.youtube.com; path=/; max-age=31536000; SameSite=Lax"
      cm.setCookie("https://m.youtube.com", cookieStr)
      cm.setCookie("https://www.youtube.com", cookieStr)
      cm.setCookie("https://youtube.com", cookieStr)
      cm.flush()
    }
  }

  private fun applyWebViewDarkeningSetting(settings: WebSettings, wantDark: Boolean) {
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        settings.isAlgorithmicDarkeningAllowed = wantDark
      } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        @Suppress("DEPRECATION")
        settings.forceDark =
          if (wantDark) WebSettings.FORCE_DARK_ON else WebSettings.FORCE_DARK_OFF
      }
    }
  }

  private fun injectThemeScript(view: WebView?) {
    val modeKey = activeThemeMode.jsKey
    val sysDark = activeSystemIsDark
    view?.evaluateJavascript(
      "if (window.__ytLiteApplyTheme) window.__ytLiteApplyTheme('$modeKey', $sysDark);",
      null,
    )
  }

  @SuppressLint("SetJavaScriptEnabled")
  fun getOrCreateWebView(context: Context, initialUrl: String): BackgroundPlayWebView {
    val existing = webView
    if (existing != null) {
      contextWrapper?.baseContext = context
      return existing
    }

    val wrapper = MutableContextWrapper(context.applicationContext)
    contextWrapper = wrapper

    val created =
      BackgroundPlayWebView(wrapper).apply {
        layoutParams =
          ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )

        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        overScrollMode = View.OVER_SCROLL_NEVER
        isHorizontalScrollBarEnabled = false
        isVerticalScrollBarEnabled = false
        isFocusable = true
        isFocusableInTouchMode = true

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        syncYoutubeThemeCookie(activeThemeMode)

        val initialWantDark =
          when (activeThemeMode) {
            YouTubeThemeMode.DARK -> true
            YouTubeThemeMode.LIGHT -> false
            YouTubeThemeMode.SYSTEM_AUTO -> activeSystemIsDark
          }
        setBackgroundColor(if (initialWantDark) Color.parseColor("#0F0F0F") else Color.WHITE)

        settings.apply {
          javaScriptEnabled = true
          domStorageEnabled = true
          mediaPlaybackRequiresUserGesture = false
          cacheMode = WebSettings.LOAD_DEFAULT
          useWideViewPort = true
          loadWithOverviewMode = true
          loadsImagesAutomatically = true
          setSupportZoom(false)
          builtInZoomControls = false
          displayZoomControls = false
          setGeolocationEnabled(false)
          allowFileAccess = false
          allowContentAccess = false
          mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
          userAgentString = userAgentString.replace("; wv", "")
        }
        applyWebViewDarkeningSetting(settings, initialWantDark)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }

        addJavascriptInterface(
          YouTubeJsBridge(
            onMetadata = { payload -> post { callbacks?.onMetadataJson(payload) } },
            onNavigateUrl = { targetUrl ->
              post {
                if (targetUrl.isBlank()) return@post
                val videoId = YouTubeOptimizationScripts.extractVideoId(targetUrl)
                if (targetUrl.contains("youtube.com.")) {
                  if (
                    !YouTubeOptimizationScripts.dotDomainSupported.get() ||
                      (videoId.isNotEmpty() && !attemptedDotVideoIds.add(videoId))
                  ) {
                    val cleanUrl = YouTubeOptimizationScripts.toCleanNonDotUrl(targetUrl)
                    callbacks?.onPageStarted(cleanUrl)
                    loadUrl(cleanUrl)
                  } else {
                    pendingDotFallbackUrl = YouTubeOptimizationScripts.toCleanNonDotUrl(targetUrl)
                    callbacks?.onPageStarted(targetUrl)
                    loadUrl(targetUrl)
                  }
                } else {
                  callbacks?.onPageStarted(targetUrl)
                  loadUrl(targetUrl)
                }
              }
            },
            onOverlayFullscreenRequested = {
              post {
                if (isHostedInOverlay) {
                  onOverlayNativeFullscreenCallback?.invoke()
                }
              }
            },
          ),
          "YtLiteBridge",
        )

        webViewClient =
          object : WebViewClient() {
            override fun shouldInterceptRequest(
              view: WebView?,
              request: WebResourceRequest?,
            ): WebResourceResponse? {
              val urlStr = request?.url?.toString() ?: return null
              if (YouTubeOptimizationScripts.shouldBlockRequest(urlStr)) {
                return YouTubeOptimizationScripts.emptyResponse()
              }
              return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
              view: WebView?,
              request: WebResourceRequest?,
            ): Boolean {
              val uri = request?.url ?: return false
              val urlStr = uri.toString()

              if (request.isForMainFrame) {
                val dotRedirect = YouTubeOptimizationScripts.toDotBypassUrlIfNeeded(urlStr)
                if (dotRedirect != null && dotRedirect != urlStr) {
                  val videoId = YouTubeOptimizationScripts.extractVideoId(urlStr)
                  if (dotRedirect.contains("youtube.com.")) {
                    if (videoId.isEmpty() || attemptedDotVideoIds.add(videoId)) {
                      pendingDotFallbackUrl = YouTubeOptimizationScripts.toCleanNonDotUrl(dotRedirect)
                      callbacks?.onPageStarted(dotRedirect)
                      view?.evaluateJavascript(
                        "window.__ytLiteNavLockUntil = Date.now() + 3500;",
                        null,
                      )
                      view?.loadUrl(dotRedirect)
                      return true
                    }
                  } else {
                    callbacks?.onPageStarted(dotRedirect)
                    view?.loadUrl(dotRedirect)
                    return true
                  }
                }
              }

              val scheme = uri.scheme?.lowercase().orEmpty()
              if (scheme == "vnd.youtube") {
                val converted = YouTubeOptimizationScripts.normalizeExternalYoutubeUrl(urlStr)
                if (converted != null) {
                  callbacks?.onPageStarted(converted)
                  view?.loadUrl(converted)
                  return true
                }
              }
              if (scheme == "http" || scheme == "https") {
                val host = uri.host?.lowercase()?.removeSuffix(".").orEmpty()
                val isAllowedYoutube =
                  host.endsWith("youtube.com") ||
                    host.endsWith("youtu.be") ||
                    host.endsWith("yout-ube.com") ||
                    host.endsWith("youtube-nocookie.com") ||
                    host.endsWith("google.com") ||
                    host.endsWith("accounts.google.com")
                if (isAllowedYoutube) return false
              }
              runCatching {
                wrapper.applicationContext.startActivity(
                  Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
              }
              return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
              super.onPageStarted(view, url, favicon)
              if (!url.isNullOrBlank()) {
                callbacks?.onPageStarted(url)
              }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
              super.onPageCommitVisible(view, url)
              if (!YouTubeOptimizationScripts.dotDomainSupported.get()) {
                view?.evaluateJavascript("window.__ytLiteDisableDotRedirect = true;", null)
              }
              view?.evaluateJavascript(YouTubeOptimizationScripts.CORE_INJECTION_JS, null)
              injectThemeScript(view)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
              super.doUpdateVisitedHistory(view, url, isReload)
              if (!url.isNullOrBlank()) {
                val dotRedirect = YouTubeOptimizationScripts.toDotBypassUrlIfNeeded(url)
                if (dotRedirect != null && dotRedirect != url) {
                  val videoId = YouTubeOptimizationScripts.extractVideoId(url)
                  if (dotRedirect.contains("youtube.com.")) {
                    if (videoId.isEmpty() || attemptedDotVideoIds.add(videoId)) {
                      pendingDotFallbackUrl = YouTubeOptimizationScripts.toCleanNonDotUrl(dotRedirect)
                      callbacks?.onPageStarted(dotRedirect)
                      view?.evaluateJavascript(
                        "window.__ytLiteNavLockUntil = Date.now() + 3500;",
                        null,
                      )
                      view?.loadUrl(dotRedirect)
                      return
                    }
                  } else {
                    callbacks?.onPageStarted(dotRedirect)
                    view?.loadUrl(dotRedirect)
                    return
                  }
                }
                callbacks?.onUrlVisited(url, view?.canGoBack() == true)
                if (!YouTubeOptimizationScripts.dotDomainSupported.get()) {
                  view?.evaluateJavascript("window.__ytLiteDisableDotRedirect = true;", null)
                }
                view?.evaluateJavascript(YouTubeOptimizationScripts.CORE_INJECTION_JS, null)
              }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
              super.onPageFinished(view, url)
              if (!url.isNullOrBlank()) {
                if (url.contains("youtube.com.")) {
                  pendingDotFallbackUrl = null
                  val vid = YouTubeOptimizationScripts.extractVideoId(url)
                  if (vid.isNotEmpty()) {
                    attemptedDotVideoIds.remove(vid)
                  }
                } else if (
                  pendingDotFallbackUrl != null && YouTubeOptimizationScripts.isNonShortsVideoUrl(url)
                ) {
                  pendingDotFallbackUrl = null
                  YouTubeOptimizationScripts.dotDomainSupported.set(false)
                }
              }
              if (!YouTubeOptimizationScripts.dotDomainSupported.get()) {
                view?.evaluateJavascript("window.__ytLiteDisableDotRedirect = true;", null)
              }
              view?.evaluateJavascript(YouTubeOptimizationScripts.CORE_INJECTION_JS, null)
              injectThemeScript(view)
              if (isHostedInOverlay) {
                val keepNative = overlayKeepNativeControls
                view?.evaluateJavascript(
                  "if (window.__ytLiteSetPipMode) window.__ytLiteSetPipMode(true, $keepNative);",
                  null,
                )
              }
              if (!url.isNullOrBlank()) {
                callbacks?.onPageFinished(url, view?.canGoBack() == true)
              }
            }

            override fun onReceivedSslError(
              view: WebView?,
              handler: SslErrorHandler?,
              error: SslError?,
            ) {
              handler?.cancel()
              val errUrl = error?.url.orEmpty()
              val fallback = pendingDotFallbackUrl
              if (errUrl.contains("youtube.com.") || fallback != null) {
                YouTubeOptimizationScripts.dotDomainSupported.set(false)
                pendingDotFallbackUrl = null
                val cleanUrl = fallback ?: YouTubeOptimizationScripts.toCleanNonDotUrl(errUrl)
                view?.post {
                  view.evaluateJavascript(
                    "window.__ytLiteDisableDotRedirect = true; window.__ytLiteNavLockUntil = 0;",
                    null,
                  )
                  callbacks?.onPageStarted(cleanUrl)
                  view.loadUrl(cleanUrl)
                }
              }
            }

            override fun onReceivedError(
              view: WebView?,
              request: WebResourceRequest?,
              error: WebResourceError?,
            ) {
              super.onReceivedError(view, request, error)
              if (request?.isForMainFrame == true) {
                val failingUrl = request.url?.toString().orEmpty()
                val fallback = pendingDotFallbackUrl
                if (failingUrl.contains("youtube.com.") || fallback != null) {
                  YouTubeOptimizationScripts.dotDomainSupported.set(false)
                  pendingDotFallbackUrl = null
                  val cleanUrl =
                    fallback ?: YouTubeOptimizationScripts.toCleanNonDotUrl(failingUrl)
                  view?.evaluateJavascript(
                    "window.__ytLiteDisableDotRedirect = true; window.__ytLiteNavLockUntil = 0;",
                    null,
                  )
                  callbacks?.onPageStarted(cleanUrl)
                  view?.loadUrl(cleanUrl)
                  return
                }
                callbacks?.onMainFrameError()
              }
            }
          }

        webChromeClient =
          object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap = defaultPoster

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
              super.onProgressChanged(view, newProgress)
              callbacks?.onProgressChanged(newProgress)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
              if (isHostedInOverlay) {
                runCatching { callback?.onCustomViewHidden() }
                onOverlayNativeFullscreenCallback?.invoke()
                return
              }
              callbacks?.onFullscreenToggle(view, callback)
            }

            override fun onHideCustomView() {
              callbacks?.onFullscreenToggle(null, null)
            }
          }

        loadUrl(initialUrl.ifBlank { YOUTUBE_MOBILE_DEFAULT_URL })
      }

    webView = created
    return created
  }

  fun attachToMainContainer(container: FrameLayout) {
    mainContainerRef = WeakReference(container)
    val wv = webView ?: return
    if (isHostedInOverlay) return
    val currentParent = wv.parent as? ViewGroup
    if (currentParent !== container) {
      currentParent?.removeView(wv)
      wv.clipToOutline = false
      container.removeAllViews()
      container.addView(
        wv,
        FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT,
        ),
      )
    }
  }

  fun detachForOverlay(serviceContext: Context): BackgroundPlayWebView? {
    val wv = webView ?: return null
    isHostedInOverlay = true
    wv.keepBackgroundAudioAlive = true
    contextWrapper?.baseContext = serviceContext.applicationContext
    (wv.parent as? ViewGroup)?.removeView(wv)
    wv.visibility = View.VISIBLE
    wv.onResume()
    wv.resumeTimers()
    return wv
  }

  fun reattachToMainContainerIfAvailable(activityContext: Context? = null) {
    isHostedInOverlay = false
    overlayKeepNativeControls = false
    onOverlayNativeFullscreenCallback = null
    if (activityContext != null) {
      contextWrapper?.baseContext = activityContext
    }
    val wv = webView ?: return
    val container = mainContainerRef?.get()
    (wv.parent as? ViewGroup)?.removeView(wv)
    wv.clipToOutline = false
    wv.visibility = View.VISIBLE
    if (container != null) {
      container.removeAllViews()
      container.addView(
        wv,
        FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT,
        ),
      )
    }
    wv.onResume()
    wv.resumeTimers()
    wv.post {
      wv.evaluateJavascript(
        "if (window.__ytLiteSetPipMode) window.__ytLiteSetPipMode(false);",
        null,
      )
    }
  }
}
