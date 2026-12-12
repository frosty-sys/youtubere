package com.frostysys.youtube.re

import com.frostysys.youtube.re.model.AppSettingsState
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
    assertFalse(defaults.forceYoutDashOverlayLink)
  }

  @Test
  fun overlayHelpers_computeAspectRatiosAndYoutDashFallbackUrl() {
    assertEquals(
      "https://m.yout-ube.com/watch?v=dQw4w9WgXcQ",
      YouTubeOptimizationScripts.toYoutDashOverlayUrl("https://m.youtube.com./watch?v=dQw4w9WgXcQ"),
    )
    assertTrue(YouTubeOptimizationScripts.computeVideoAspectRatio(true, 1080, 1920) < 0.7f)
    assertTrue(YouTubeOptimizationScripts.computeVideoAspectRatio(false, 1920, 1080) > 1.7f)
  }

  @Test
  fun apkZipHeader_rejectsHtmlAndAcceptsValidZipApk() {
    val tmpDir = createTempDir("apk_header_test")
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
