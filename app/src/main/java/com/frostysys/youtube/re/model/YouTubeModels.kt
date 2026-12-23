package com.frostysys.youtube.re.model

enum class DownloadSortOption(val label: String) {
  DATE_ADDED("Date Added"),
  FILE_SIZE("File Size"),
  ALPHABETICAL("A–Z"),
}

enum class QueueTaskStatus(val label: String) {
  QUEUED("Queued"),
  PREPARING("Starting"),
  DOWNLOADING("Downloading"),
  COMPLETED("Completed"),
  FAILED("Failed"),
  CANCELED("Canceled"),
}

enum class DownloadSourceMode(val label: String) {
  SOS_DOMAIN_REWRITE("Link Rewrite (sosyoutube)"),
  AUTO_PASTE_TEXTBOX("Copy & Paste into Text Box"),
  URL_TEMPLATE("URL Template ({url} / {id})"),
}

enum class YouTubeThemeMode(val label: String, val jsKey: String) {
  SYSTEM_AUTO("System Auto", "auto"),
  LIGHT("Light", "light"),
  DARK("Dark", "dark"),
}

data class DownloadSource(
  val id: String,
  val name: String,
  val baseUrl: String,
  val mode: DownloadSourceMode,
  val isBuiltIn: Boolean = false,
) {
  companion object {
    const val ID_SSYOUTUBE = "ssyoutube"
    const val ID_SAVEFROM = "savefrom"
    const val SAVEFROM_URL = "https://en1.savefrom.net/1-youtube-video-downloader-22wW/"

    val SSYOUTUBE =
      DownloadSource(
        id = ID_SSYOUTUBE,
        name = "SSYouTube",
        baseUrl = "https://sosyoutube.com",
        mode = DownloadSourceMode.SOS_DOMAIN_REWRITE,
        isBuiltIn = true,
      )

    val SAVEFROM =
      DownloadSource(
        id = ID_SAVEFROM,
        name = "SaveFrom",
        baseUrl = SAVEFROM_URL,
        mode = DownloadSourceMode.AUTO_PASTE_TEXTBOX,
        isBuiltIn = true,
      )

    val BUILT_IN_SOURCES: List<DownloadSource> = listOf(SSYOUTUBE, SAVEFROM)
  }
}

data class QueuedDownloadTask(
  val id: String,
  val fileName: String,
  val status: QueueTaskStatus,
  val progress: Float = 0f,
  val downloadedBytes: Long = 0L,
  val totalBytes: Long = 0L,
  val pending: PendingWebDownload,
  val customSafUriString: String? = null,
  val blobDataUriOrBase64: String? = null,
  val savedItem: SavedDownloadItem? = null,
  val errorReason: String? = null,
) {
  val remainingBytes: Long
    get() = if (totalBytes > downloadedBytes) (totalBytes - downloadedBytes) else 0L
}

fun computeTotalQueueRemainingBytes(queue: List<QueuedDownloadTask>): Long =
  queue
    .filter {
      it.status == QueueTaskStatus.QUEUED ||
        it.status == QueueTaskStatus.PREPARING ||
        it.status == QueueTaskStatus.DOWNLOADING
    }
    .sumOf { it.remainingBytes }

sealed interface DownloadTaskState {
  data object Idle : DownloadTaskState

  data class Preparing(
    val fileName: String,
    val queuedCount: Int = 0,
    val totalQueueRemainingBytes: Long = 0L,
  ) : DownloadTaskState

  data class Downloading(
    val fileName: String,
    val progress: Float,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val queuedCount: Int = 0,
    val totalQueueRemainingBytes: Long = 0L,
  ) : DownloadTaskState {
    val remainingBytes: Long
      get() = if (totalBytes > downloadedBytes) (totalBytes - downloadedBytes) else 0L

    val effectiveTotalRemainingBytes: Long
      get() = maxOf(remainingBytes, totalQueueRemainingBytes)
  }

  data class Completed(
    val fileName: String,
    val destinationDescription: String,
    val item: SavedDownloadItem?,
  ) : DownloadTaskState

  data class Failed(val fileName: String, val reason: String) : DownloadTaskState
}

data class PendingWebDownload(
  val url: String,
  val userAgent: String,
  val contentDisposition: String,
  val mimeType: String,
  val contentLength: Long,
  val suggestedFileName: String,
  val cookies: String?,
  val refererUrl: String? = null,
)

data class SavedDownloadItem(
  val name: String,
  val uriString: String,
  val absolutePath: String?,
  val sizeBytes: Long,
  val mimeType: String,
  val modifiedAtMillis: Long,
)

data class VideoMetadata(
  val videoId: String = "",
  val title: String = "YouTube Video",
  val author: String = "",
  val watchUrl: String = "",
  val isShorts: Boolean = false,
  val videoWidth: Int = 16,
  val videoHeight: Int = 9,
  val streamUrl: String = "",
)

data class PlaybackState(
  val isPlaying: Boolean = false,
  val videoId: String = "",
  val title: String = "YouTube Video",
  val author: String = "",
  val watchUrl: String = "",
  val isShorts: Boolean = false,
  val videoWidth: Int = 16,
  val videoHeight: Int = 9,
  val streamUrl: String = "",
  val currentPositionSec: Int = 0,
  val durationSec: Int = 0,
  val isLocalMedia: Boolean = false,
  val localItem: SavedDownloadItem? = null,
) {
  val remainingSec: Int
    get() = (durationSec - currentPositionSec).coerceAtLeast(0)
}

sealed interface FloatingOverlaySource {
  data class WebVideo(
    val videoId: String,
    val title: String,
    val watchUrl: String,
    val isShorts: Boolean = false,
    val videoWidth: Int = 16,
    val videoHeight: Int = 9,
    val streamUrl: String = "",
    val currentPositionSec: Int = 0,
    val durationSec: Int = 0,
    val forceYoutDash: Boolean = false,
  ) : FloatingOverlaySource

  data class LocalMedia(
    val item: SavedDownloadItem,
    val startPositionMs: Int = 0,
  ) : FloatingOverlaySource
}

data class AppSettingsState(
  val setupWizardCompleted: Boolean = false,
  val googleSignedIn: Boolean = false,
  val logoAnimationEnabled: Boolean = false,
  val autoScrollEnabled: Boolean = true,
  val defaultFormat: String = "mp4",
  val defaultDownloadSourceId: String = DownloadSource.ID_SSYOUTUBE,
  val customDownloadSources: List<DownloadSource> = emptyList(),
  val backgroundOverlayEnabled: Boolean = true,
  val overlayCustomControlsEnabled: Boolean = true,
  val overlayShowNextPrev: Boolean = false,
  val overlayDefaultVideoSizePercent: Int = 78,
  val overlayDefaultShortsSizePercent: Int = 44,
  val customFullscreenPlayerEnabled: Boolean = true,
  val forceYoutDashOverlayLink: Boolean = false,
  val youtubeThemeMode: YouTubeThemeMode = YouTubeThemeMode.SYSTEM_AUTO,
  val mediaNotificationEnabled: Boolean = true,
  val notifShowThumbnail: Boolean = true,
  val notifShowTimeLeft: Boolean = true,
  val notifShowNextPrev: Boolean = true,
  val inAppUpdateRemindersEnabled: Boolean = true,
  val systemUpdateNotificationEnabled: Boolean = true,
) {
  val allDownloadSources: List<DownloadSource>
    get() = DownloadSource.BUILT_IN_SOURCES + customDownloadSources

  val activeDefaultDownloadSource: DownloadSource
    get() =
      allDownloadSources.firstOrNull { it.id == defaultDownloadSourceId }
        ?: DownloadSource.SSYOUTUBE
}

data class UpdateCheckState(
  val isChecking: Boolean = false,
  val latestDescription: String = "",
  val lastInstalledDescription: String = "",
  val hasUpdateAvailable: Boolean = false,
  val shouldShowReminder: Boolean = false,
  val isWithinInitialGracePeriod: Boolean = false,
  val daysSinceFirstInstall: Int = 0,
  val isDownloadingApk: Boolean = false,
  val downloadProgress: Float = 0f,
  val downloadedBytes: Long = 0L,
  val totalBytes: Long = 0L,
  val downloadedApkPath: String? = null,
  val statusMessage: String = "",
  val errorMessage: String? = null,
) {
  val remainingBytes: Long
    get() = if (totalBytes > downloadedBytes) (totalBytes - downloadedBytes) else 0L
}

enum class SettingsCategory(val title: String) {
  OVERVIEW("All Categories"),
  ACCOUNT_SETUP("Account & Setup"),
  BACKGROUND_OVERLAY("Background Play & Overlay"),
  NOTIFICATION("Playback Notification"),
  DOWNLOADS("Downloads & Converter"),
  STORAGE_CACHE("Storage & Cache"),
  APPEARANCE("Appearance"),
  UPDATES("Updates"),
}

data class WebUiState(
  val isInitialLoading: Boolean = true,
  val loadProgress: Int = 8,
  val isPageLoading: Boolean = true,
  val isOffline: Boolean = false,
  val currentUrl: String = "https://m.youtube.com/",
  val canGoBack: Boolean = false,
  val isWatchPage: Boolean = false,
  val currentVideoId: String = "",
  val isFullscreenVideo: Boolean = false,
  val isLowRamDevice: Boolean = true,
  val videoMetadata: VideoMetadata = VideoMetadata(),
)
