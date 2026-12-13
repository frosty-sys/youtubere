package com.frostysys.youtube.re.download

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.frostysys.youtube.re.MainActivity
import com.frostysys.youtube.re.R
import com.frostysys.youtube.re.model.DownloadTaskState
import com.frostysys.youtube.re.model.PendingWebDownload
import com.frostysys.youtube.re.model.QueueTaskStatus
import com.frostysys.youtube.re.model.QueuedDownloadTask
import com.frostysys.youtube.re.model.SavedDownloadItem
import com.frostysys.youtube.re.model.computeTotalQueueRemainingBytes
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class YouTubeDownloader(private val context: Context) {

  companion object {
    const val DOWNLOAD_FOLDER_NAME = "YouTube! Downloads"
    private const val LEGACY_FOLDER_NAME = "YouTube"
    private const val PREFS_NAME = "youtube_excl_prefs"
    private const val KEY_AUTO_SCROLL_SS = "auto_scroll_ssyoutube"
    private const val KEY_DEFAULT_FORMAT = "default_download_format"
    private const val DL_CHANNEL_ID = "youtube_excl_downloads_channel"
    private const val DL_NOTIFICATION_ID = 4025
  }

  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val queueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val queueMutex = Mutex()

  private val _autoScrollEnabled =
    MutableStateFlow(prefs.getBoolean(KEY_AUTO_SCROLL_SS, true))
  val autoScrollEnabled: StateFlow<Boolean> = _autoScrollEnabled.asStateFlow()

  private val _defaultFormat =
    MutableStateFlow(prefs.getString(KEY_DEFAULT_FORMAT, "mp4") ?: "mp4")
  val defaultFormat: StateFlow<String> = _defaultFormat.asStateFlow()

  private val client =
    OkHttpClient.Builder()
      .connectTimeout(25, TimeUnit.SECONDS)
      .readTimeout(60, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()

  private val _downloadState = MutableStateFlow<DownloadTaskState>(DownloadTaskState.Idle)
  val downloadState: StateFlow<DownloadTaskState> = _downloadState.asStateFlow()

  private val _downloadQueue = MutableStateFlow<List<QueuedDownloadTask>>(emptyList())
  val downloadQueue: StateFlow<List<QueuedDownloadTask>> = _downloadQueue.asStateFlow()

  private val _savedDownloads = MutableStateFlow<List<SavedDownloadItem>>(emptyList())
  val savedDownloads: StateFlow<List<SavedDownloadItem>> = _savedDownloads.asStateFlow()

  private var activeJob: Job? = null
  private var activeTaskId: String? = null
  private var lastNotifUpdateMs: Long = 0L

  init {
    refreshSavedDownloads()
  }

  fun setAutoScrollEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_SCROLL_SS, enabled).apply()
    _autoScrollEnabled.value = enabled
  }

  fun setDefaultFormat(format: String) {
    val clean = format.lowercase().trim().removePrefix(".").ifBlank { "mp4" }
    prefs.edit().putString(KEY_DEFAULT_FORMAT, clean).apply()
    _defaultFormat.value = clean
  }

  @Suppress("DEPRECATION")
  fun getPublicYouTubeDownloadDir(): File {
    val hasWritePerm =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
        ContextCompat.checkSelfPermission(
          context,
          android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED

    val dir =
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && hasWritePerm) {
        File(
          Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
          DOWNLOAD_FOLDER_NAME,
        )
      } else {
        File(
          context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
          DOWNLOAD_FOLDER_NAME,
        )
      }
    if (!dir.exists()) dir.mkdirs()
    return dir
  }

  fun refreshSavedDownloads() {
    queueScope.launch { refreshSavedDownloadsInternal() }
  }

  private fun refreshSavedDownloadsInternal() {
    val collected = mutableListOf<SavedDownloadItem>()
    val seenNames = HashSet<String>()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      runCatching {
        val projection =
          arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.MIME_TYPE,
            MediaStore.Downloads.DATE_MODIFIED,
            MediaStore.Downloads.RELATIVE_PATH,
          )
        val selection =
          "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? OR ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
        val selectionArgs =
          arrayOf("%Download/$DOWNLOAD_FOLDER_NAME%", "%Download/$LEGACY_FOLDER_NAME%")
        val sortOrder = "${MediaStore.Downloads.DATE_MODIFIED} DESC"

        context.contentResolver
          .query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder,
          )
          ?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.MIME_TYPE)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DATE_MODIFIED)

            while (cursor.moveToNext()) {
              val id = cursor.getLong(idCol)
              val name = cursor.getString(nameCol) ?: continue
              val size = cursor.getLong(sizeCol)
              if (size <= 0L) continue
              val rawMime = cursor.getString(mimeCol).orEmpty()
              val mime =
                if (rawMime.isBlank() || rawMime == "application/octet-stream") {
                  guessMimeType(name)
                } else {
                  rawMime
                }
              val dateSec = cursor.getLong(dateCol)
              val contentUri =
                ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
              if (seenNames.add(name)) {
                collected.add(
                  SavedDownloadItem(
                    name = name,
                    uriString = contentUri.toString(),
                    absolutePath = null,
                    sizeBytes = size,
                    mimeType = mime,
                    modifiedAtMillis = dateSec * 1000L,
                  )
                )
              }
            }
          }
      }
    }

    val candidateDirs = buildList {
      @Suppress("DEPRECATION")
      val publicDownloads =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
      if (publicDownloads != null) {
        add(File(publicDownloads, DOWNLOAD_FOLDER_NAME))
        add(File(publicDownloads, LEGACY_FOLDER_NAME))
      }
      val appDownloads =
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
      add(File(appDownloads, DOWNLOAD_FOLDER_NAME))
      add(File(appDownloads, LEGACY_FOLDER_NAME))
    }

    for (dir in candidateDirs) {
      if (!dir.exists() || !dir.canRead()) continue
      dir
        .listFiles()
        ?.filter { it.isFile && it.length() > 0 && !it.name.startsWith(".tmp_") }
        ?.sortedByDescending { it.lastModified() }
        ?.forEach { file ->
          if (seenNames.add(file.name)) {
            collected.add(
              SavedDownloadItem(
                name = file.name,
                uriString = Uri.fromFile(file).toString(),
                absolutePath = file.absolutePath,
                sizeBytes = file.length(),
                mimeType = guessMimeType(file.name),
                modifiedAtMillis = file.lastModified(),
              )
            )
          }
        }
    }

    _savedDownloads.value = collected.sortedByDescending { it.modifiedAtMillis }
  }

  fun deleteSavedDownload(item: SavedDownloadItem) {
    runCatching {
      if (item.absolutePath != null) {
        File(item.absolutePath).delete()
      } else {
        context.contentResolver.delete(Uri.parse(item.uriString), null, null)
      }
    }
    refreshSavedDownloads()
  }

  fun computeMediaCacheSizeBytes(): Long {
    var totalBytes = 0L
    runCatching {
      // 1. App internal cache dir & webview cache
      val cacheDir = context.cacheDir
      if (cacheDir != null && cacheDir.exists()) {
        totalBytes += getDirSizeRecursive(cacheDir)
      }
      val webkitDir = File(context.applicationInfo.dataDir, "app_webview")
      if (webkitDir.exists()) {
        totalBytes += getDirSizeRecursive(webkitDir)
      }
      // 2. External app cache
      val extCache = context.externalCacheDir
      if (extCache != null && extCache.exists()) {
        totalBytes += getDirSizeRecursive(extCache)
      }
    }
    return totalBytes
  }

  private fun getDirSizeRecursive(file: File): Long {
    if (!file.exists()) return 0L
    if (file.isFile) return file.length()
    var sum = 0L
    val children = file.listFiles() ?: return 0L
    for (child in children) {
      sum += if (child.isDirectory) getDirSizeRecursive(child) else child.length()
    }
    return sum
  }

  fun clearMediaCache(): Long {
    val freedBytes = computeMediaCacheSizeBytes()
    runCatching {
      val cacheDir = context.cacheDir
      if (cacheDir != null && cacheDir.exists()) {
        deleteDirContentsRecursive(cacheDir)
      }
      val extCache = context.externalCacheDir
      if (extCache != null && extCache.exists()) {
        deleteDirContentsRecursive(extCache)
      }
      // Clear webview cookies / cache / database if safe
      runCatching {
        android.webkit.WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().removeAllCookies(null)
      }
    }
    refreshSavedDownloads()
    return freedBytes
  }

  private fun deleteDirContentsRecursive(dir: File) {
    val children = dir.listFiles() ?: return
    for (child in children) {
      if (child.isDirectory) {
        deleteDirContentsRecursive(child)
      }
      runCatching { child.delete() }
    }
  }

  fun resetState() {
    if (pendingQueuedCount() == 0 && activeTaskId == null) {
      _downloadState.value = DownloadTaskState.Idle
      cancelSystemDownloadNotification()
    }
  }

  fun cancelActiveDownload() {
    val currentId = activeTaskId
    activeJob?.cancel()
    activeJob = null
    activeTaskId = null
    if (currentId != null) {
      updateQueueItem(currentId) {
        it.copy(status = QueueTaskStatus.CANCELED, errorReason = "Canceled by user")
      }
    }
    if (pendingQueuedCount() == 0) {
      _downloadState.value = DownloadTaskState.Idle
      cancelSystemDownloadNotification()
    } else {
      triggerQueueProcessor()
    }
  }

  fun cancelQueuedTask(taskId: String) {
    if (taskId == activeTaskId) {
      cancelActiveDownload()
      return
    }
    _downloadQueue.update { list ->
      list.map { item ->
        if (item.id == taskId &&
          (item.status == QueueTaskStatus.QUEUED || item.status == QueueTaskStatus.PREPARING)
        ) {
          item.copy(status = QueueTaskStatus.CANCELED, errorReason = "Canceled")
        } else {
          item
        }
      }
    }
  }

  fun removeTaskFromQueue(taskId: String) {
    if (taskId == activeTaskId) {
      cancelActiveDownload()
    }
    _downloadQueue.update { list -> list.filterNot { it.id == taskId } }
  }

  fun retryQueuedTask(taskId: String) {
    _downloadQueue.update { list ->
      list.map { item ->
        if (item.id == taskId) {
          item.copy(
            status = QueueTaskStatus.QUEUED,
            progress = 0f,
            downloadedBytes = 0L,
            errorReason = null,
          )
        } else {
          item
        }
      }
    }
    triggerQueueProcessor()
  }

  fun clearFinishedQueueTasks() {
    _downloadQueue.update { list ->
      list.filter {
        it.status == QueueTaskStatus.QUEUED ||
          it.status == QueueTaskStatus.PREPARING ||
          it.status == QueueTaskStatus.DOWNLOADING
      }
    }
  }

  fun attachActiveJob(job: Job) {
    activeJob = job
  }

  private fun pendingQueuedCount(): Int =
    _downloadQueue.value.count { it.status == QueueTaskStatus.QUEUED }

  private fun updateQueueItem(
    taskId: String,
    transform: (QueuedDownloadTask) -> QueuedDownloadTask,
  ) {
    _downloadQueue.update { list ->
      list.map { if (it.id == taskId) transform(it) else it }
    }
  }

  /**
   * Enqueues a video download into the background download queue manager and processes all queued
   * downloads sequentially while updating per-item, total queue MB left, and notifications.
   */
  fun enqueueDownload(
    pending: PendingWebDownload,
    chosenFileName: String,
    customSafUri: Uri? = null,
    blobDataUriOrBase64: String? = null,
  ): String {
    val safeName = ensureSafeFilename(chosenFileName, pending.mimeType)
    val taskId = UUID.randomUUID().toString()
    val task =
      QueuedDownloadTask(
        id = taskId,
        fileName = safeName,
        status = QueueTaskStatus.QUEUED,
        progress = 0f,
        downloadedBytes = 0L,
        totalBytes = pending.contentLength.coerceAtLeast(0L),
        pending = pending,
        customSafUriString = customSafUri?.toString(),
        blobDataUriOrBase64 = blobDataUriOrBase64,
      )
    _downloadQueue.update { listOf(task) + it }
    val isSignedUrl =
      pending.url.contains("token=", ignoreCase = true) ||
        pending.url.contains("sig=", ignoreCase = true) ||
        pending.url.contains("signature=", ignoreCase = true) ||
        pending.url.contains("expire=", ignoreCase = true)
    if (
      activeJob?.isActive == true &&
        pending.contentLength <= 0L &&
        blobDataUriOrBase64.isNullOrBlank() &&
        !isSignedUrl
    ) {
      probeContentLengthAsync(taskId, pending)
    }
    triggerQueueProcessor()
    return taskId
  }

  private fun probeContentLengthAsync(taskId: String, pending: PendingWebDownload) {
    queueScope.launch {
      runCatching {
        val cookies =
          pending.cookies
            ?: runCatching { CookieManager.getInstance().getCookie(pending.url) }.getOrNull()
        val req =
          Request.Builder()
            .url(pending.url)
            .head()
            .header("User-Agent", pending.userAgent)
            .apply {
              if (!cookies.isNullOrBlank()) header("Cookie", cookies)
            }
            .build()
        client.newCall(req).execute().use { resp ->
          val len = resp.header("Content-Length")?.toLongOrNull() ?: 0L
          if (len > 0L) {
            updateQueueItem(taskId) { item ->
              if (item.totalBytes <= 0L) item.copy(totalBytes = len) else item
            }
          }
        }
      }
    }
  }

  private fun triggerQueueProcessor() {
    if (activeJob?.isActive == true) return
    activeJob =
      queueScope.launch {
        queueMutex.withLock {
          while (true) {
            val nextTask =
              _downloadQueue.value.lastOrNull { it.status == QueueTaskStatus.QUEUED } ?: break
            activeTaskId = nextTask.id
            executeQueuedTask(nextTask)
            activeTaskId = null
          }
        }
      }
  }

  private suspend fun executeQueuedTask(task: QueuedDownloadTask) {
    val safeName = ensureSafeFilename(task.fileName, task.pending.mimeType)
    val mime = guessMimeType(safeName)
    val tempFiles = mutableListOf<File>()
    val customSafUri = task.customSafUriString?.let { Uri.parse(it) }

    try {
      updateQueueItem(task.id) {
        it.copy(status = QueueTaskStatus.PREPARING, progress = 0f, errorReason = null)
      }
      val totalQueueLeft = computeTotalQueueRemainingBytes(_downloadQueue.value)
      _downloadState.value =
        DownloadTaskState.Preparing(
          fileName = safeName,
          queuedCount = pendingQueuedCount(),
          totalQueueRemainingBytes = totalQueueLeft,
        )
      postSystemDownloadNotification(safeName, -1, 0L, totalQueueLeft, pendingQueuedCount())

      val tempFile = File.createTempFile("yt_dl_", ".tmp", context.cacheDir)
      tempFiles.add(tempFile)

      if (!task.blobDataUriOrBase64.isNullOrBlank()) {
        val base64Payload =
          task.blobDataUriOrBase64.substringAfter("base64,", task.blobDataUriOrBase64)
        val bytes = Base64.decode(base64Payload, Base64.DEFAULT)
        tempFile.writeBytes(bytes)
        val total = bytes.size.toLong()
        updateQueueItem(task.id) {
          it.copy(
            status = QueueTaskStatus.DOWNLOADING,
            progress = 1f,
            downloadedBytes = total,
            totalBytes = total,
          )
        }
        val queueLeft = computeTotalQueueRemainingBytes(_downloadQueue.value)
        _downloadState.value =
          DownloadTaskState.Downloading(
            fileName = safeName,
            progress = 1f,
            downloadedBytes = total,
            totalBytes = total,
            queuedCount = pendingQueuedCount(),
            totalQueueRemainingBytes = queueLeft,
          )
      } else {
        streamUrlToFile(task.pending, safeName, tempFile, task.id)
      }

      if (!tempFile.exists() || tempFile.length() <= 0L) {
        throw IllegalStateException("Downloaded file was empty.")
      }

      val (desc, savedItem) =
        commitTempFileToDestination(tempFile, safeName, mime, customSafUri)
      refreshSavedDownloads()
      updateQueueItem(task.id) {
        it.copy(
          status = QueueTaskStatus.COMPLETED,
          progress = 1f,
          downloadedBytes = savedItem?.sizeBytes ?: tempFile.length(),
          totalBytes = savedItem?.sizeBytes ?: tempFile.length(),
          savedItem = savedItem,
        )
      }
      if (pendingQueuedCount() == 0) {
        _downloadState.value = DownloadTaskState.Completed(safeName, desc, savedItem)
        postCompletedSystemNotification(safeName, desc)
      }
    } catch (ce: CancellationException) {
      updateQueueItem(task.id) {
        it.copy(status = QueueTaskStatus.CANCELED, errorReason = "Download canceled")
      }
      if (pendingQueuedCount() == 0) {
        _downloadState.value = DownloadTaskState.Idle
        cancelSystemDownloadNotification()
      }
      throw ce
    } catch (e: Exception) {
      val reason = e.localizedMessage ?: "Download failed. Please try again."
      updateQueueItem(task.id) {
        it.copy(status = QueueTaskStatus.FAILED, errorReason = reason)
      }
      if (pendingQueuedCount() == 0) {
        _downloadState.value = DownloadTaskState.Failed(safeName, reason)
        cancelSystemDownloadNotification()
      }
    } finally {
      tempFiles.forEach { runCatching { it.delete() } }
      refreshSavedDownloads()
    }
  }

  /**
   * Normalizes download filenames and converts any `.bin` / `.dat` / `.tmp` / unknown extensions
   * into `.mp4` (or the user's configured default format) so videos always download as playable MP4s.
   */
  fun guessDownloadFileName(
    url: String,
    contentDisposition: String?,
    mimeType: String?,
    fallbackTitle: String,
  ): String {
    val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
    val sanitizedTitle =
      fallbackTitle
        .replace(Regex("[^a-zA-Z0-9._\\- ]"), "")
        .trim()
        .replace(Regex("\\s+"), "_")
        .take(48)

    val rawExt =
      if (guessed.contains('.')) guessed.substringAfterLast('.', "").lowercase() else ""

    val invalidOrBinaryExts =
      setOf("", "bin", "dat", "tmp", "unk", "octet-stream", "html", "htm", "php", "asp")

    val preferredVideoExt = _defaultFormat.value.ifBlank { "mp4" }

    val ext =
      when {
        rawExt !in invalidOrBinaryExts -> rawExt
        mimeType?.contains("mpeg") == true || mimeType?.contains("mp3") == true -> "mp3"
        mimeType?.contains("audio/mp4") == true || mimeType?.contains("m4a") == true -> "m4a"
        mimeType?.contains("audio/webm") == true || mimeType?.contains("ogg") == true -> "ogg"
        mimeType?.contains("video/webm") == true -> "webm"
        else -> preferredVideoExt
      }

    val rawBase = guessed.substringBeforeLast('.')
    val isGenericBase =
      rawBase.isBlank() ||
        rawBase.equals("download", ignoreCase = true) ||
        rawBase.equals("videoplayback", ignoreCase = true) ||
        rawBase.equals("file", ignoreCase = true) ||
        rawBase.equals("stream", ignoreCase = true)

    val base =
      if (isGenericBase) {
        sanitizedTitle.ifBlank { "youtube_video" }
      } else {
        rawBase.ifBlank { sanitizedTitle.ifBlank { "youtube_video" } }
      }
    return "${base}.${ext}"
  }

  suspend fun startWebDownload(
    pending: PendingWebDownload,
    chosenFileName: String,
    customSafUri: Uri? = null,
    blobDataUriOrBase64: String? = null,
  ) {
    val safeName = ensureSafeFilename(chosenFileName, pending.mimeType)
    val taskId = UUID.randomUUID().toString()
    val task =
      QueuedDownloadTask(
        id = taskId,
        fileName = safeName,
        status = QueueTaskStatus.QUEUED,
        progress = 0f,
        downloadedBytes = 0L,
        totalBytes = pending.contentLength.coerceAtLeast(0L),
        pending = pending,
        customSafUriString = customSafUri?.toString(),
        blobDataUriOrBase64 = blobDataUriOrBase64,
      )
    _downloadQueue.update { listOf(task) + it }
    withContext(Dispatchers.IO) {
      queueMutex.withLock {
        val current = _downloadQueue.value.firstOrNull { it.id == taskId } ?: return@withLock
        if (current.status == QueueTaskStatus.QUEUED) {
          activeTaskId = taskId
          executeQueuedTask(current)
          activeTaskId = null
        }
      }
    }
  }

  private suspend fun streamUrlToFile(
    pending: PendingWebDownload,
    fileName: String,
    targetFile: File,
    taskId: String? = null,
  ) {
    val cookies =
      pending.cookies
        ?: runCatching { CookieManager.getInstance().getCookie(pending.url) }.getOrNull()

    val isGoogleVideo = pending.url.contains("googlevideo.com", ignoreCase = true)
    val effectiveReferer =
      when {
        isGoogleVideo -> "https://www.youtube.com/"
        !pending.refererUrl.isNullOrBlank() -> pending.refererUrl
        else ->
          runCatching {
            val u = Uri.parse(pending.url)
            if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}/"
            else null
          }.getOrNull()
      }

    fun buildRequest(includeCookiesAndReferer: Boolean): Request {
      val ua =
        pending.userAgent.ifBlank {
          "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        }
      return Request.Builder()
        .url(pending.url)
        .header("User-Agent", ua)
        .header("Accept", "*/*")
        .apply {
          if (includeCookiesAndReferer) {
            if (!cookies.isNullOrBlank() && !isGoogleVideo) {
              header("Cookie", cookies)
            }
            if (!effectiveReferer.isNullOrBlank()) {
              header("Referer", effectiveReferer)
            }
          }
        }
        .build()
    }

    var response = client.newCall(buildRequest(includeCookiesAndReferer = true)).execute()
    if (!response.isSuccessful && response.code in listOf(400, 401, 403, 405)) {
      response.close()
      response = client.newCall(buildRequest(includeCookiesAndReferer = false)).execute()
    }

    response.use { resp ->
      if (!resp.isSuccessful) {
        throw IllegalStateException("Server returned HTTP ${resp.code}")
      }
      val body = resp.body ?: throw IllegalStateException("Empty download response")
      val contentType = resp.header("Content-Type").orEmpty().lowercase()
      if (contentType.contains("text/html")) {
        throw IllegalStateException("Link returned a webpage instead of media. Please click the direct MP4 download button.")
      }
      val total = body.contentLength().takeIf { it > 0L } ?: pending.contentLength
      val buffer = ByteArray(16 * 1024)
      var downloaded = 0L

      FileOutputStream(targetFile).use { out ->
        body.byteStream().use { input ->
          while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            out.write(buffer, 0, read)
            downloaded += read
            val frac =
              if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else -1f
            if (taskId != null) {
              updateQueueItem(taskId) {
                it.copy(
                  status = QueueTaskStatus.DOWNLOADING,
                  progress = frac,
                  downloadedBytes = downloaded,
                  totalBytes = total,
                )
              }
            }
            val totalQueueLeft = computeTotalQueueRemainingBytes(_downloadQueue.value)
            val queuedRemaining = pendingQueuedCount()
            _downloadState.value =
              DownloadTaskState.Downloading(
                fileName = fileName,
                progress = frac,
                downloadedBytes = downloaded,
                totalBytes = total,
                queuedCount = queuedRemaining,
                totalQueueRemainingBytes = totalQueueLeft,
              )

            val nowMs = System.currentTimeMillis()
            if (nowMs - lastNotifUpdateMs >= 700L) {
              lastNotifUpdateMs = nowMs
              val pct = if (frac >= 0f) (frac * 100).toInt() else -1
              postSystemDownloadNotification(
                fileName = fileName,
                progressPct = pct,
                fileRemainingBytes = (total - downloaded).coerceAtLeast(0L),
                totalQueueRemainingBytes = totalQueueLeft,
                queuedCount = queuedRemaining,
              )
            }
          }
        }
      }
    }
  }

  private fun postSystemDownloadNotification(
    fileName: String,
    progressPct: Int,
    fileRemainingBytes: Long,
    totalQueueRemainingBytes: Long,
    queuedCount: Int,
  ) {
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    ensureDownloadChannel()

    val effectiveTotalLeft = maxOf(fileRemainingBytes, totalQueueRemainingBytes)
    val totalLeftMb = effectiveTotalLeft / (1024.0 * 1024.0)
    val subtitle =
      buildString {
        if (effectiveTotalLeft > 0L) {
          append(String.format(Locale.US, "Total %.1f MB left", totalLeftMb))
        } else {
          append("Downloading...")
        }
        if (queuedCount > 0) {
          append(" • +$queuedCount queued")
        }
      }

    val openIntent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val pi =
      PendingIntent.getActivity(
        context,
        512,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val builder =
      NotificationCompat.Builder(context, DL_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_youtube_logo)
        .setContentTitle(fileName)
        .setContentText(subtitle)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(pi)
        .setPriority(NotificationCompat.PRIORITY_LOW)

    if (progressPct >= 0) {
      builder.setProgress(100, progressPct.coerceIn(0, 100), false)
    } else {
      builder.setProgress(100, 0, true)
    }

    runCatching {
      NotificationManagerCompat.from(context).notify(DL_NOTIFICATION_ID, builder.build())
    }
  }

  private fun postCompletedSystemNotification(fileName: String, description: String) {
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    ensureDownloadChannel()

    val notif =
      NotificationCompat.Builder(context, DL_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_youtube_logo)
        .setContentTitle("Downloaded: $fileName")
        .setContentText(description)
        .setOngoing(false)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()

    runCatching {
      NotificationManagerCompat.from(context).notify(DL_NOTIFICATION_ID, notif)
    }
  }

  private fun cancelSystemDownloadNotification() {
    runCatching {
      NotificationManagerCompat.from(context).cancel(DL_NOTIFICATION_ID)
    }
  }

  private fun ensureDownloadChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      if (nm.getNotificationChannel(DL_CHANNEL_ID) == null) {
        val channel =
          NotificationChannel(
            DL_CHANNEL_ID,
            "YouTube! Downloads",
            NotificationManager.IMPORTANCE_LOW,
          )
        nm.createNotificationChannel(channel)
      }
    }
  }

  private fun commitTempFileToDestination(
    sourceTempFile: File,
    fileName: String,
    mimeType: String,
    customSafUri: Uri?,
  ): Pair<String, SavedDownloadItem?> {
    if (customSafUri != null) {
      context.contentResolver.openOutputStream(customSafUri)?.use { out ->
        FileInputStream(sourceTempFile).use { it.copyTo(out) }
      } ?: throw IllegalStateException("Could not write to selected location.")
      val item =
        SavedDownloadItem(
          name = fileName,
          uriString = customSafUri.toString(),
          absolutePath = null,
          sizeBytes = sourceTempFile.length(),
          mimeType = mimeType,
          modifiedAtMillis = System.currentTimeMillis(),
        )
      return "Saved as $fileName" to item
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val mediaStoreSaved =
        runCatching {
          val resolver = context.contentResolver
          var finalName = fileName
          var insertedUri: Uri? = null
          for (attempt in 0..5) {
            val candidateName =
              if (attempt == 0) {
                fileName
              } else {
                val base = fileName.substringBeforeLast('.')
                val ext = fileName.substringAfterLast('.', "")
                if (ext.isNotEmpty()) "$base($attempt).$ext" else "$base($attempt)"
              }
            val values =
              ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, candidateName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                  MediaStore.Downloads.RELATIVE_PATH,
                  "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_FOLDER_NAME",
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
              }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
              finalName = candidateName
              insertedUri = uri
              break
            }
          }

          val uri =
            insertedUri
              ?: throw IllegalStateException("Failed to create file in Downloads/$DOWNLOAD_FOLDER_NAME.")

          try {
            resolver.openOutputStream(uri)?.use { out ->
              FileInputStream(sourceTempFile).use { it.copyTo(out) }
            } ?: throw IllegalStateException("Failed to open Downloads/$DOWNLOAD_FOLDER_NAME stream.")

            val updateValues =
              ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
              }
            resolver.update(uri, updateValues, null, null)

            val item =
              SavedDownloadItem(
                name = finalName,
                uriString = uri.toString(),
                absolutePath = null,
                sizeBytes = sourceTempFile.length(),
                mimeType = mimeType,
                modifiedAtMillis = System.currentTimeMillis(),
              )
            "Downloads/$DOWNLOAD_FOLDER_NAME/$finalName" to item
          } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
          }
        }.getOrNull()

      if (mediaStoreSaved != null) {
        return mediaStoreSaved
      }
    }

    val targetDir = getPublicYouTubeDownloadDir()
    val destFile = resolveUniqueFile(targetDir, fileName)
    FileInputStream(sourceTempFile).use { input ->
      FileOutputStream(destFile).use { output -> input.copyTo(output) }
    }
    MediaScannerConnection.scanFile(
      context,
      arrayOf(destFile.absolutePath),
      arrayOf(mimeType),
      null,
    )
    val item =
      SavedDownloadItem(
        name = destFile.name,
        uriString = Uri.fromFile(destFile).toString(),
        absolutePath = destFile.absolutePath,
        sizeBytes = destFile.length(),
        mimeType = mimeType,
        modifiedAtMillis = destFile.lastModified(),
      )
    return "Downloads/$DOWNLOAD_FOLDER_NAME/${destFile.name}" to item
  }

  private fun resolveUniqueFile(dir: File, desiredName: String): File {
    var candidate = File(dir, desiredName)
    if (!candidate.exists()) return candidate
    val base = desiredName.substringBeforeLast('.')
    val ext = desiredName.substringAfterLast('.', "")
    var index = 1
    while (candidate.exists()) {
      val suffix = if (ext.isNotEmpty()) "$base($index).$ext" else "$base($index)"
      candidate = File(dir, suffix)
      index++
    }
    return candidate
  }

  fun ensureSafeFilename(rawName: String, mimeType: String?): String {
    val trimmed = rawName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
    val preferredVideoExt = _defaultFormat.value.ifBlank { "mp4" }
    val fallbackExt =
      when {
        mimeType?.contains("mpeg") == true || mimeType?.contains("mp3") == true -> "mp3"
        mimeType?.contains("audio/mp4") == true || mimeType?.contains("m4a") == true -> "m4a"
        mimeType?.contains("webm") == true -> "webm"
        else -> preferredVideoExt
      }
    val base = trimmed.ifBlank { "youtube_video" }
    if (!base.contains('.')) {
      return "$base.$fallbackExt"
    }
    val currentExt = base.substringAfterLast('.', "").lowercase()
    val nameWithoutExt = base.substringBeforeLast('.').ifBlank { "youtube_video" }
    if (currentExt in setOf("bin", "dat", "tmp", "unk", "octet-stream", "")) {
      return "$nameWithoutExt.$fallbackExt"
    }
    return "$nameWithoutExt.$currentExt"
  }

  private fun guessMimeType(name: String): String =
    when {
      name.endsWith(".apk", ignoreCase = true) -> "application/vnd.android.package-archive"
      name.endsWith(".mp4", ignoreCase = true) -> "video/mp4"
      name.endsWith(".mkv", ignoreCase = true) -> "video/x-matroska"
      name.endsWith(".webm", ignoreCase = true) -> "video/webm"
      name.endsWith(".m4a", ignoreCase = true) -> "audio/mp4"
      name.endsWith(".mp3", ignoreCase = true) -> "audio/mpeg"
      name.endsWith(".ogg", ignoreCase = true) -> "audio/ogg"
      else -> "video/mp4"
    }
}
