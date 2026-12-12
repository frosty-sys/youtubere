package com.frostysys.youtube.re.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class MediaNotificationReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent?) {
    val action = intent?.action ?: return
    val handler = BackgroundMediaController.transportHandler
    when (action) {
      BackgroundMediaController.ACTION_PLAY_PAUSE -> handler?.onNotificationPlayPause()
      BackgroundMediaController.ACTION_NEXT -> handler?.onNotificationNext()
      BackgroundMediaController.ACTION_PREV -> handler?.onNotificationPrev()
      BackgroundMediaController.ACTION_STOP -> {
        handler?.onNotificationStop()
        BackgroundMediaController.cancelNotification(context)
      }
    }
  }
}
