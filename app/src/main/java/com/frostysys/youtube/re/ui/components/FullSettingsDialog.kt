package com.frostysys.youtube.re.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.frostysys.youtube.re.download.YouTubeDownloader
import com.frostysys.youtube.re.model.AppSettingsState
import com.frostysys.youtube.re.model.DownloadSource
import com.frostysys.youtube.re.model.DownloadSourceMode
import com.frostysys.youtube.re.model.SettingsCategory
import com.frostysys.youtube.re.model.UpdateCheckState
import com.frostysys.youtube.re.model.YouTubeThemeMode
import com.frostysys.youtube.re.playback.OverlayPermissionHelper
import com.frostysys.youtube.re.settings.DefaultLinkHandlerHelper
import com.frostysys.youtube.re.ui.theme.YouTubeRed
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FullSettingsDialog(
  initialCategory: SettingsCategory = SettingsCategory.OVERVIEW,
  settings: AppSettingsState,
  updateState: UpdateCheckState,
  downloader: YouTubeDownloader,
  onDismiss: () -> Unit,
  onOpenSetupWizard: () -> Unit,
  onGoogleLoginSuccess: () -> Unit,
  onLogoAnimationChanged: (Boolean) -> Unit,
  onAutoScrollChanged: (Boolean) -> Unit,
  onDefaultFormatChanged: (String) -> Unit,
  onDefaultDownloadSourceChanged: (String) -> Unit = {},
  onAddCustomDownloadSource:
    (name: String, url: String, mode: DownloadSourceMode, makeDefault: Boolean) -> DownloadSource? =
    { _, _, _, _ ->
      null
    },
  onRemoveCustomDownloadSource: (String) -> Unit = {},
  onBackgroundOverlayChanged: (Boolean) -> Unit,
  onOverlayCustomControlsChanged: (Boolean) -> Unit = {},
  onOverlayShowNextPrevChanged: (Boolean) -> Unit = {},
  onOverlayDefaultVideoSizeChanged: (Int) -> Unit = {},
  onOverlayDefaultShortsSizeChanged: (Int) -> Unit = {},
  onCustomFullscreenPlayerChanged: (Boolean) -> Unit = {},
  onForceYoutDashChanged: (Boolean) -> Unit,
  onYouTubeThemeModeChanged: (YouTubeThemeMode) -> Unit = {},
  onMediaNotificationChanged: (Boolean) -> Unit,
  onNotifThumbnailChanged: (Boolean) -> Unit,
  onNotifTimeLeftChanged: (Boolean) -> Unit,
  onNotifNextPrevChanged: (Boolean) -> Unit,
  onInAppUpdateRemindersChanged: (Boolean) -> Unit,
  onSystemUpdateNotifChanged: (Boolean) -> Unit,
  onCheckForUpdates: () -> Unit,
  onStartUpdateDownload: () -> Unit,
  onCancelUpdateDownload: () -> Unit,
  onInstallDownloadedUpdate: () -> Boolean = { false },
  onOpenUpdateInBrowser: () -> Unit = {},
  onMarkUpdateInstalled: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var selectedCategory by remember { mutableStateOf(initialCategory) }
  var showGoogleLoginPopup by remember { mutableStateOf(false) }
  var showAddCustomSourceDialog by remember { mutableStateOf(false) }
  var isDefaultLinkHandlerEnabled by remember {
    mutableStateOf(DefaultLinkHandlerHelper.isDefaultLinkHandlerEnabled(context))
  }
  var canDrawOverlays by remember {
    mutableStateOf(OverlayPermissionHelper.canDrawOverlays(context))
  }
  var canInstallUnknownApps by remember {
    mutableStateOf(
      android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O ||
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    )
  }
  var pendingInstallOnResume by remember { mutableStateOf(false) }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        isDefaultLinkHandlerEnabled = DefaultLinkHandlerHelper.isDefaultLinkHandlerEnabled(context)
        canDrawOverlays = OverlayPermissionHelper.canDrawOverlays(context)
        val nowCanInstall =
          android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O ||
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        canInstallUnknownApps = nowCanInstall
        if (pendingInstallOnResume && nowCanInstall) {
          pendingInstallOnResume = false
          onInstallDownloadedUpdate()
        } else if (pendingInstallOnResume) {
          pendingInstallOnResume = false
        }
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(selectedCategory) {
    if (
      (selectedCategory == SettingsCategory.UPDATES ||
        selectedCategory == SettingsCategory.OVERVIEW) &&
        updateState.latestDescription.isBlank() &&
        !updateState.isChecking
    ) {
      onCheckForUpdates()
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties =
      DialogProperties(
        dismissOnBackPress = true,
        dismissOnClickOutside = false,
        usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false,
      ),
  ) {
    Surface(
      color = MaterialTheme.colorScheme.background,
      modifier = Modifier.fillMaxSize().testTag("full_settings_dialog"),
    ) {
      Column(
        modifier =
          Modifier.fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
      ) {
        // Top Header Bar
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag("close_full_settings_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = "Back",
            )
          }
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "YouTube! Settings",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.weight(1f),
          )
        }

        // Category Filter Row
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 16.dp, vertical = 4.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          SettingsCategory.entries.forEach { category ->
            val selected = selectedCategory == category
            FilterChip(
              selected = selected,
              onClick = { selectedCategory = category },
              label = { Text(category.title, fontWeight = FontWeight.SemiBold) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = YouTubeRed,
                  selectedLabelColor = Color.White,
                ),
              modifier = Modifier.testTag("settings_category_${category.name.lowercase()}"),
            )
          }
        }

        HorizontalDivider(
          color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
          modifier = Modifier.padding(top = 6.dp),
        )

        LazyColumn(
          modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          item { Spacer(modifier = Modifier.height(4.dp)) }

          // 1. ACCOUNT & SETUP
          if (
            selectedCategory == SettingsCategory.OVERVIEW ||
              selectedCategory == SettingsCategory.ACCOUNT_SETUP
          ) {
            item {
              SettingsSectionCard(
                icon = Icons.Rounded.AccountCircle,
                title = "Account & Setup",
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text =
                      if (settings.googleSignedIn) "Google Account Connected"
                      else "Not signed in",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Button(
                    onClick = { showGoogleLoginPopup = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = YouTubeRed),
                    modifier = Modifier.testTag("settings_google_login_button"),
                  ) {
                    Text(
                      text = if (settings.googleSignedIn) "Switch Account" else "Sign In",
                      color = Color.White,
                      fontWeight = FontWeight.Bold,
                    )
                  }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Link,
                      contentDescription = null,
                      tint = YouTubeRed,
                      modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                      Text(
                        text = "Open YouTube Links by Default",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                      )
                      Text(
                        text =
                          if (isDefaultLinkHandlerEnabled) "Active for YouTube links"
                          else "Tap to enable in Android Settings",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                  OutlinedButton(
                    onClick = { DefaultLinkHandlerHelper.openDefaultLinksSettings(context) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("settings_default_link_handler_button"),
                  ) {
                    Text(if (isDefaultLinkHandlerEnabled) "Manage" else "Enable")
                  }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                  onClick = {
                    onDismiss()
                    onOpenSetupWizard()
                  },
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier.fillMaxWidth().testTag("settings_open_setup_wizard_button"),
                ) {
                  Text("Open Setup Wizard")
                }
              }
            }
          }

          // 2. BACKGROUND PLAY & OVERLAY
          if (
            selectedCategory == SettingsCategory.OVERVIEW ||
              selectedCategory == SettingsCategory.BACKGROUND_OVERLAY
          ) {
            item {
              SettingsSectionCard(
                icon = Icons.Rounded.PictureInPictureAlt,
                title = "Background Play & Overlay",
              ) {
                SettingsToggleRow(
                  label = "Video Overlay on Home Button",
                  checked = settings.backgroundOverlayEnabled,
                  onCheckedChange = onBackgroundOverlayChanged,
                  testTag = "settings_bg_overlay_switch",
                )

                HorizontalDivider(
                  color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                  modifier = Modifier.padding(vertical = 6.dp),
                )

                Row(
                  modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = "Display Over Other Apps",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                  )
                  OutlinedButton(
                    onClick = { OverlayPermissionHelper.openOverlayPermissionSettings(context) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("settings_overlay_permission_button"),
                  ) {
                    Text(if (canDrawOverlays) "Allowed" else "Allow")
                  }
                }

                HorizontalDivider(
                  color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                  modifier = Modifier.padding(vertical = 6.dp),
                )

                SettingsToggleRow(
                  label = "Custom Floating Player Controls",
                  checked = settings.overlayCustomControlsEnabled,
                  onCheckedChange = onOverlayCustomControlsChanged,
                  testTag = "settings_overlay_custom_controls_switch",
                )

                AnimatedVisibility(visible = settings.overlayCustomControlsEnabled) {
                  Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                      color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                      modifier = Modifier.padding(vertical = 6.dp),
                    )
                    SettingsToggleRow(
                      label = "Next & Previous in Floating Player",
                      checked = settings.overlayShowNextPrev,
                      onCheckedChange = onOverlayShowNextPrevChanged,
                      testTag = "settings_overlay_next_prev_switch",
                    )
                  }
                }

                HorizontalDivider(
                  color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                  modifier = Modifier.padding(vertical = 6.dp),
                )

                SettingsToggleRow(
                  label = "Custom Fullscreen Video Player",
                  checked = settings.customFullscreenPlayerEnabled,
                  onCheckedChange = onCustomFullscreenPlayerChanged,
                  testTag = "settings_custom_fullscreen_player_switch",
                )

                HorizontalDivider(
                  color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                  modifier = Modifier.padding(vertical = 6.dp),
                )

                SettingsToggleRow(
                  label = "No-Cookie YouTube Overlay (yout-ube.com)",
                  checked = settings.forceYoutDashOverlayLink,
                  onCheckedChange = onForceYoutDashChanged,
                  testTag = "settings_force_yout_dash_switch",
                )

                HorizontalDivider(
                  color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                  modifier = Modifier.padding(vertical = 8.dp),
                )

                OverlaySizeSliderRow(
                  label = "Default Video Overlay Size",
                  percent = settings.overlayDefaultVideoSizePercent,
                  valueRange = 45f..95f,
                  onPercentChange = onOverlayDefaultVideoSizeChanged,
                  testTag = "settings_overlay_video_size_slider",
                )

                Spacer(modifier = Modifier.height(6.dp))

                OverlaySizeSliderRow(
                  label = "Default Shorts Overlay Size",
                  percent = settings.overlayDefaultShortsSizePercent,
                  valueRange = 30f..82f,
                  onPercentChange = onOverlayDefaultShortsSizeChanged,
                  testTag = "settings_overlay_shorts_size_slider",
                )
              }
            }
          }

          // 3. PLAYBACK NOTIFICATION
          if (
            selectedCategory == SettingsCategory.OVERVIEW ||
              selectedCategory == SettingsCategory.NOTIFICATION
          ) {
            item {
              SettingsSectionCard(
                icon = Icons.Rounded.NotificationsActive,
                title = "Playback Notification",
              ) {
                SettingsToggleRow(
                  label = "Background Playback Notification",
                  checked = settings.mediaNotificationEnabled,
                  onCheckedChange = onMediaNotificationChanged,
                  testTag = "settings_media_notif_switch",
                )

                AnimatedVisibility(visible = settings.mediaNotificationEnabled) {
                  Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    HorizontalDivider(
                      color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                      modifier = Modifier.padding(vertical = 4.dp),
                    )
                    SettingsToggleRow(
                      label = "Show Video Thumbnail",
                      checked = settings.notifShowThumbnail,
                      onCheckedChange = onNotifThumbnailChanged,
                      testTag = "settings_notif_thumbnail_switch",
                    )
                    SettingsToggleRow(
                      label = "Show Remaining Video Time",
                      checked = settings.notifShowTimeLeft,
                      onCheckedChange = onNotifTimeLeftChanged,
                      testTag = "settings_notif_time_left_switch",
                    )
                    SettingsToggleRow(
                      label = "Show Previous & Next Controls",
                      checked = settings.notifShowNextPrev,
                      onCheckedChange = onNotifNextPrevChanged,
                      testTag = "settings_notif_next_prev_switch",
                    )
                  }
                }
              }
            }
          }

          // 4. DOWNLOADS & CONVERTER
          if (
            selectedCategory == SettingsCategory.OVERVIEW ||
              selectedCategory == SettingsCategory.DOWNLOADS
          ) {
            item {
              SettingsSectionCard(
                icon = Icons.Rounded.Download,
                title = "Downloads & Converter",
              ) {
                SettingsToggleRow(
                  label = "Auto-scroll Converter Page",
                  checked = settings.autoScrollEnabled,
                  onCheckedChange = onAutoScrollChanged,
                  testTag = "settings_auto_scroll_switch",
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                  text = "Default Download Source",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = "Choose which downloader opens by default (you can also switch anytime by clicking the weblink inside the download popup)",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                  modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  settings.allDownloadSources.forEach { src ->
                    val selected = settings.defaultDownloadSourceId == src.id
                    FilterChip(
                      selected = selected,
                      onClick = { onDefaultDownloadSourceChanged(src.id) },
                      label = { Text(src.name, fontWeight = FontWeight.SemiBold) },
                      leadingIcon =
                        if (selected) {
                          {
                            Icon(
                              imageVector = Icons.Rounded.CheckCircle,
                              contentDescription = null,
                              modifier = Modifier.size(16.dp),
                            )
                          }
                        } else {
                          null
                        },
                      colors =
                        FilterChipDefaults.filterChipColors(
                          selectedContainerColor = YouTubeRed,
                          selectedLabelColor = Color.White,
                          selectedLeadingIconColor = Color.White,
                        ),
                      modifier = Modifier.testTag("settings_download_source_chip_${src.id}"),
                    )
                  }
                }

                if (settings.customDownloadSources.isNotEmpty()) {
                  Spacer(modifier = Modifier.height(8.dp))
                  Text(
                    text = "Custom Download Sources",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Spacer(modifier = Modifier.height(4.dp))
                  settings.customDownloadSources.forEach { customSrc ->
                    Surface(
                      shape = RoundedCornerShape(10.dp),
                      color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                      modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    ) {
                      Row(
                        modifier =
                          Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                      ) {
                        Column(modifier = Modifier.weight(1f)) {
                          Text(
                            text = customSrc.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                          )
                          Text(
                            text = "${customSrc.baseUrl} • ${customSrc.mode.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                          )
                        }
                        IconButton(
                          onClick = { onRemoveCustomDownloadSource(customSrc.id) },
                          modifier =
                            Modifier.testTag("settings_remove_custom_source_${customSrc.id}"),
                        ) {
                          Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete ${customSrc.name}",
                            tint = MaterialTheme.colorScheme.error,
                          )
                        }
                      }
                    }
                  }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                  onClick = { showAddCustomSourceDialog = true },
                  shape = RoundedCornerShape(12.dp),
                  modifier =
                    Modifier.fillMaxWidth().testTag("settings_add_custom_source_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = YouTubeRed,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Add Custom Download Source")
                }

                HorizontalDivider(
                  color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                  modifier = Modifier.padding(vertical = 8.dp),
                )

                Text(
                  text = "Default Download Format",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                  modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  listOf("mp4", "mkv", "webm", "mp3", "m4a").forEach { fmt ->
                    val selected = settings.defaultFormat.equals(fmt, ignoreCase = true)
                    FilterChip(
                      selected = selected,
                      onClick = { onDefaultFormatChanged(fmt) },
                      label = { Text(fmt.uppercase()) },
                      colors =
                        FilterChipDefaults.filterChipColors(
                          selectedContainerColor = YouTubeRed,
                          selectedLabelColor = Color.White,
                        ),
                      modifier = Modifier.testTag("settings_format_chip_$fmt"),
                    )
                  }
                }
              }
            }
          }

          // 5. STORAGE & CACHE MANAGEMENT
          if (
            selectedCategory == SettingsCategory.OVERVIEW ||
              selectedCategory == SettingsCategory.STORAGE_CACHE
          ) {
            item {
              StorageCacheSettingsCard(
                downloader = downloader,
              )
            }
          }

          // 6. APPEARANCE
          if (
            selectedCategory == SettingsCategory.OVERVIEW ||
              selectedCategory == SettingsCategory.APPEARANCE
          ) {
            item {
              SettingsSectionCard(
                icon = Icons.Rounded.AutoAwesome,
                title = "Appearance",
              ) {
                Text(
                  text = "YouTube Website Theme",
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                  modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  YouTubeThemeMode.entries.forEach { mode ->
                    val selected = settings.youtubeThemeMode == mode
                    FilterChip(
                      selected = selected,
                      onClick = { onYouTubeThemeModeChanged(mode) },
                      label = { Text(mode.label, fontWeight = FontWeight.SemiBold) },
                      leadingIcon =
                        if (selected) {
                          {
                            Icon(
                              imageVector = Icons.Rounded.CheckCircle,
                              contentDescription = null,
                              modifier = Modifier.size(16.dp),
                            )
                          }
                        } else {
                          null
                        },
                      colors =
                        FilterChipDefaults.filterChipColors(
                          selectedContainerColor = YouTubeRed,
                          selectedLabelColor = Color.White,
                          selectedLeadingIconColor = Color.White,
                        ),
                      modifier = Modifier.testTag("settings_theme_chip_${mode.jsKey}"),
                    )
                  }
                }

                HorizontalDivider(
                  color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                  modifier = Modifier.padding(vertical = 8.dp),
                )

                SettingsToggleRow(
                  label = "Animation Around YouTube Logo",
                  checked = settings.logoAnimationEnabled,
                  onCheckedChange = onLogoAnimationChanged,
                  testTag = "settings_logo_animation_switch",
                )
              }
            }
          }

          // 6. UPDATES
          if (
            selectedCategory == SettingsCategory.OVERVIEW ||
              selectedCategory == SettingsCategory.UPDATES
          ) {
            item {
              UpdatesSettingsCard(
                settings = settings,
                updateState = updateState,
                canInstallUnknownApps = canInstallUnknownApps,
                onInAppUpdateRemindersChanged = onInAppUpdateRemindersChanged,
                onSystemUpdateNotifChanged = onSystemUpdateNotifChanged,
                onCheckForUpdates = onCheckForUpdates,
                onStartUpdateDownload = onStartUpdateDownload,
                onCancelUpdateDownload = onCancelUpdateDownload,
                onInstallDownloadedUpdate = {
                  if (!canInstallUnknownApps) {
                    pendingInstallOnResume = true
                  }
                  onInstallDownloadedUpdate()
                },
                onOpenUpdateInBrowser = onOpenUpdateInBrowser,
                onMarkUpdateInstalled = onMarkUpdateInstalled,
              )
            }
          }

          item { Spacer(modifier = Modifier.height(24.dp)) }
        }
      }
    }
  }

  if (showGoogleLoginPopup) {
    GoogleLoginPopupDialog(
      onDismiss = { showGoogleLoginPopup = false },
      onLoginSuccess = {
        showGoogleLoginPopup = false
        onGoogleLoginSuccess()
      },
    )
  }

  if (showAddCustomSourceDialog) {
    AddCustomDownloadSourceDialog(
      onDismiss = { showAddCustomSourceDialog = false },
      onConfirmAdd = { name, url, mode, makeDefault ->
        onAddCustomDownloadSource(name, url, mode, makeDefault)
        showAddCustomSourceDialog = false
      },
    )
  }
}

@Composable
private fun UpdatesSettingsCard(
  settings: AppSettingsState,
  updateState: UpdateCheckState,
  canInstallUnknownApps: Boolean,
  onInAppUpdateRemindersChanged: (Boolean) -> Unit,
  onSystemUpdateNotifChanged: (Boolean) -> Unit,
  onCheckForUpdates: () -> Unit,
  onStartUpdateDownload: () -> Unit,
  onCancelUpdateDownload: () -> Unit,
  onInstallDownloadedUpdate: () -> Unit,
  onOpenUpdateInBrowser: () -> Unit,
  onMarkUpdateInstalled: () -> Unit,
) {
  SettingsSectionCard(
    icon = Icons.Rounded.SystemUpdate,
    title = "Updates",
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        if (updateState.isChecking) {
          CircularProgressIndicator(
            color = YouTubeRed,
            strokeWidth = 2.5.dp,
            modifier = Modifier.size(20.dp),
          )
          Spacer(modifier = Modifier.width(10.dp))
          Text(
            text = "Checking for updates...",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
          )
        } else {
          Icon(
            imageVector =
              if (updateState.hasUpdateAvailable) Icons.Rounded.SystemUpdate
              else Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = if (updateState.hasUpdateAvailable) YouTubeRed else Color(0xFF2E7D32),
            modifier = Modifier.size(20.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text =
              if (updateState.hasUpdateAvailable) "New Update Available"
              else "Up to Date",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
          )
        }
      }

      IconButton(
        onClick = onCheckForUpdates,
        enabled = !updateState.isChecking,
        modifier = Modifier.testTag("check_for_updates_button"),
      ) {
        Icon(imageVector = Icons.Rounded.Refresh, contentDescription = "Check for updates")
      }
    }

    if (updateState.latestDescription.isNotBlank()) {
      Spacer(modifier = Modifier.height(8.dp))
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth().testTag("update_release_notes_box"),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
          Text(
            text = "Release Notes",
            style = MaterialTheme.typography.labelLarge,
            color = YouTubeRed,
            fontWeight = FontWeight.Bold,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = updateState.latestDescription,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      }
    }

    if (updateState.errorMessage != null) {
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = updateState.errorMessage,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
      )
    }

    if (updateState.statusMessage.isNotBlank()) {
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = updateState.statusMessage,
        style = MaterialTheme.typography.bodySmall,
        color = YouTubeRed,
        fontWeight = FontWeight.SemiBold,
      )
    }

    Spacer(modifier = Modifier.height(10.dp))

    if (updateState.isDownloadingApk) {
      val dlMb = updateState.downloadedBytes / (1024.0 * 1024.0)
      val totalMb = updateState.totalBytes / (1024.0 * 1024.0)
      val leftMb = updateState.remainingBytes / (1024.0 * 1024.0)
      val progressLabel =
        if (updateState.totalBytes > 0L) {
          String.format(
            Locale.US,
            "%.1f MB left • %.1f MB / %.1f MB",
            leftMb,
            dlMb,
            totalMb,
          )
        } else {
          String.format(Locale.US, "%.1f MB downloaded", dlMb)
        }

      Column(modifier = Modifier.fillMaxWidth()) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = progressLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
          )
          if (updateState.downloadProgress >= 0f) {
            Text(
              text = "${(updateState.downloadProgress * 100).toInt()}%",
              style = MaterialTheme.typography.labelMedium,
              color = YouTubeRed,
              fontWeight = FontWeight.Bold,
            )
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        if (updateState.downloadProgress >= 0f) {
          LinearProgressIndicator(
            progress = { updateState.downloadProgress },
            color = YouTubeRed,
            modifier =
              Modifier.fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .testTag("update_apk_progress_bar"),
          )
        } else {
          LinearProgressIndicator(
            color = YouTubeRed,
            modifier =
              Modifier.fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .testTag("update_apk_progress_bar"),
          )
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
          onClick = onCancelUpdateDownload,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Cancel Update Download")
        }
      }
    } else {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = onStartUpdateDownload,
          shape = RoundedCornerShape(12.dp),
          colors = ButtonDefaults.buttonColors(containerColor = YouTubeRed),
          modifier = Modifier.weight(1f).testTag("download_update_apk_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text =
              if (updateState.downloadedApkPath != null) "Re-download Update"
              else "Download Update",
            color = Color.White,
            fontWeight = FontWeight.Bold,
          )
        }

        if (updateState.hasUpdateAvailable) {
          OutlinedButton(
            onClick = onMarkUpdateInstalled,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.testTag("mark_update_installed_button"),
          ) {
            Text("Mark Installed")
          }
        }
      }
    }

    if (updateState.downloadedApkPath != null && !updateState.isDownloadingApk) {
      Spacer(modifier = Modifier.height(10.dp))
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = YouTubeRed.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, YouTubeRed.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
          Text(
            text = "Installation Instructions",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = YouTubeRed,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text =
              if (!canInstallUnknownApps) {
                "1. Tap \"Grant Permission & Install\" below.\n" +
                  "2. Toggle \"Allow from this source\" ON in Android Settings.\n" +
                  "3. Return to this app to confirm installation."
              } else {
                "1. Tap \"Install Update\" below.\n" +
                  "2. Confirm \"Update\" or \"Install\" in the Android package installer."
              },
            style = MaterialTheme.typography.bodySmall,
          )
          Spacer(modifier = Modifier.height(8.dp))
          Button(
            onClick = onInstallDownloadedUpdate,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = YouTubeRed),
            modifier = Modifier.fillMaxWidth().testTag("install_downloaded_update_button"),
          ) {
            Text(
              text =
                if (!canInstallUnknownApps) "Grant Permission & Install"
                else "Install Update",
              color = Color.White,
              fontWeight = FontWeight.Bold,
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          OutlinedButton(
            onClick = onOpenUpdateInBrowser,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().testTag("open_update_in_browser_button"),
          ) {
            Text("Open APK Link in Browser")
          }
        }
      }
    } else {
      Spacer(modifier = Modifier.height(6.dp))
      OutlinedButton(
        onClick = onOpenUpdateInBrowser,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("open_update_in_browser_button"),
      ) {
        Text("Download via Browser Instead")
      }
    }

    HorizontalDivider(
      color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
      modifier = Modifier.padding(vertical = 10.dp),
    )

    SettingsToggleRow(
      label = "In-App Update Reminders",
      checked = settings.inAppUpdateRemindersEnabled,
      onCheckedChange = onInAppUpdateRemindersChanged,
      testTag = "settings_in_app_update_reminder_switch",
    )

    SettingsToggleRow(
      label = "Notification Panel Update Alerts",
      checked = settings.systemUpdateNotificationEnabled,
      onCheckedChange = onSystemUpdateNotifChanged,
      testTag = "settings_sys_update_notif_switch",
    )
  }
}

@Composable
private fun StorageCacheSettingsCard(downloader: YouTubeDownloader) {
  var cacheSizeBytes by remember { mutableStateOf(0L) }
  var isCalculating by remember { mutableStateOf(true) }
  var isClearing by remember { mutableStateOf(false) }
  var lastClearedMessage by remember { mutableStateOf<String?>(null) }

  val context = LocalContext.current

  fun refreshCacheSize() {
    isCalculating = true
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
      val size = downloader.computeMediaCacheSizeBytes()
      kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
        cacheSizeBytes = size
        isCalculating = false
      }
    }
  }

  LaunchedEffect(Unit) {
    refreshCacheSize()
  }

  val cacheMb = cacheSizeBytes / (1024.0 * 1024.0)

  SettingsSectionCard(
    icon = androidx.compose.material.icons.Icons.Rounded.Storage,
    title = "Storage & Local Media Cache",
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "Temporary Web & Media Cache",
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(2.dp))
        if (isCalculating) {
          Text(
            text = "Calculating storage size...",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          Text(
            text = String.format(Locale.US, "Using %.2f MB of device storage", cacheMb),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      IconButton(
        onClick = { refreshCacheSize() },
        enabled = !isCalculating && !isClearing,
        modifier = Modifier.testTag("refresh_cache_size_button"),
      ) {
        Icon(
          imageVector = androidx.compose.material.icons.Icons.Rounded.Refresh,
          contentDescription = "Refresh cache size",
        )
      }
    }

    if (lastClearedMessage != null) {
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = lastClearedMessage!!,
        style = MaterialTheme.typography.bodySmall,
        color = Color(0xFF2E7D32),
        fontWeight = FontWeight.SemiBold,
      )
    }

    Spacer(modifier = Modifier.height(10.dp))

    Button(
      onClick = {
        isClearing = true
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
          val freed = downloader.clearMediaCache()
          val freedMb = freed / (1024.0 * 1024.0)
          kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            isClearing = false
            cacheSizeBytes = downloader.computeMediaCacheSizeBytes()
            lastClearedMessage = String.format(Locale.US, "Successfully cleared %.2f MB of cache space!", freedMb)
          }
        }
      },
      enabled = !isCalculating && !isClearing,
      shape = RoundedCornerShape(12.dp),
      colors = ButtonDefaults.buttonColors(containerColor = YouTubeRed),
      modifier = Modifier.fillMaxWidth().testTag("clear_media_cache_button"),
    ) {
      if (isClearing) {
        CircularProgressIndicator(
          color = Color.White,
          strokeWidth = 2.dp,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text("Reclaiming Space...", color = Color.White, fontWeight = FontWeight.Bold)
      } else {
        Icon(
          imageVector = androidx.compose.material.icons.Icons.Rounded.DeleteOutline,
          contentDescription = null,
          tint = Color.White,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text("Clear Local Cache & Reclaim Space", color = Color.White, fontWeight = FontWeight.Bold)
      }
    }
  }
}

@Composable
private fun SettingsSectionCard(
  icon: ImageVector,
  title: String,
  content: @Composable () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = YouTubeRed,
          modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.ExtraBold,
        )
      }
      Spacer(modifier = Modifier.height(12.dp))
      content()
    }
  }
}

@Composable
private fun SettingsToggleRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = FontWeight.SemiBold,
      modifier = Modifier.weight(1f).padding(end = 12.dp),
    )
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      colors =
        SwitchDefaults.colors(
          checkedThumbColor = Color.White,
          checkedTrackColor = YouTubeRed,
        ),
      modifier = Modifier.testTag(testTag),
    )
  }
}

@Composable
private fun OverlaySizeSliderRow(
  label: String,
  percent: Int,
  valueRange: ClosedFloatingPointRange<Float>,
  onPercentChange: (Int) -> Unit,
  testTag: String,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.weight(1f),
      )
      Surface(
        shape = RoundedCornerShape(8.dp),
        color = YouTubeRed.copy(alpha = 0.14f),
      ) {
        Text(
          text = "$percent%",
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.Bold,
          color = YouTubeRed,
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
      }
    }
    Slider(
      value = percent.toFloat().coerceIn(valueRange.start, valueRange.endInclusive),
      onValueChange = { onPercentChange(it.toInt()) },
      valueRange = valueRange,
      colors =
        SliderDefaults.colors(
          thumbColor = YouTubeRed,
          activeTrackColor = YouTubeRed,
          inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
        ),
      modifier = Modifier.fillMaxWidth().testTag(testTag),
    )
  }
}

@Composable
fun UpdateAvailableReminderDialog(
  description: String,
  onDownloadNow: () -> Unit,
  onDismiss: () -> Unit,
) {
  Dialog(
    onDismissRequest = onDismiss,
    properties =
      DialogProperties(
        usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false,
      ),
  ) {
    Box(
      modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp),
      contentAlignment = Alignment.Center,
    ) {
      Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 10.dp,
        shadowElevation = 16.dp,
        border = BorderStroke(1.dp, YouTubeRed.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).testTag("update_reminder_dialog"),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(22.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Rounded.SystemUpdate,
              contentDescription = null,
              tint = YouTubeRed,
              modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
              text = "Update Available",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.ExtraBold,
            )
          }
          Spacer(modifier = Modifier.height(12.dp))
          Text(
            text = description.ifBlank { "A new version of YouTube! is ready to download." },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(20.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(onClick = onDismiss) {
              Text("Later")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
              onClick = onDownloadNow,
              shape = RoundedCornerShape(14.dp),
              colors = ButtonDefaults.buttonColors(containerColor = YouTubeRed),
            ) {
              Text("View & Download", color = Color.White, fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }
  }
}
