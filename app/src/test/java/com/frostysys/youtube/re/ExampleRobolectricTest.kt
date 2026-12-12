package com.frostysys.youtube.re

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.frostysys.youtube.re.download.YouTubeDownloader
import com.frostysys.youtube.re.model.DownloadSortOption
import com.frostysys.youtube.re.model.DownloadSource
import com.frostysys.youtube.re.model.DownloadSourceMode
import com.frostysys.youtube.re.model.PendingWebDownload
import com.frostysys.youtube.re.model.QueueTaskStatus
import com.frostysys.youtube.re.model.QueuedDownloadTask
import com.frostysys.youtube.re.model.SavedDownloadItem
import com.frostysys.youtube.re.model.computeTotalQueueRemainingBytes
import com.frostysys.youtube.re.playback.BackgroundMediaController
import com.frostysys.youtube.re.settings.AppSettingsRepository
import com.frostysys.youtube.re.ui.components.buildCleanRawYoutubeUrl
import com.frostysys.youtube.re.ui.components.buildDownloadSourceUrl
import com.frostysys.youtube.re.ui.components.buildSosYouTubeUrl
import com.frostysys.youtube.re.ui.components.filterAndSortDownloads
import com.frostysys.youtube.re.ui.components.formatRemainingDownloadDetail
import com.frostysys.youtube.re.ui.components.isDirectMediaStreamDownloadUrl
import com.frostysys.youtube.re.update.AppUpdateManager
import com.frostysys.youtube.re.viewmodel.MainViewModel
import com.frostysys.youtube.re.webview.YouTubeOptimizationScripts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Before
  fun setUp() {
    YouTubeOptimizationScripts.dotDomainSupported.set(true)
  }

  @Test
  fun `app name matches YouTube!`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("YouTube!", appName)
  }

  @Test
  fun `converts youtube watch and dot-bypass urls to sosyoutube urls`() {
    assertEquals(
      "https://sosyoutube.com/watch?v=dQw4w9WgXcQ&t=12s",
      buildSosYouTubeUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=12s"),
    )
    assertEquals(
      "https://sosyoutube.com/watch?v=dQw4w9WgXcQ&t=12s",
      buildSosYouTubeUrl("https://m.youtube.com./watch?v=dQw4w9WgXcQ&t=12s"),
    )
    assertEquals(
      "https://sosyoutube.com/watch?v=6iFZ0WZsgbo",
      buildSosYouTubeUrl("https://m.youtube.com/shorts/6iFZ0WZsgbo"),
    )
  }

  @Test
  fun `adds dot to m youtube com for non-shorts video urls only`() {
    assertEquals(
      "https://m.youtube.com./watch?v=dQw4w9WgXcQ",
      YouTubeOptimizationScripts.toDotBypassUrlIfNeeded("https://m.youtube.com/watch?v=dQw4w9WgXcQ"),
    )
    assertNull(
      YouTubeOptimizationScripts.toDotBypassUrlIfNeeded("https://m.youtube.com./watch?v=dQw4w9WgXcQ")
    )
    assertNull(
      YouTubeOptimizationScripts.toDotBypassUrlIfNeeded("https://m.youtube.com/shorts/abc123XYZ")
    )
    assertNull(
      YouTubeOptimizationScripts.toDotBypassUrlIfNeeded("https://m.youtube.com/")
    )
    assertEquals(
      "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
      YouTubeOptimizationScripts.toCleanNonDotUrl("https://m.youtube.com./watch?v=dQw4w9WgXcQ"),
    )
  }

  @Test
  fun `builds m yout-ube com fallback overlay url and computes shorts vs landscape aspect ratios`() {
    assertEquals(
      "https://m.yout-ube.com/watch?v=dQw4w9WgXcQ",
      YouTubeOptimizationScripts.toYoutDashOverlayUrl("https://m.youtube.com./watch?v=dQw4w9WgXcQ"),
    )
    assertEquals(
      "https://m.yout-ube.com/watch?v=abc123XYZ",
      YouTubeOptimizationScripts.toYoutDashOverlayUrl(null, "abc123XYZ"),
    )

    val shortsRatio = YouTubeOptimizationScripts.computeVideoAspectRatio(true, 1080, 1920)
    assertTrue(shortsRatio < 0.7f)
    val landscapeRatio = YouTubeOptimizationScripts.computeVideoAspectRatio(false, 1920, 1080)
    assertTrue(landscapeRatio > 1.7f)

    assertEquals("https://edvanced.ct.ws/youtube/update.apk", AppUpdateManager.APK_DOWNLOAD_URL)

    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = AppSettingsRepository(context)
    assertFalse(repo.settings.value.forceYoutDashOverlayLink)
    assertFalse(repo.settings.value.logoAnimationEnabled)
    assertTrue(repo.settings.value.customFullscreenPlayerEnabled)
    repo.setCustomFullscreenPlayerEnabled(false)
    assertFalse(repo.settings.value.customFullscreenPlayerEnabled)
    assertFalse(AppSettingsRepository(context).settings.value.customFullscreenPlayerEnabled)
    repo.setCustomFullscreenPlayerEnabled(true)
  }

  @Test
  fun `persists setup wizard completion synchronously without startup flash`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo1 = AppSettingsRepository(context)
    repo1.setSetupWizardCompleted(false)
    assertFalse(repo1.settings.value.setupWizardCompleted)

    repo1.setSetupWizardCompleted(true)
    assertTrue(repo1.settings.value.setupWizardCompleted)

    // A newly created repository instance must read true synchronously on init
    val repo2 = AppSettingsRepository(context)
    assertTrue(repo2.settings.value.setupWizardCompleted)
  }

  @Test
  fun `formats total remaining MB across download queue and media notification`() {
    val mb = 1024L * 1024L
    val dummyPending =
      PendingWebDownload("https://example.com/v.mp4", "UA", "", "video/mp4", 10L * mb, "v.mp4", null)
    val queue =
      listOf(
        QueuedDownloadTask("1", "a.mp4", QueueTaskStatus.DOWNLOADING, 0.5f, 5L * mb, 10L * mb, dummyPending),
        QueuedDownloadTask("2", "b.mp4", QueueTaskStatus.QUEUED, 0f, 0L, 15L * mb, dummyPending),
        QueuedDownloadTask("3", "c.mp4", QueueTaskStatus.COMPLETED, 1f, 8L * mb, 8L * mb, dummyPending),
      )
    val totalQueueRemaining = computeTotalQueueRemainingBytes(queue)
    assertEquals(20L * mb, totalQueueRemaining)

    val detail =
      formatRemainingDownloadDetail(
        downloadedBytes = 5L * mb,
        totalBytes = 10L * mb,
        queuedCount = 1,
        totalQueueRemainingBytes = totalQueueRemaining,
      )
    assertTrue(detail.contains("Total 20.0 MB left"))
    assertTrue(detail.contains("+1 queued"))

    val timeRemaining = BackgroundMediaController.formatRemainingTimeText(75, 240)
    assertEquals("02:45 left • 01:15 / 04:00", timeRemaining)
  }

  @Test
  fun `respects 3-day initial grace period and description change for update reminders`() {
    val installTime = 1_000_000_000L
    val oneDayLater = installTime + (1L * 24L * 60L * 60L * 1000L)
    val fourDaysLater = installTime + (4L * 24L * 60L * 60L * 1000L)

    // Within first 3 days -> never remind
    assertFalse(
      AppUpdateManager.shouldRemindForUpdate(
        nowMillis = oneDayLater,
        firstInstallTimestampMs = installTime,
        latestDescription = "Version 2.0 - Faster playback",
        lastInstalledDescription = "",
      )
    )

    // After 3 days with a new description -> remind
    assertTrue(
      AppUpdateManager.shouldRemindForUpdate(
        nowMillis = fourDaysLater,
        firstInstallTimestampMs = installTime,
        latestDescription = "Version 2.0 - Faster playback",
        lastInstalledDescription = "Version 1.0",
      )
    )

    // Once installed (same description) -> never remind again for the same version
    assertFalse(
      AppUpdateManager.shouldRemindForUpdate(
        nowMillis = fourDaysLater,
        firstInstallTimestampMs = installTime,
        latestDescription = "Version 2.0 - Faster playback",
        lastInstalledDescription = "Version 2.0 - Faster playback",
      )
    )

    // When description.txt changes to a new version -> remind again
    assertTrue(
      AppUpdateManager.shouldRemindForUpdate(
        nowMillis = fourDaysLater,
        firstInstallTimestampMs = installTime,
        latestDescription = "Version 2.1 - New overlay enhancements",
        lastInstalledDescription = "Version 2.0 - Faster playback",
      )
    )
  }

  @Test
  fun `converts bin download outputs to mp4 by default and supports custom formats`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val downloader = YouTubeDownloader(context)
    downloader.setDefaultFormat("mp4")

    val guessedFromBin =
      downloader.guessDownloadFileName(
        url = "https://ssyoutube.is/download/file.bin",
        contentDisposition = "attachment; filename=\"videoplayback.bin\"",
        mimeType = "application/octet-stream",
        fallbackTitle = "My Test Video",
      )
    assertEquals("My_Test_Video.mp4", guessedFromBin)
    assertEquals(
      "Sample_Clip.mp4",
      downloader.ensureSafeFilename("Sample_Clip.bin", "application/octet-stream"),
    )

    downloader.setDefaultFormat("mkv")
    assertEquals(
      "Sample_Clip.mkv",
      downloader.ensureSafeFilename("Sample_Clip.bin", "application/octet-stream"),
    )
    downloader.setDefaultFormat("mp4")

    assertTrue(downloader.autoScrollEnabled.value)
    downloader.setAutoScrollEnabled(false)
    assertFalse(downloader.autoScrollEnabled.value)
    downloader.setAutoScrollEnabled(true)
    assertEquals("YouTube! Downloads", YouTubeDownloader.DOWNLOAD_FOLDER_NAME)
  }

  @Test
  fun `filters and sorts downloaded videos by local search query`() {
    val items =
      listOf(
        SavedDownloadItem(
          name = "Grand_Theft_Auto_IV_Trailer.mp4",
          uriString = "file:///1",
          absolutePath = "/1",
          sizeBytes = 5000L,
          mimeType = "video/mp4",
          modifiedAtMillis = 1000L,
        ),
        SavedDownloadItem(
          name = "Jensen_Huang_NVIDIA_Event.mp4",
          uriString = "file:///2",
          absolutePath = "/2",
          sizeBytes = 9000L,
          mimeType = "video/mp4",
          modifiedAtMillis = 3000L,
        ),
        SavedDownloadItem(
          name = "Acoustic_Guitar_Solo.mp3",
          uriString = "file:///3",
          absolutePath = "/3",
          sizeBytes = 2000L,
          mimeType = "audio/mpeg",
          modifiedAtMillis = 2000L,
        ),
      )

    val matched =
      filterAndSortDownloads(
        items = items,
        searchQuery = "jensen nvidia",
        sortOption = DownloadSortOption.DATE_ADDED,
        sortAscending = false,
      )
    assertEquals(1, matched.size)
    assertEquals("Jensen_Huang_NVIDIA_Event.mp4", matched.first().name)

    val allBySize =
      filterAndSortDownloads(
        items = items,
        searchQuery = "",
        sortOption = DownloadSortOption.FILE_SIZE,
        sortAscending = false,
      )
    assertEquals(3, allBySize.size)
    assertEquals("Jensen_Huang_NVIDIA_Event.mp4", allBySize.first().name)
  }

  @Test
  fun `extracts video ids from watch and shorts urls`() {
    assertEquals(
      "dQw4w9WgXcQ",
      YouTubeOptimizationScripts.extractVideoId("https://m.youtube.com./watch?v=dQw4w9WgXcQ&t=12s"),
    )
    assertEquals(
      "abc123XYZ",
      YouTubeOptimizationScripts.extractVideoId("https://m.youtube.com/shorts/abc123XYZ?feature=share"),
    )
    assertEquals("", YouTubeOptimizationScripts.extractVideoId("https://m.youtube.com/"))
  }

  @Test
  fun `blocks ad urls while allowing video playback`() {
    assertTrue(YouTubeOptimizationScripts.shouldBlockRequest("https://m.youtube.com/pagead/conversion"))
    assertTrue(YouTubeOptimizationScripts.shouldBlockRequest("https://googleads.g.doubleclick.net/pagead/view"))
    assertFalse(YouTubeOptimizationScripts.shouldBlockRequest("https://m.youtube.com./watch?v=abc"))
  }

  @Test
  fun `stabilizes watch page state during dot-domain transition without download button flicker`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)

    vm.onPageStarted("https://m.youtube.com./watch?v=M80K51DosFo")
    assertTrue(vm.uiState.value.isWatchPage)
    assertEquals("M80K51DosFo", vm.uiState.value.currentVideoId)

    vm.onPageFinished("https://m.youtube.com/", canGoBack = false)
    vm.onPageMetadataJson("""{"url":"https://m.youtube.com/","videoId":"","title":"YouTube","author":""}""")

    assertTrue(vm.uiState.value.isWatchPage)
    assertEquals("M80K51DosFo", vm.uiState.value.currentVideoId)

    vm.onPageFinished("https://m.youtube.com./watch?v=M80K51DosFo", canGoBack = true)
    assertTrue(vm.uiState.value.isWatchPage)

    vm.onPageFinished("https://m.youtube.com/", canGoBack = false)
    assertFalse(vm.uiState.value.isWatchPage)
  }

  @Test
  fun `normalizes external youtube links from other apps and clears lingering overlay`() {
    assertEquals(
      "https://m.youtube.com./watch?v=dQw4w9WgXcQ&t=12",
      YouTubeOptimizationScripts.normalizeExternalYoutubeUrl("https://youtu.be/dQw4w9WgXcQ?t=12"),
    )
    assertEquals(
      "https://m.youtube.com./watch?v=dQw4w9WgXcQ",
      YouTubeOptimizationScripts.normalizeExternalYoutubeUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
    )
    assertEquals(
      "https://m.youtube.com/shorts/6iFZ0WZsgbo",
      YouTubeOptimizationScripts.normalizeExternalYoutubeUrl("https://youtube.com/shorts/6iFZ0WZsgbo"),
    )
    assertEquals(
      "https://m.youtube.com./watch?v=abc123XYZ",
      YouTubeOptimizationScripts.normalizeExternalYoutubeUrl("vnd.youtube://abc123XYZ"),
    )
    assertNull(YouTubeOptimizationScripts.normalizeExternalYoutubeUrl("https://example.com/watch?v=123"))

    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    vm.onPageStarted("https://m.youtube.com./watch?v=dQw4w9WgXcQ")

    // Home press triggers PiP without leaving a persistent in-app overlay behind
    assertTrue(vm.onHomeButtonPressed())
    assertNull(vm.floatingOverlaySource.value)

    // Manual overlay clears cleanly on return from pop-up or external link launch
    vm.openWebVideoInOverlay()
    assertTrue(vm.floatingOverlaySource.value != null)
    vm.clearOverlayOnReturnToApp()
    assertNull(vm.floatingOverlaySource.value)

    vm.openWebVideoInOverlay()
    vm.openExternalYoutubeUrl("https://youtu.be/M80K51DosFo")
    assertNull(vm.floatingOverlaySource.value)
    assertEquals("https://m.youtube.com./watch?v=M80K51DosFo", vm.consumeInitialUrl())
  }

  @Test
  fun `supports SaveFrom, SSYouTube, and custom download sources with persistence`() {
    // 1. Clean raw YouTube link strips dot-bypass domain so SaveFrom receives a valid link
    assertEquals(
      "https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=12s",
      buildCleanRawYoutubeUrl("https://m.youtube.com./watch?v=dQw4w9WgXcQ&t=12s"),
    )
    assertEquals(
      "https://m.youtube.com/shorts/6iFZ0WZsgbo",
      buildCleanRawYoutubeUrl("https://m.youtube.com/shorts/6iFZ0WZsgbo"),
    )

    // 2. Built-in SSYouTube & SaveFrom URL resolution
    val rawUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
    assertEquals(
      "https://sosyoutube.com/watch?v=dQw4w9WgXcQ",
      buildDownloadSourceUrl(DownloadSource.SSYOUTUBE, rawUrl),
    )
    assertEquals(
      "https://en1.savefrom.net/1-youtube-video-downloader-22wW/",
      DownloadSource.SAVEFROM.baseUrl,
    )
    assertEquals(
      "https://en1.savefrom.net/1-youtube-video-downloader-22wW/",
      buildDownloadSourceUrl(DownloadSource.SAVEFROM, rawUrl),
    )

    // 3. Custom URL template source
    val customTemplateSource =
      DownloadSource(
        id = "custom_cobalt",
        name = "Custom Template",
        baseUrl = "https://myconverter.example/dl?id={id}&u={url}",
        mode = DownloadSourceMode.URL_TEMPLATE,
        isBuiltIn = false,
      )
    val builtCustomUrl = buildDownloadSourceUrl(customTemplateSource, rawUrl)
    assertTrue(builtCustomUrl.startsWith("https://myconverter.example/dl?id=dQw4w9WgXcQ&u="))

    // 4. Direct media stream detection for converter redirects/popups
    assertTrue(
      isDirectMediaStreamDownloadUrl(
        "https://rr2---sn-ab5l6nzy.googlevideo.com/videoplayback?expire=1700000000&mime=video%2Fmp4"
      )
    )
    assertTrue(isDirectMediaStreamDownloadUrl("https://cdn.savefrom.net/files/sample_video.mp4?download=1"))
    assertFalse(isDirectMediaStreamDownloadUrl("https://en1.savefrom.net/1-youtube-video-downloader-22wW/"))

    // 5. Settings repository persistence for default source & custom sources
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = AppSettingsRepository(context)
    repo.setDefaultDownloadSourceId(DownloadSource.ID_SAVEFROM)
    assertEquals(DownloadSource.ID_SAVEFROM, repo.settings.value.defaultDownloadSourceId)
    assertEquals(DownloadSource.ID_SAVEFROM, repo.settings.value.activeDefaultDownloadSource.id)

    repo.addCustomDownloadSource(
      name = "My Y2Mate",
      rawBaseUrl = "https://y2mate.nu/",
      explicitMode = DownloadSourceMode.AUTO_PASTE_TEXTBOX,
      makeDefault = true,
    )
    val addedCustom = repo.settings.value.customDownloadSources.firstOrNull { it.name == "My Y2Mate" }
    assertTrue(addedCustom != null)
    assertEquals(addedCustom!!.id, repo.settings.value.defaultDownloadSourceId)

    // Verify reload from SharedPreferences preserves custom sources & default source
    val repoReloaded = AppSettingsRepository(context)
    assertEquals(addedCustom.id, repoReloaded.settings.value.defaultDownloadSourceId)
    assertTrue(repoReloaded.settings.value.customDownloadSources.any { it.name == "My Y2Mate" })

    // Removing the active custom source falls back to SSYouTube
    repoReloaded.removeCustomDownloadSource(addedCustom.id)
    assertEquals(DownloadSource.ID_SSYOUTUBE, repoReloaded.settings.value.defaultDownloadSourceId)
  }

  @Test
  fun `validates APK headers, FileProvider roots, and direct package installer intents`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val internalDownloads = java.io.File(context.filesDir, YouTubeDownloader.DOWNLOAD_FOLDER_NAME)
    internalDownloads.mkdirs()

    val htmlChallengeFile = java.io.File(internalDownloads, "fake_challenge.apk")
    htmlChallengeFile.writeText("<html><body><script>slowAES</script></body></html>")
    assertFalse(AppUpdateManager.hasApkZipHeader(htmlChallengeFile))

    val validZipApkFile = java.io.File(internalDownloads, "YouTube_Update.apk")
    validZipApkFile.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00))
    assertTrue(AppUpdateManager.hasApkZipHeader(validZipApkFile))

    // Verify FileProvider resolves internal filesDir/YouTube! Downloads path cleanly
    val contentUri =
      androidx.core.content.FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        validZipApkFile,
      )
    assertTrue(contentUri.toString().contains("YouTube_Update.apk"))

    val updateManager = AppUpdateManager(context)
    val installIntent = updateManager.buildInstallApkIntent(contentUri, addNewTask = true)
    assertEquals(android.content.Intent.ACTION_VIEW, installIntent.action)
    assertEquals("application/vnd.android.package-archive", installIntent.type)
    assertTrue((installIntent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    assertTrue((installIntent.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

    val downloader = YouTubeDownloader(context)
    assertEquals(
      "update.apk",
      downloader.ensureSafeFilename("update.apk", "application/vnd.android.package-archive"),
    )
  }
}
