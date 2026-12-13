package com.frostysys.youtube.re

import com.frostysys.youtube.re.model.AppSettingsState
import com.frostysys.youtube.re.playback.FloatingOverlayService
import com.frostysys.youtube.re.update.AppUpdateManager
import com.frostysys.youtube.re.webview.YouTubeOptimizationScripts
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/**
 * Fast local JVM unit tests for YouTube! (com.frostysys.youtube.re).
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun defaultSettings_enableCustomFullscreenPlayerAndDisableForcedYoutDash() {
    val defaults = AppSettingsState()
    assertTrue(defaults.customFullscreenPlayerEnabled)
    assertTrue(defaults.backgroundOverlayEnabled)
    assertTrue(defaults.overlayCustomControlsEnabled)
    assertFalse(defaults.overlayShowNextPrev)
    assertFalse(defaults.forceYoutDashOverlayLink)
  }

  @Test
  fun overlayHelpers_computeAspectRatiosAndNoCookieOverlayUrls() {
    assertEquals(
      "https://m.yout-ube.com/watch?v=dQw4w9WgXcQ",
      YouTubeOptimizationScripts.toYoutDashOverlayUrl("https://m.youtube.com./watch?v=dQw4w9WgXcQ"),
    )
    assertEquals(
      "https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?autoplay=1&playsinline=1&rel=0&modestbranding=1&enablejsapi=1&controls=1",
      YouTubeOptimizationScripts.toNoCookieEmbedUrl(
        url = "https://m.youtube.com./watch?v=dQw4w9WgXcQ",
        showControls = true,
      ),
    )
    assertEquals(
      "https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?autoplay=1&playsinline=1&rel=0&modestbranding=1&enablejsapi=1&controls=0",
      YouTubeOptimizationScripts.toNoCookieEmbedUrl(
        url = "https://m.youtube.com/shorts/dQw4w9WgXcQ",
        showControls = false,
      ),
    )
    assertTrue(YouTubeOptimizationScripts.computeVideoAspectRatio(true, 1080, 1920) < 0.7f)
    assertTrue(YouTubeOptimizationScripts.computeVideoAspectRatio(false, 1920, 1080) > 1.7f)
  }

  @Test
  fun overlayJsScript_containsActiveVideoTargetingAncestorUntransformAndPauseGuard() {
    val js = YouTubeOptimizationScripts.CORE_INJECTION_JS
    assertTrue(js.contains("function getActiveVideo()"))
    assertTrue(js.contains("function getActiveEmbedFrame()"))
    assertTrue(js.contains("function getYouTubePlayer()"))
    assertTrue(js.contains("function isOverlayPlaybackProtected(v)"))
    assertTrue(js.contains("HTMLMediaElement.prototype.pause"))
    assertTrue(js.contains("yt-lite-pip-ancestor"))
    assertTrue(js.contains("yt-lite-pip-active-video"))
    assertTrue(js.contains("yt-lite-pip-native-host"))
    assertTrue(js.contains("window.__ytLiteProtectOverlayPlayback"))
    assertTrue(js.contains("window.__ytLiteEnsureOverlayPlaying"))
    assertTrue(js.contains("window.__ytLiteRequestFullscreen"))
    assertTrue(js.contains("onOverlayFullscreenRequested"))
    assertTrue(js.contains("window.__ytLiteGetState"))
    assertTrue(js.contains("window.__ytLiteUserPaused"))
  }

  @Test
  fun unwrapJsJsonString_handlesEscapedWebViewStringsAndNulls() {
    assertNull(FloatingOverlayService.unwrapJsJsonString(null))
    assertNull(FloatingOverlayService.unwrapJsJsonString("null"))
    assertNull(FloatingOverlayService.unwrapJsJsonString("undefined"))
    assertNull(FloatingOverlayService.unwrapJsJsonString(""))

    val plain = FloatingOverlayService.unwrapJsJsonString("""{"isPlaying":true,"currentSec":42}""")
    assertEquals("""{"isPlaying":true,"currentSec":42}""", plain)

    // Quoted & escaped JSON as returned by WebView.evaluateJavascript
    val escaped =
      FloatingOverlayService.unwrapJsJsonString(
        "\"{\\\"isPlaying\\\":false,\\\"currentSec\\\":15,\\\"title\\\":\\\"Test\\\"}\""
      )
    assertEquals("""{"isPlaying":false,"currentSec":15,"title":"Test"}""", escaped)
  }

  @Test
  fun apkZipHeader_rejectsHtmlAndAcceptsValidZipApk() {
    val tmpDir = kotlin.io.path.createTempDirectory("apk_header_test").toFile()
    try {
      val htmlFile = File(tmpDir, "challenge.apk")
      htmlFile.writeText("<html><body><script>slowAES</script></body></html>")
      assertFalse(AppUpdateManager.hasApkZipHeader(htmlFile))

      val emptyFile = File(tmpDir, "empty.apk")
      emptyFile.writeBytes(byteArrayOf())
      assertFalse(AppUpdateManager.hasApkZipHeader(emptyFile))

      val apkFile = File(tmpDir, "valid.apk")
      apkFile.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00))
      assertTrue(AppUpdateManager.hasApkZipHeader(apkFile))
    } finally {
      tmpDir.deleteRecursively()
    }
  }
}
