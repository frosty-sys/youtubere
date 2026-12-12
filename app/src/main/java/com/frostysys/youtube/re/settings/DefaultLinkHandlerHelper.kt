package com.frostysys.youtube.re.settings

import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings

object DefaultLinkHandlerHelper {

  private val youtubeHosts =
    listOf("m.youtube.com", "www.youtube.com", "youtube.com", "youtu.be")

  /**
   * Checks whether YouTube! is currently allowed by Android to open supported YouTube links
   * by default. Always true on pre-Android 12 where intent-filter "Always" chooser applies;
   * on Android 12+ checks DomainVerificationManager state.
   */
  fun isDefaultLinkHandlerEnabled(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
      return true
    }
    return runCatching {
      val manager = context.getSystemService(DomainVerificationManager::class.java) ?: return false
      val userState = manager.getDomainVerificationUserState(context.packageName) ?: return false
      if (!userState.isLinkHandlingAllowed) return false
      val hostsMap = userState.hostToStateMap
      youtubeHosts.any { host ->
        val state = hostsMap[host]
        state == DomainVerificationUserState.DOMAIN_STATE_SELECTED ||
          state == DomainVerificationUserState.DOMAIN_STATE_VERIFIED
      }
    }.getOrDefault(false)
  }

  /**
   * Opens the system "Open by default" settings page for this app on Android 12+ so users can
   * enable automatic opening of YouTube links from any app with one tap.
   */
  fun openDefaultLinksSettings(context: Context) {
    val pkgUri = Uri.parse("package:${context.packageName}")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val openByDefaultIntent =
        Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, pkgUri).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      if (runCatching { context.startActivity(openByDefaultIntent) }.isSuccess) {
        return
      }
    }
    val appDetailsIntent =
      Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    runCatching { context.startActivity(appDetailsIntent) }
  }
}
