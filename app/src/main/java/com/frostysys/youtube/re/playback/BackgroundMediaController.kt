package com.frostysys.youtube.re.playback

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.util.LruCache
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.frostysys.youtube.re.MainActivity
import com.frostysys.youtube.re.R
import com.frostysys.youtube.re.model.AppSettingsState
import com.frostysys.youtube.re.model.PlaybackState
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

object BackgroundMediaController {

  const val CHANNEL_ID = "youtube_excl_media_playback_channel"
  const val NOTIFICATION_ID = 4012

  const val ACTION_PLAY_PAUSE = "com.frostysys.youtube.re.playback.ACTION_PLAY_PAUSE"
  const val ACTION_NEXT = "com.frostysys.youtube.re.playback.ACTION_NEXT"
  const val ACTION_PREV = "com.frostysys.youtube.re.playback.ACTION_PREV"
  const val ACTION_STOP = "com.frostysys.youtube.re.playback.ACTION_STOP"

  interface TransportHandler {
    fun onNotificationPlayPause()
    fun onNotificationNext()
    fun onNotificationPrev()
    fun onNotificationStop()
  }

  @Volatile var transportHandler: TransportHandler? = null
  @Volatile var latestPlayback: PlaybackState = PlaybackState()
    private set
  @Volatile var latestSettings: AppSettingsState = AppSettingsState()
    private set

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val thumbnailCache = LruCache<String, Bitmap>(16)
  private val httpClient =
    OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(10, TimeUnit.SECONDS)
      .build()

  fun ensureChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      if (nm.getNotificationChannel(CHANNEL_ID) == null) {
        val channel =
          NotificationChannel(
            CHANNEL_ID,
            "YouTube! Media Playback",
            NotificationManager.IMPORTANCE_LOW,
          ).apply {
            description = "Background playback controls and remaining video duration"
            setShowBadge(false)
          }
        nm.createNotificationChannel(channel)
      }
    }
  }

  fun formatRemainingTimeText(currentSec: Int, durationSec: Int): String {
    if (durationSec <= 0) return "Playing in background"
    val remaining = (durationSec - currentSec).coerceAtLeast(0)
    return "${formatSec(remaining)} left • ${formatSec(currentSec)} / ${formatSec(durationSec)}"
  }

  private fun formatSec(totalSec: Int): String {
    val s = totalSec.coerceAtLeast(0)
    val hrs = s / 3600
    val mins = (s % 3600) / 60
    val secs = s % 60
    return if (hrs > 0) {
      String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
      String.format(Locale.US, "%02d:%02d", mins, secs)
    }
  }

  fun updateNotification(
    context: Context,
    playback: PlaybackState,
    settings: AppSettingsState,
  ) {
    latestPlayback = playback
    latestSettings = settings
    if (!settings.mediaNotificationEnabled || (playback.videoId.isBlank() && !playback.isLocalMedia)) {
      cancelNotification(context)
      return
    }

    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      return
    }

    ensureChannel(context)

    val vid = playback.videoId
    val cachedThumb = if (vid.isNotBlank()) thumbnailCache.get(vid) else null
    if (settings.notifShowThumbnail && vid.isNotBlank() && cachedThumb == null) {
      scope.launch {
        val fetched = fetchYouTubeThumbnail(vid)
        if (fetched != null) {
          thumbnailCache.put(vid, fetched)
          postBuiltNotification(context.applicationContext, playback, settings, fetched)
        }
      }
    }

    val artBitmap =
      if (settings.notifShowThumbnail) {
        cachedThumb ?: createFallbackArtworkBitmap()
      } else {
        null
      }

    postBuiltNotification(context.applicationContext, playback, settings, artBitmap)
  }

  fun buildForegroundNotification(
    context: Context,
    playback: PlaybackState = latestPlayback,
    settings: AppSettingsState = latestSettings,
  ): android.app.Notification {
    ensureChannel(context)
    val cachedThumb =
      if (playback.videoId.isNotBlank()) thumbnailCache.get(playback.videoId) else null
    val artBitmap =
      if (settings.notifShowThumbnail) {
        cachedThumb ?: createFallbackArtworkBitmap()
      } else {
        null
      }
    return buildNotification(context, playback, settings, artBitmap)
  }

  fun buildNotification(
    context: Context,
    playback: PlaybackState,
    settings: AppSettingsState,
    artwork: Bitmap?,
  ): android.app.Notification {
    val openIntent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val openPendingIntent =
      PendingIntent.getActivity(
        context,
        100,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val subtitleParts = mutableListOf<String>()
    if (playback.author.isNotBlank()) {
      subtitleParts.add(playback.author)
    }
    if (settings.notifShowTimeLeft && playback.durationSec > 0) {
      subtitleParts.add(formatRemainingTimeText(playback.currentPositionSec, playback.durationSec))
    } else if (!playback.isPlaying) {
      subtitleParts.add("Paused")
    } else {
      subtitleParts.add("Background Play")
    }
    val contentText = subtitleParts.joinToString(" • ")

    val builder =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_youtube_logo)
        .setContentTitle(playback.title.ifBlank { "YouTube! Video" })
        .setContentText(contentText)
        .setSubText(
          if (settings.notifShowTimeLeft && playback.durationSec > 0) {
            "${formatSec(playback.remainingSec)} left"
          } else {
            null
          }
        )
        .setContentIntent(openPendingIntent)
        .setOngoing(playback.isPlaying)
        .setOnlyAlertOnce(true)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setPriority(NotificationCompat.PRIORITY_LOW)

    if (artwork != null) {
      builder.setLargeIcon(artwork)
    }

    if (settings.notifShowTimeLeft && playback.durationSec > 0) {
      builder.setProgress(
        playback.durationSec.coerceAtLeast(1),
        playback.currentPositionSec.coerceIn(0, playback.durationSec),
        false,
      )
    }

    if (settings.notifShowNextPrev) {
      builder.addAction(
        android.R.drawable.ic_media_previous,
        "Previous",
        buildActionPendingIntent(context, ACTION_PREV, 201),
      )
    }

    builder.addAction(
      if (playback.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
      if (playback.isPlaying) "Pause" else "Play",
      buildActionPendingIntent(context, ACTION_PLAY_PAUSE, 202),
    )

    if (settings.notifShowNextPrev) {
      builder.addAction(
        android.R.drawable.ic_media_next,
        "Next",
        buildActionPendingIntent(context, ACTION_NEXT, 203),
      )
    }

    builder.addAction(
      android.R.drawable.ic_menu_close_clear_cancel,
      "Close",
      buildActionPendingIntent(context, ACTION_STOP, 204),
    )

    return builder.build()
  }

  private fun postBuiltNotification(
    context: Context,
    playback: PlaybackState,
    settings: AppSettingsState,
    artwork: Bitmap?,
  ) {
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      return
    }

    runCatching {
      NotificationManagerCompat.from(context)
        .notify(NOTIFICATION_ID, buildNotification(context, playback, settings, artwork))
    }
  }

  fun cancelNotification(context: Context) {
    runCatching {
      NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
  }

  private fun buildActionPendingIntent(
    context: Context,
    action: String,
    requestCode: Int,
  ): PendingIntent {
    val intent =
      Intent(context, MediaNotificationReceiver::class.java).apply {
        this.action = action
      }
    return PendingIntent.getBroadcast(
      context,
      requestCode,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  private fun fetchYouTubeThumbnail(videoId: String): Bitmap? =
    runCatching {
      val url = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
      val req = Request.Builder().url(url).build()
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return null
        val bytes = resp.body?.bytes() ?: return null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
      }
    }.getOrNull()

  private fun createFallbackArtworkBitmap(): Bitmap {
    val bmp = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.parseColor("#181818"))
    val paint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF0033")
      }
    canvas.drawRoundRect(RectF(52f, 22f, 108f, 68f), 12f, 12f, paint)
    val triPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
      }
    val path =
      android.graphics.Path().apply {
        moveTo(74f, 34f)
        lineTo(74f, 56f)
        lineTo(92f, 45f)
        close()
      }
    canvas.drawPath(path, triPaint)
    return bmp
  }
}
