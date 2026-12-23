package com.frostysys.youtube.re.settings

import android.content.Context
import android.webkit.CookieManager
import com.frostysys.youtube.re.model.AppSettingsState
import com.frostysys.youtube.re.model.DownloadSource
import com.frostysys.youtube.re.model.DownloadSourceMode
import com.frostysys.youtube.re.model.YouTubeThemeMode
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

class AppSettingsRepository(context: Context) {

  companion object {
    const val PREFS_NAME = "youtube_excl_prefs"
    private const val KEY_SETUP_COMPLETED = "setup_wizard_completed_v1"
    private const val KEY_GOOGLE_SIGNED_IN = "google_signed_in_v1"
    private const val KEY_LOGO_ANIMATION = "logo_animation_enabled"
    private const val KEY_AUTO_SCROLL_SS = "auto_scroll_ssyoutube"
    private const val KEY_DEFAULT_FORMAT = "default_download_format"
    private const val KEY_DEFAULT_DOWNLOAD_SOURCE_ID = "default_download_source_id"
    private const val KEY_CUSTOM_DOWNLOAD_SOURCES = "custom_download_sources_json_v1"
    private const val KEY_BG_OVERLAY = "bg_overlay_enabled"
    private const val KEY_OVERLAY_CUSTOM_CONTROLS = "overlay_custom_controls_enabled"
    private const val KEY_OVERLAY_SHOW_NEXT_PREV = "overlay_show_next_prev"
    private const val KEY_OVERLAY_DEFAULT_VIDEO_SIZE_PCT = "overlay_default_video_size_pct"
    private const val KEY_OVERLAY_DEFAULT_SHORTS_SIZE_PCT = "overlay_default_shorts_size_pct"
    private const val KEY_CUSTOM_FULLSCREEN_PLAYER = "custom_fullscreen_player_enabled"
    private const val KEY_FORCE_YOUT_DASH = "force_yout_dash_overlay"
    private const val KEY_YOUTUBE_THEME_MODE = "youtube_theme_mode_v1"
    private const val KEY_MEDIA_NOTIF = "media_notification_enabled"
    private const val KEY_NOTIF_THUMBNAIL = "notif_show_thumbnail"
    private const val KEY_NOTIF_TIME_LEFT = "notif_show_time_left"
    private const val KEY_NOTIF_NEXT_PREV = "notif_show_next_prev"
    private const val KEY_IN_APP_UPDATE_REMINDER = "in_app_update_reminders"
    private const val KEY_SYS_UPDATE_NOTIF = "system_update_notification"
  }

  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  // Synchronously read initial state so the Setup Wizard NEVER flashes on startup when completed
  private val _settings =
    MutableStateFlow(
      run {
        val customList = loadCustomDownloadSources()
        val storedSourceId =
          prefs.getString(KEY_DEFAULT_DOWNLOAD_SOURCE_ID, DownloadSource.ID_SSYOUTUBE)
            ?: DownloadSource.ID_SSYOUTUBE
        val validSourceId =
          if (
            (DownloadSource.BUILT_IN_SOURCES + customList).any { it.id == storedSourceId }
          ) {
            storedSourceId
          } else {
            DownloadSource.ID_SSYOUTUBE
          }

        AppSettingsState(
          setupWizardCompleted = prefs.getBoolean(KEY_SETUP_COMPLETED, false),
          googleSignedIn = prefs.getBoolean(KEY_GOOGLE_SIGNED_IN, false),
          logoAnimationEnabled = prefs.getBoolean(KEY_LOGO_ANIMATION, false),
          autoScrollEnabled = prefs.getBoolean(KEY_AUTO_SCROLL_SS, true),
          defaultFormat = prefs.getString(KEY_DEFAULT_FORMAT, "mp4") ?: "mp4",
          defaultDownloadSourceId = validSourceId,
          customDownloadSources = customList,
          backgroundOverlayEnabled = prefs.getBoolean(KEY_BG_OVERLAY, true),
          overlayCustomControlsEnabled = prefs.getBoolean(KEY_OVERLAY_CUSTOM_CONTROLS, true),
          overlayShowNextPrev = prefs.getBoolean(KEY_OVERLAY_SHOW_NEXT_PREV, false),
          overlayDefaultVideoSizePercent =
            prefs.getInt(KEY_OVERLAY_DEFAULT_VIDEO_SIZE_PCT, 78).coerceIn(45, 95),
          overlayDefaultShortsSizePercent =
            prefs.getInt(KEY_OVERLAY_DEFAULT_SHORTS_SIZE_PCT, 44).coerceIn(30, 82),
          customFullscreenPlayerEnabled = prefs.getBoolean(KEY_CUSTOM_FULLSCREEN_PLAYER, true),
          forceYoutDashOverlayLink = prefs.getBoolean(KEY_FORCE_YOUT_DASH, false),
          youtubeThemeMode =
            runCatching {
              YouTubeThemeMode.valueOf(
                prefs.getString(KEY_YOUTUBE_THEME_MODE, YouTubeThemeMode.SYSTEM_AUTO.name)
                  ?: YouTubeThemeMode.SYSTEM_AUTO.name
              )
            }.getOrDefault(YouTubeThemeMode.SYSTEM_AUTO),
          mediaNotificationEnabled = prefs.getBoolean(KEY_MEDIA_NOTIF, true),
          notifShowThumbnail = prefs.getBoolean(KEY_NOTIF_THUMBNAIL, true),
          notifShowTimeLeft = prefs.getBoolean(KEY_NOTIF_TIME_LEFT, true),
          notifShowNextPrev = prefs.getBoolean(KEY_NOTIF_NEXT_PREV, true),
          inAppUpdateRemindersEnabled = prefs.getBoolean(KEY_IN_APP_UPDATE_REMINDER, true),
          systemUpdateNotificationEnabled = prefs.getBoolean(KEY_SYS_UPDATE_NOTIF, true),
        )
      }
    )
  val settings: StateFlow<AppSettingsState> = _settings.asStateFlow()

  private fun loadCustomDownloadSources(): List<DownloadSource> {
    val rawJson = prefs.getString(KEY_CUSTOM_DOWNLOAD_SOURCES, null) ?: return emptyList()
    return runCatching {
      val arr = JSONArray(rawJson)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val id = obj.optString("id").trim()
          val name = obj.optString("name").trim()
          val baseUrl = obj.optString("baseUrl").trim()
          val modeStr = obj.optString("mode", DownloadSourceMode.AUTO_PASTE_TEXTBOX.name)
          val mode =
            runCatching { DownloadSourceMode.valueOf(modeStr) }
              .getOrDefault(DownloadSourceMode.AUTO_PASTE_TEXTBOX)
          if (id.isNotEmpty() && name.isNotEmpty() && baseUrl.isNotEmpty()) {
            add(
              DownloadSource(
                id = id,
                name = name,
                baseUrl = baseUrl,
                mode = mode,
                isBuiltIn = false,
              )
            )
          }
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun saveCustomDownloadSources(sources: List<DownloadSource>) {
    val arr = JSONArray()
    sources.forEach { src ->
      val obj =
        JSONObject().apply {
          put("id", src.id)
          put("name", src.name)
          put("baseUrl", src.baseUrl)
          put("mode", src.mode.name)
        }
      arr.put(obj)
    }
    prefs.edit().putString(KEY_CUSTOM_DOWNLOAD_SOURCES, arr.toString()).apply()
  }

  fun setDefaultDownloadSourceId(sourceId: String) {
    val all = _settings.value.allDownloadSources
    val resolved =
      if (all.any { it.id == sourceId }) sourceId else DownloadSource.ID_SSYOUTUBE
    prefs.edit().putString(KEY_DEFAULT_DOWNLOAD_SOURCE_ID, resolved).apply()
    _settings.update { it.copy(defaultDownloadSourceId = resolved) }
  }

  fun addCustomDownloadSource(
    name: String,
    rawBaseUrl: String,
    explicitMode: DownloadSourceMode? = null,
    makeDefault: Boolean = false,
  ): DownloadSource? {
    val cleanName = name.trim()
    var cleanUrl = rawBaseUrl.trim()
    if (cleanName.isEmpty() || cleanUrl.isEmpty()) return null
    if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
      !cleanUrl.startsWith("https://", ignoreCase = true)
    ) {
      cleanUrl = "https://$cleanUrl"
    }

    val inferredMode =
      explicitMode
        ?: if (
          cleanUrl.contains("{url}") ||
            cleanUrl.contains("{encoded_url}") ||
            cleanUrl.contains("{id}")
        ) {
          DownloadSourceMode.URL_TEMPLATE
        } else {
          DownloadSourceMode.AUTO_PASTE_TEXTBOX
        }

    val newSource =
      DownloadSource(
        id = "custom_" + UUID.randomUUID().toString().take(8),
        name = cleanName,
        baseUrl = cleanUrl,
        mode = inferredMode,
        isBuiltIn = false,
      )

    val updatedCustom = _settings.value.customDownloadSources + newSource
    saveCustomDownloadSources(updatedCustom)

    val newDefaultId =
      if (makeDefault) newSource.id else _settings.value.defaultDownloadSourceId
    if (makeDefault) {
      prefs.edit().putString(KEY_DEFAULT_DOWNLOAD_SOURCE_ID, newDefaultId).apply()
    }

    _settings.update {
      it.copy(
        customDownloadSources = updatedCustom,
        defaultDownloadSourceId = newDefaultId,
      )
    }
    return newSource
  }

  fun removeCustomDownloadSource(sourceId: String) {
    val updatedCustom = _settings.value.customDownloadSources.filterNot { it.id == sourceId }
    saveCustomDownloadSources(updatedCustom)
    val currentDefault = _settings.value.defaultDownloadSourceId
    val newDefault =
      if (currentDefault == sourceId) DownloadSource.ID_SSYOUTUBE else currentDefault
    if (newDefault != currentDefault) {
      prefs.edit().putString(KEY_DEFAULT_DOWNLOAD_SOURCE_ID, newDefault).apply()
    }
    _settings.update {
      it.copy(
        customDownloadSources = updatedCustom,
        defaultDownloadSourceId = newDefault,
      )
    }
  }

  fun hasGoogleAuthCookie(): Boolean =
    runCatching {
      val cookies = CookieManager.getInstance().getCookie("https://m.youtube.com").orEmpty()
      cookies.contains("SID=") || cookies.contains("SSID=") || cookies.contains("SAPISID=")
    }.getOrDefault(false)

  fun refreshGoogleSignInStatus() {
    val signedIn = hasGoogleAuthCookie()
    if (signedIn != _settings.value.googleSignedIn) {
      prefs.edit().putBoolean(KEY_GOOGLE_SIGNED_IN, signedIn).apply()
      _settings.update { it.copy(googleSignedIn = signedIn) }
    }
  }

  fun markGoogleSignedIn(signedIn: Boolean) {
    prefs.edit().putBoolean(KEY_GOOGLE_SIGNED_IN, signedIn).apply()
    _settings.update { it.copy(googleSignedIn = signedIn) }
  }

  fun setSetupWizardCompleted(completed: Boolean) {
    // Use commit() synchronously so process kills or immediate restarts persist immediately
    prefs.edit().putBoolean(KEY_SETUP_COMPLETED, completed).commit()
    _settings.update { it.copy(setupWizardCompleted = completed) }
  }

  fun setLogoAnimationEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_LOGO_ANIMATION, enabled).apply()
    _settings.update { it.copy(logoAnimationEnabled = enabled) }
  }

  fun setAutoScrollEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_SCROLL_SS, enabled).apply()
    _settings.update { it.copy(autoScrollEnabled = enabled) }
  }

  fun setDefaultFormat(format: String) {
    val clean = format.lowercase().trim().removePrefix(".").ifBlank { "mp4" }
    prefs.edit().putString(KEY_DEFAULT_FORMAT, clean).apply()
    _settings.update { it.copy(defaultFormat = clean) }
  }

  fun setBackgroundOverlayEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_BG_OVERLAY, enabled).apply()
    _settings.update { it.copy(backgroundOverlayEnabled = enabled) }
  }

  fun setOverlayCustomControlsEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_OVERLAY_CUSTOM_CONTROLS, enabled).apply()
    _settings.update { it.copy(overlayCustomControlsEnabled = enabled) }
  }

  fun setOverlayShowNextPrev(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_OVERLAY_SHOW_NEXT_PREV, enabled).apply()
    _settings.update { it.copy(overlayShowNextPrev = enabled) }
  }

  fun setOverlayDefaultVideoSizePercent(percent: Int) {
    val clamped = percent.coerceIn(45, 95)
    prefs.edit().putInt(KEY_OVERLAY_DEFAULT_VIDEO_SIZE_PCT, clamped).apply()
    _settings.update { it.copy(overlayDefaultVideoSizePercent = clamped) }
  }

  fun setOverlayDefaultShortsSizePercent(percent: Int) {
    val clamped = percent.coerceIn(30, 82)
    prefs.edit().putInt(KEY_OVERLAY_DEFAULT_SHORTS_SIZE_PCT, clamped).apply()
    _settings.update { it.copy(overlayDefaultShortsSizePercent = clamped) }
  }

  fun setCustomFullscreenPlayerEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_CUSTOM_FULLSCREEN_PLAYER, enabled).apply()
    _settings.update { it.copy(customFullscreenPlayerEnabled = enabled) }
  }

  fun setForceYoutDashOverlayLink(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_FORCE_YOUT_DASH, enabled).apply()
    _settings.update { it.copy(forceYoutDashOverlayLink = enabled) }
  }

  fun setYouTubeThemeMode(mode: YouTubeThemeMode) {
    prefs.edit().putString(KEY_YOUTUBE_THEME_MODE, mode.name).apply()
    _settings.update { it.copy(youtubeThemeMode = mode) }
  }

  fun setMediaNotificationEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_MEDIA_NOTIF, enabled).apply()
    _settings.update { it.copy(mediaNotificationEnabled = enabled) }
  }

  fun setNotifShowThumbnail(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_NOTIF_THUMBNAIL, enabled).apply()
    _settings.update { it.copy(notifShowThumbnail = enabled) }
  }

  fun setNotifShowTimeLeft(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_NOTIF_TIME_LEFT, enabled).apply()
    _settings.update { it.copy(notifShowTimeLeft = enabled) }
  }

  fun setNotifShowNextPrev(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_NOTIF_NEXT_PREV, enabled).apply()
    _settings.update { it.copy(notifShowNextPrev = enabled) }
  }

  fun setInAppUpdateRemindersEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_IN_APP_UPDATE_REMINDER, enabled).apply()
    _settings.update { it.copy(inAppUpdateRemindersEnabled = enabled) }
  }

  fun setSystemUpdateNotificationEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_SYS_UPDATE_NOTIF, enabled).apply()
    _settings.update { it.copy(systemUpdateNotificationEnabled = enabled) }
  }
}
