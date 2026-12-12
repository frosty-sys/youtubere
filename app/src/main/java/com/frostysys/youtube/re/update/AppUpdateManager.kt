package com.frostysys.youtube.re.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.frostysys.youtube.re.MainActivity
import com.frostysys.youtube.re.R
import com.frostysys.youtube.re.download.YouTubeDownloader
import com.frostysys.youtube.re.model.AppSettingsState
import com.frostysys.youtube.re.model.UpdateCheckState
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.PushbackInputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class AppUpdateManager(private val context: Context) {

  companion object {
    const val DESCRIPTION_URL = "https://edvanced.ct.ws/youtube/description.txt"
    const val APK_DOWNLOAD_URL = "https://edvanced.ct.ws/youtube/update.apk"

    private const val PREFS_NAME = "youtube_excl_update_prefs"
    private const val KEY_FIRST_INSTALL_TS = "first_install_timestamp_ms_v1"
    private const val KEY_LAST_INSTALLED_DESC = "last_installed_description_v1"
    private const val KEY_LAST_FETCHED_DESC = "last_fetched_description_v1"
    private const val KEY_LAST_DISMISSED_DESC = "last_dismissed_description_v1"
    private const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    const val THREE_DAYS_MS = 3L * 24L * 60L * 60L * 1000L
    private const val UPDATE_CHANNEL_ID = "youtube_excl_updates_channel"
    private const val UPDATE_NOTIFICATION_ID = 5024

    /**
     * Verifies that a file begins with the ZIP/APK magic bytes (`PK\x03\x04`) so HTML challenge or
     * error pages are never mistaken for an installable APK package.
     */
    fun hasApkZipHeader(file: File): Boolean {
      if (!file.exists() || !file.isFile || file.length() < 4L) return false
      return runCatching {
        FileInputStream(file).use { input ->
          val header = ByteArray(4)
          val read = input.read(header)
          read == 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
        }
      }.getOrDefault(false)
    }

    /**
     * Pure helper for determining whether an automatic update reminder should be shown.
     * - Never reminds during the first 3 days from initial install (`firstInstallTimestampMs`).
     * - Never reminds if `latestDescription` is blank or identical to `lastInstalledDescription`.
     */
    fun shouldRemindForUpdate(
      nowMillis: Long,
      firstInstallTimestampMs: Long,
      latestDescription: String,
      lastInstalledDescription: String,
      lastDismissedDescription: String = "",
      remindersEnabled: Boolean = true,
    ): Boolean {
      if (!remindersEnabled) return false
      val cleanLatest = latestDescription.trim()
      if (cleanLatest.isEmpty()) return false
      if (nowMillis - firstInstallTimestampMs < THREE_DAYS_MS) return false
      if (cleanLatest == lastInstalledDescription.trim()) return false
      if (cleanLatest == lastDismissedDescription.trim()) return false
      return true
    }
  }

  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var downloadJob: Job? = null

  private val httpClient =
    OkHttpClient.Builder()
      .connectTimeout(25, TimeUnit.SECONDS)
      .readTimeout(60, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()

  init {
    // Initialize firstInstallTimestampMs ONCE on first install; NEVER reset on updates
    if (!prefs.contains(KEY_FIRST_INSTALL_TS)) {
      prefs.edit().putLong(KEY_FIRST_INSTALL_TS, System.currentTimeMillis()).commit()
    }
  }

  fun getFirstInstallTimestampMs(): Long {
    val existing = prefs.getLong(KEY_FIRST_INSTALL_TS, 0L)
    if (existing > 0L) return existing
    val now = System.currentTimeMillis()
    prefs.edit().putLong(KEY_FIRST_INSTALL_TS, now).commit()
    return now
  }

  private val _updateState =
    MutableStateFlow(
      run {
        val firstTs = getFirstInstallTimestampMs()
        val now = System.currentTimeMillis()
        val elapsedMs = (now - firstTs).coerceAtLeast(0L)
        val cachedLatest = prefs.getString(KEY_LAST_FETCHED_DESC, "").orEmpty()
        val installedDesc = prefs.getString(KEY_LAST_INSTALLED_DESC, "").orEmpty()
        val hasNew = cachedLatest.isNotBlank() && cachedLatest.trim() != installedDesc.trim()
        UpdateCheckState(
          latestDescription = cachedLatest,
          lastInstalledDescription = installedDesc,
          hasUpdateAvailable = hasNew,
          isWithinInitialGracePeriod = elapsedMs < THREE_DAYS_MS,
          daysSinceFirstInstall = (elapsedMs / (24L * 60L * 60L * 1000L)).toInt(),
        )
      }
    )
  val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

  /**
   * Checks for updates by loading `description.txt` with JavaScript enabled (solving any JS challenge),
   * compares against `lastInstalledDescription`, and applies the 3-day grace period rule.
   */
  fun checkForUpdates(
    settings: AppSettingsState,
    isPostSetupWizardCheck: Boolean = false,
  ) {
    if (_updateState.value.isChecking) return
    _updateState.update { it.copy(isChecking = true, errorMessage = null) }

    scope.launch {
      val description = fetchDescriptionWithJavaScript()
      val now = System.currentTimeMillis()
      val firstInstallTs = getFirstInstallTimestampMs()
      val elapsedMs = (now - firstInstallTs).coerceAtLeast(0L)
      val withinThreeDays = elapsedMs < THREE_DAYS_MS
      val daysElapsed = (elapsedMs / (24L * 60L * 60L * 1000L)).toInt()

      val installedDesc = prefs.getString(KEY_LAST_INSTALLED_DESC, "").orEmpty()
      val dismissedDesc = prefs.getString(KEY_LAST_DISMISSED_DESC, "").orEmpty()

      if (!description.isNullOrBlank()) {
        val cleanDesc = description.trim()
        prefs.edit().putString(KEY_LAST_FETCHED_DESC, cleanDesc).apply()

        val isDifferentFromInstalled = cleanDesc != installedDesc.trim()
        val shouldRemind =
          if (isPostSetupWizardCheck) {
            // Right after completing Setup Wizard, show if a new description exists and user allows in-app reminders
            isDifferentFromInstalled && settings.inAppUpdateRemindersEnabled
          } else {
            shouldRemindForUpdate(
              nowMillis = now,
              firstInstallTimestampMs = firstInstallTs,
              latestDescription = cleanDesc,
              lastInstalledDescription = installedDesc,
              lastDismissedDescription = dismissedDesc,
              remindersEnabled = settings.inAppUpdateRemindersEnabled,
            )
          }

        _updateState.update {
          it.copy(
            isChecking = false,
            latestDescription = cleanDesc,
            lastInstalledDescription = installedDesc,
            hasUpdateAvailable = isDifferentFromInstalled,
            shouldShowReminder = shouldRemind,
            isWithinInitialGracePeriod = withinThreeDays,
            daysSinceFirstInstall = daysElapsed,
            errorMessage = null,
          )
        }

        if (
          shouldRemind &&
            !withinThreeDays &&
            settings.systemUpdateNotificationEnabled
        ) {
          postSystemUpdateNotification(cleanDesc)
        }
      } else {
        _updateState.update {
          it.copy(
            isChecking = false,
            isWithinInitialGracePeriod = withinThreeDays,
            daysSinceFirstInstall = daysElapsed,
            errorMessage =
              if (it.latestDescription.isBlank()) "Unable to reach update server right now."
              else null,
          )
        }
      }
    }
  }

  fun dismissUpdateReminder() {
    val currentDesc = _updateState.value.latestDescription.trim()
    if (currentDesc.isNotEmpty()) {
      prefs.edit().putString(KEY_LAST_DISMISSED_DESC, currentDesc).apply()
    }
    _updateState.update { it.copy(shouldShowReminder = false) }
  }

  /**
   * Marks the current `latestDescription` as installed so the app never reminds the user again
   * until `description.txt` changes on the server. Does NOT reset `firstInstallTimestampMs`.
   */
  fun markCurrentUpdateInstalled() {
    val currentDesc = _updateState.value.latestDescription.trim()
    if (currentDesc.isNotEmpty()) {
      prefs.edit()
        .putString(KEY_LAST_INSTALLED_DESC, currentDesc)
        .putString(KEY_LAST_DISMISSED_DESC, currentDesc)
        .apply()
      _updateState.update {
        it.copy(
          lastInstalledDescription = currentDesc,
          hasUpdateAvailable = false,
          shouldShowReminder = false,
          statusMessage = "Version marked as installed. You will only be notified when release notes change.",
        )
      }
      runCatching {
        NotificationManagerCompat.from(context).cancel(UPDATE_NOTIFICATION_ID)
      }
    }
  }

  private data class ResolvedApkRequest(
    val url: String,
    val cookies: String?,
    val userAgent: String = DEFAULT_USER_AGENT,
  )

  private class ChallengeInterceptedException(message: String) : IllegalStateException(message)

  fun canRequestPackageInstalls(ctx: Context = context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      runCatching { ctx.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    } else {
      true
    }
  }

  fun isValidApkArchive(apkFile: File): Boolean {
    if (!hasApkZipHeader(apkFile) || apkFile.length() < 16 * 1024L) return false
    val pkgInfo =
      runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          context.packageManager.getPackageArchiveInfo(
            apkFile.absolutePath,
            PackageManager.PackageInfoFlags.of(0L),
          )
        } else {
          @Suppress("DEPRECATION")
          context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
        }
      }.getOrNull()
    return pkgInfo != null
  }

  fun buildInstallApkIntent(contentUri: Uri, addNewTask: Boolean): Intent =
    Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(contentUri, "application/vnd.android.package-archive")
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      if (addNewTask) {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    }

  private tailrec fun findActivity(ctx: Context): Activity? =
    when (ctx) {
      is Activity -> ctx
      is ContextWrapper -> findActivity(ctx.baseContext)
      else -> null
    }

  fun openUnknownAppSourcesSettings(activityContext: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val hostActivity = findActivity(activityContext)
    val intent =
      Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
        data = Uri.parse("package:${activityContext.packageName}")
        if (hostActivity == null) {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      }
    runCatching {
      (hostActivity ?: activityContext).startActivity(intent)
    }.onFailure {
      val fallback =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
          data = Uri.parse("package:${activityContext.packageName}")
          if (hostActivity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      runCatching { (hostActivity ?: activityContext).startActivity(fallback) }
    }
  }

  fun openUpdateUrlInBrowser(activityContext: Context) {
    val hostActivity = findActivity(activityContext)
    val intent =
      Intent(Intent.ACTION_VIEW, Uri.parse(APK_DOWNLOAD_URL)).apply {
        if (hostActivity == null) {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      }
    runCatching {
      (hostActivity ?: activityContext).startActivity(intent)
    }.onFailure {
      Toast.makeText(activityContext, "No browser found to open $APK_DOWNLOAD_URL", Toast.LENGTH_LONG)
        .show()
    }
  }

  /**
   * Seamlessly downloads the update package in the background with live MB & progress updates,
   * solving any JS challenge specifically for the APK URL and verifying the resulting APK archive.
   */
  fun startSeamlessUpdateDownload() {
    if (_updateState.value.isDownloadingApk) return
    downloadJob?.cancel()
    downloadJob =
      scope.launch {
        _updateState.update {
          it.copy(
            isDownloadingApk = true,
            downloadProgress = 0f,
            downloadedBytes = 0L,
            totalBytes = 0L,
            errorMessage = null,
            statusMessage = "Preparing update package...",
          )
        }

        val targetDir =
          File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
            YouTubeDownloader.DOWNLOAD_FOLDER_NAME,
          ).apply { if (!exists()) mkdirs() }

        val tempApkFile = File(targetDir, "YouTube_Update.apk.tmp")
        val finalApkFile = File(targetDir, "YouTube_Update.apk")

        try {
          val existingCookie =
            runCatching { CookieManager.getInstance().getCookie(APK_DOWNLOAD_URL) }.getOrNull()
          var resolved =
            if (existingCookie.isNullOrBlank()) {
              resolveApkDownloadViaWebView(APK_DOWNLOAD_URL)
            } else {
              ResolvedApkRequest(
                url = APK_DOWNLOAD_URL,
                cookies = existingCookie,
                userAgent = DEFAULT_USER_AGENT,
              )
            }

          try {
            streamApkToTempFile(resolved, tempApkFile)
          } catch (_: ChallengeInterceptedException) {
            // Cookie expired or server served an HTML JS challenge; re-resolve directly via WebView
            _updateState.update { it.copy(statusMessage = "Verifying update server...") }
            resolved = resolveApkDownloadViaWebView(APK_DOWNLOAD_URL, forceReload = true)
            streamApkToTempFile(resolved, tempApkFile)
          }

          if (!isValidApkArchive(tempApkFile)) {
            runCatching { tempApkFile.delete() }
            throw IllegalStateException(
              "Downloaded file is not a valid APK package. Use \"Open APK Link in Browser\" if the server is blocking direct downloads."
            )
          }

          if (finalApkFile.exists()) {
            finalApkFile.delete()
          }
          if (!tempApkFile.renameTo(finalApkFile)) {
            tempApkFile.copyTo(finalApkFile, overwrite = true)
            tempApkFile.delete()
          }

          // Also copy into public Downloads/YouTube! Downloads/ so users can access it in Files app
          copyApkToPublicDownloads(finalApkFile)

          val latestDesc = _updateState.value.latestDescription.trim()
          if (latestDesc.isNotEmpty()) {
            prefs.edit()
              .putString(KEY_LAST_INSTALLED_DESC, latestDesc)
              .putString(KEY_LAST_DISMISSED_DESC, latestDesc)
              .apply()
          }

          _updateState.update {
            it.copy(
              isDownloadingApk = false,
              downloadProgress = 1f,
              downloadedBytes = finalApkFile.length(),
              totalBytes = finalApkFile.length(),
              downloadedApkPath = finalApkFile.absolutePath,
              lastInstalledDescription = latestDesc.ifEmpty { it.lastInstalledDescription },
              hasUpdateAvailable = false,
              shouldShowReminder = false,
              errorMessage = null,
              statusMessage = "Update ready to install!",
            )
          }
        } catch (e: Exception) {
          runCatching { tempApkFile.delete() }
          _updateState.update {
            it.copy(
              isDownloadingApk = false,
              errorMessage = e.localizedMessage ?: "Failed to download update package.",
              statusMessage = "",
            )
          }
        }
      }
  }

  private fun streamApkToTempFile(resolved: ResolvedApkRequest, tempApkFile: File) {
    if (tempApkFile.exists()) tempApkFile.delete()

    val req =
      Request.Builder()
        .url(resolved.url)
        .header("User-Agent", resolved.userAgent.ifBlank { DEFAULT_USER_AGENT })
        .header("Accept", "application/vnd.android.package-archive,application/octet-stream,*/*")
        .apply {
          if (!resolved.cookies.isNullOrBlank()) {
            header("Cookie", resolved.cookies)
          }
          header("Referer", DESCRIPTION_URL)
        }
        .build()

    httpClient.newCall(req).execute().use { resp ->
      if (!resp.isSuccessful) {
        if (resp.code == 403 || resp.code == 429) {
          throw ChallengeInterceptedException("Update server returned HTTP ${resp.code}")
        }
        throw IllegalStateException("Update server returned HTTP ${resp.code}")
      }
      val contentType = resp.header("Content-Type").orEmpty().lowercase()
      if (contentType.contains("text/html")) {
        throw ChallengeInterceptedException("Server returned HTML challenge instead of APK")
      }

      val body = resp.body ?: throw IllegalStateException("Empty update package response")
      val total = body.contentLength().coerceAtLeast(0L)
      val pushback = PushbackInputStream(body.byteStream(), 4)
      val header = ByteArray(4)
      var headerRead = 0
      while (headerRead < 4) {
        val n = pushback.read(header, headerRead, 4 - headerRead)
        if (n == -1) break
        headerRead += n
      }
      if (
        headerRead < 4 ||
          header[0] != 0x50.toByte() ||
          header[1] != 0x4B.toByte() ||
          header[2] != 0x03.toByte() ||
          header[3] != 0x04.toByte()
      ) {
        if (headerRead > 0 && header[0] == '<'.code.toByte()) {
          throw ChallengeInterceptedException("Server returned HTML page instead of APK binary")
        }
        throw IllegalStateException("Response from update server is not a valid APK file.")
      }
      pushback.unread(header, 0, headerRead)

      val buffer = ByteArray(16 * 1024)
      var downloaded = 0L
      FileOutputStream(tempApkFile).use { out ->
        while (true) {
          val read = pushback.read(buffer)
          if (read == -1) break
          out.write(buffer, 0, read)
          downloaded += read
          val frac =
            if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            else -1f
          _updateState.update {
            it.copy(
              isDownloadingApk = true,
              downloadProgress = frac,
              downloadedBytes = downloaded,
              totalBytes = total,
              statusMessage = "Downloading update...",
            )
          }
        }
      }
    }
  }

  private fun copyApkToPublicDownloads(apkFile: File) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      runCatching {
        val resolver = context.contentResolver
        val values =
          ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "YouTube_Update.apk")
            put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
            put(
              MediaStore.Downloads.RELATIVE_PATH,
              "${Environment.DIRECTORY_DOWNLOADS}/${YouTubeDownloader.DOWNLOAD_FOLDER_NAME}",
            )
            put(MediaStore.Downloads.IS_PENDING, 1)
          }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        try {
          resolver.openOutputStream(uri)?.use { out ->
            FileInputStream(apkFile).use { it.copyTo(out) }
          }
          val doneValues =
            ContentValues().apply {
              put(MediaStore.Downloads.IS_PENDING, 0)
            }
          resolver.update(uri, doneValues, null, null)
        } catch (_: Exception) {
          runCatching { resolver.delete(uri, null, null) }
        }
      }
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  private suspend fun resolveApkDownloadViaWebView(
    targetUrl: String,
    forceReload: Boolean = false,
  ): ResolvedApkRequest {
    val result =
      withTimeoutOrNull(14_000L) {
        withContext(Dispatchers.Main) {
          suspendCancellableCoroutine<ResolvedApkRequest?> { cont ->
            val handler = Handler(Looper.getMainLooper())
            var completed = false
            val webView = WebView(context.applicationContext)

            fun finishWith(value: ResolvedApkRequest?) {
              if (!completed) {
                completed = true
                runCatching {
                  CookieManager.getInstance().flush()
                  webView.stopLoading()
                  webView.destroy()
                }
                if (cont.isActive) {
                  cont.resume(value)
                }
              }
            }

            cont.invokeOnCancellation {
              handler.post {
                runCatching {
                  webView.stopLoading()
                  webView.destroy()
                }
              }
            }

            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
            if (forceReload) {
              runCatching { webView.clearCache(true) }
            }

            webView.settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = true
              cacheMode = WebSettings.LOAD_NO_CACHE
              mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
              userAgentString = DEFAULT_USER_AGENT
            }

            webView.setDownloadListener { dlUrl, ua, _, _, _ ->
              val cookie =
                runCatching { CookieManager.getInstance().getCookie(dlUrl) }.getOrNull()
                  ?: runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
              finishWith(
                ResolvedApkRequest(
                  url = dlUrl.ifBlank { targetUrl },
                  cookies = cookie,
                  userAgent = ua.ifBlank { DEFAULT_USER_AGENT },
                )
              )
            }

            var pollAttempts = 0
            fun checkCookiesOrChallenge() {
              if (completed) return
              pollAttempts++
              val currentUrl = webView.url ?: targetUrl
              val cookie =
                runCatching { CookieManager.getInstance().getCookie(currentUrl) }.getOrNull()
                  ?: runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
              if (!cookie.isNullOrBlank() && pollAttempts >= 2) {
                finishWith(
                  ResolvedApkRequest(
                    url = targetUrl,
                    cookies = cookie,
                    userAgent = DEFAULT_USER_AGENT,
                  )
                )
              } else if (pollAttempts < 9) {
                handler.postDelayed({ checkCookiesOrChallenge() }, 1100L)
              } else {
                finishWith(
                  ResolvedApkRequest(
                    url = targetUrl,
                    cookies = cookie,
                    userAgent = DEFAULT_USER_AGENT,
                  )
                )
              }
            }

            webView.webViewClient =
              object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                  super.onPageFinished(view, url)
                  handler.postDelayed({ checkCookiesOrChallenge() }, 800L)
                }
              }

            webView.loadUrl(targetUrl)
          }
        }
      }

    return result
      ?: ResolvedApkRequest(
        url = targetUrl,
        cookies = runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull(),
        userAgent = DEFAULT_USER_AGENT,
      )
  }

  fun cancelUpdateDownload() {
    downloadJob?.cancel()
    downloadJob = null
    _updateState.update {
      it.copy(
        isDownloadingApk = false,
        statusMessage = "Update download canceled.",
      )
    }
  }

  /**
   * Launches the Android system package installer for the downloaded update APK.
   * Checks [canRequestPackageInstalls] on Android 8+ first and guides the user to enable
   * "Allow from this source" if not yet granted. Returns `true` if the installer launched.
   */
  fun openDownloadedUpdatePackage(activityContext: Context): Boolean {
    val path = _updateState.value.downloadedApkPath ?: return false
    val apkFile = File(path)
    if (!apkFile.exists() || !isValidApkArchive(apkFile)) {
      runCatching { if (apkFile.exists()) apkFile.delete() }
      _updateState.update {
        it.copy(
          downloadedApkPath = null,
          errorMessage = "Update file is missing or incomplete. Please tap Download Update again.",
          statusMessage = "",
        )
      }
      Toast.makeText(
        activityContext,
        "Update file is missing or corrupted. Please download again.",
        Toast.LENGTH_LONG,
      ).show()
      return false
    }

    if (!canRequestPackageInstalls(activityContext)) {
      Toast.makeText(
        activityContext,
        "Enable \"Allow from this source\" for YouTube!, then return to install.",
        Toast.LENGTH_LONG,
      ).show()
      openUnknownAppSourcesSettings(activityContext)
      return false
    }

    val hostActivity = findActivity(activityContext)
    val launcherContext = hostActivity ?: activityContext

    return runCatching {
      val contentUri: Uri =
        FileProvider.getUriForFile(
          activityContext,
          "${activityContext.packageName}.fileprovider",
          apkFile,
        )
      val intent = buildInstallApkIntent(contentUri, addNewTask = (hostActivity == null))
      try {
        launcherContext.startActivity(intent)
      } catch (_: Exception) {
        @Suppress("DEPRECATION")
        val legacyInstall =
          Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            data = contentUri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (hostActivity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          }
        launcherContext.startActivity(legacyInstall)
      }
      true
    }.getOrElse { err ->
      _updateState.update {
        it.copy(
          errorMessage = err.localizedMessage ?: "Unable to launch package installer.",
        )
      }
      Toast.makeText(
        activityContext,
        "Could not launch package installer directly. Opening APK link in browser instead.",
        Toast.LENGTH_LONG,
      ).show()
      openUpdateUrlInBrowser(activityContext)
      false
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  private suspend fun fetchDescriptionWithJavaScript(): String? {
    val jsResult =
      withTimeoutOrNull(14_000L) {
        withContext(Dispatchers.Main) {
          suspendCancellableCoroutine<String?> { cont ->
            val handler = Handler(Looper.getMainLooper())
            var completed = false
            val webView = WebView(context.applicationContext)

            fun finishWith(value: String?) {
              if (!completed) {
                completed = true
                runCatching {
                  CookieManager.getInstance().flush()
                  webView.stopLoading()
                  webView.destroy()
                }
                if (cont.isActive) {
                  cont.resume(value)
                }
              }
            }

            cont.invokeOnCancellation {
              handler.post {
                runCatching {
                  webView.stopLoading()
                  webView.destroy()
                }
              }
            }

            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

            webView.settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = true
              cacheMode = WebSettings.LOAD_NO_CACHE
              mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
              userAgentString =
                "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
            }

            var pollAttempts = 0
            fun inspectPageContent() {
              if (completed) return
              pollAttempts++
              webView.evaluateJavascript(
                "(function(){ return document.body ? (document.body.innerText || document.body.textContent || '') : ''; })()"
              ) { rawJson ->
                val decoded = decodeJsStringResult(rawJson).trim()
                val looksLikeChallenge =
                  decoded.isEmpty() ||
                    decoded.contains("slowAES", ignoreCase = true) ||
                    decoded.contains("This site requires Javascript", ignoreCase = true) ||
                    decoded.startsWith("<!DOCTYPE", ignoreCase = true) ||
                    decoded.startsWith("<html", ignoreCase = true)

                if (!looksLikeChallenge) {
                  finishWith(decoded)
                } else if (pollAttempts < 8) {
                  handler.postDelayed({ inspectPageContent() }, 1200L)
                } else {
                  finishWith(null)
                }
              }
            }

            webView.webViewClient =
              object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                  super.onPageFinished(view, url)
                  handler.postDelayed({ inspectPageContent() }, 650L)
                }
              }

            webView.loadUrl(DESCRIPTION_URL)
          }
        }
      }

    if (!jsResult.isNullOrBlank()) {
      return jsResult
    }

    // Fallback HTTP check with any stored cookies
    return runCatching {
      val cookies = CookieManager.getInstance().getCookie(DESCRIPTION_URL)
      val req =
        Request.Builder()
          .url(DESCRIPTION_URL)
          .header(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
          )
          .apply {
            if (!cookies.isNullOrBlank()) header("Cookie", cookies)
          }
          .build()
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@use null
        val text = resp.body?.string()?.trim().orEmpty()
        if (
          text.isNotEmpty() &&
            !text.contains("slowAES", ignoreCase = true) &&
            !text.contains("<script", ignoreCase = true) &&
            !text.startsWith("<html", ignoreCase = true)
        ) {
          text
        } else {
          null
        }
      }
    }.getOrNull()
  }

  private fun decodeJsStringResult(raw: String?): String {
    if (raw.isNullOrBlank() || raw == "null") return ""
    val unquoted =
      if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
        raw.substring(1, raw.length - 1)
      } else {
        raw
      }
    return unquoted
      .replace("\\n", "\n")
      .replace("\\r", "")
      .replace("\\t", "\t")
      .replace("\\\"", "\"")
      .replace("\\\\", "\\")
  }

  private fun postSystemUpdateNotification(description: String) {
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      return
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      if (nm.getNotificationChannel(UPDATE_CHANNEL_ID) == null) {
        val channel =
          NotificationChannel(
            UPDATE_CHANNEL_ID,
            "YouTube! Updates",
            NotificationManager.IMPORTANCE_DEFAULT,
          )
        nm.createNotificationChannel(channel)
      }
    }

    val openIntent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val pendingIntent =
      PendingIntent.getActivity(
        context,
        610,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_youtube_logo)
        .setContentTitle("YouTube! Update Available")
        .setContentText(description.lines().firstOrNull()?.take(80) ?: "Tap to view release notes")
        .setStyle(NotificationCompat.BigTextStyle().bigText(description.take(400)))
        .setAutoCancel(true)
        .setContentIntent(pendingIntent)
        .build()

    runCatching {
      NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
    }
  }
}
