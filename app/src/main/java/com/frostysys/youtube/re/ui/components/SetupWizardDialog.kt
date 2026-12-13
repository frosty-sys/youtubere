package com.frostysys.youtube.re.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.frostysys.youtube.re.model.AppSettingsState
import com.frostysys.youtube.re.playback.OverlayPermissionHelper
import com.frostysys.youtube.re.settings.DefaultLinkHandlerHelper
import com.frostysys.youtube.re.ui.theme.YouTubeRed

private const val GOOGLE_YOUTUBE_LOGIN_URL =
  "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F"

@Composable
fun SetupWizardDialog(
  settings: AppSettingsState,
  onToggleBackgroundOverlay: (Boolean) -> Unit,
  onToggleMediaNotification: (Boolean) -> Unit,
  onGoogleLoginDetected: () -> Unit,
  onCompleteSetup: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var currentStep by remember { mutableIntStateOf(0) }
  var showLoginPopup by remember { mutableStateOf(false) }
  var isDefaultLinkHandlerEnabled by remember {
    mutableStateOf(DefaultLinkHandlerHelper.isDefaultLinkHandlerEnabled(context))
  }
  var canDrawOverlays by remember {
    mutableStateOf(OverlayPermissionHelper.canDrawOverlays(context))
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        isDefaultLinkHandlerEnabled = DefaultLinkHandlerHelper.isDefaultLinkHandlerEnabled(context)
        canDrawOverlays = OverlayPermissionHelper.canDrawOverlays(context)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  var notifPermissionGranted by remember {
    mutableStateOf(
      Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
    )
  }

  val notifPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      notifPermissionGranted = granted
    }

  Dialog(
    onDismissRequest = {},
    properties =
      DialogProperties(
        dismissOnBackPress = false,
        dismissOnClickOutside = false,
        usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false,
      ),
  ) {
    Box(
      modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 16.dp),
      contentAlignment = Alignment.Center,
    ) {
      Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 10.dp,
        shadowElevation = 16.dp,
        border = BorderStroke(1.dp, YouTubeRed.copy(alpha = 0.35f)),
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 460.dp)
            .testTag("setup_wizard_dialog"),
      ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
      ) {
        // Expressive M3 Step Pill Header
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = YouTubeRed,
              modifier = Modifier.size(34.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.PlayCircleFilled,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(20.dp),
                )
              }
            }
            Text(
              text = "YouTube! Setup",
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.ExtraBold,
            )
          }
        }

        Spacer(modifier = Modifier.height(20.dp))

        AnimatedContent(targetState = currentStep, label = "setup_step") { step ->
          if (step == 0) {
            Column(
              modifier = Modifier.fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.PictureInPictureAlt,
                      contentDescription = null,
                      tint = YouTubeRed,
                      modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                      text = "Home Button Video Overlay",
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.SemiBold,
                    )
                  }
                  Switch(
                    checked = settings.backgroundOverlayEnabled,
                    onCheckedChange = onToggleBackgroundOverlay,
                    colors =
                      SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = YouTubeRed,
                      ),
                    modifier = Modifier.testTag("wizard_overlay_switch"),
                  )
                }
              }

              Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.PictureInPictureAlt,
                      contentDescription = null,
                      tint = YouTubeRed,
                      modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                      text = "Display Over Other Apps",
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.SemiBold,
                    )
                  }
                  if (canDrawOverlays) {
                    Icon(
                      imageVector = Icons.Rounded.CheckCircle,
                      contentDescription = "Overlay permission granted",
                      tint = Color(0xFF2E7D32),
                      modifier = Modifier.size(24.dp),
                    )
                  } else {
                    TextButton(
                      onClick = { OverlayPermissionHelper.openOverlayPermissionSettings(context) },
                      modifier = Modifier.testTag("wizard_overlay_permission_button"),
                    ) {
                      Text("Allow", color = YouTubeRed, fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }

              Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.NotificationsActive,
                      contentDescription = null,
                      tint = YouTubeRed,
                      modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                      text = "Background Play Notification",
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.SemiBold,
                    )
                  }
                  Switch(
                    checked = settings.mediaNotificationEnabled,
                    onCheckedChange = { enabled ->
                      onToggleMediaNotification(enabled)
                      if (
                        enabled &&
                          Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                          !notifPermissionGranted
                      ) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                      }
                    },
                    colors =
                      SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = YouTubeRed,
                      ),
                    modifier = Modifier.testTag("wizard_notification_switch"),
                  )
                }
              }

              Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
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
                      modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                      text = "Open YouTube Links by Default",
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.SemiBold,
                    )
                  }
                  if (isDefaultLinkHandlerEnabled) {
                    Icon(
                      imageVector = Icons.Rounded.CheckCircle,
                      contentDescription = "Default link handler enabled",
                      tint = Color(0xFF2E7D32),
                      modifier = Modifier.size(24.dp),
                    )
                  } else {
                    TextButton(
                      onClick = { DefaultLinkHandlerHelper.openDefaultLinksSettings(context) },
                      modifier = Modifier.testTag("wizard_default_links_button"),
                    ) {
                      Text("Set", color = YouTubeRed, fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }

              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionGranted) {
                OutlinedButton(
                  onClick = {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                  },
                  shape = RoundedCornerShape(14.dp),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text("Grant Notification Permission")
                }
              }

              Spacer(modifier = Modifier.height(6.dp))

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                TextButton(
                  onClick = onCompleteSetup,
                  modifier = Modifier.testTag("setup_wizard_skip_all_button"),
                ) {
                  Text("Skip Setup", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Button(
                  onClick = { currentStep = 1 },
                  shape = RoundedCornerShape(16.dp),
                  colors = ButtonDefaults.buttonColors(containerColor = YouTubeRed),
                  modifier = Modifier.testTag("setup_wizard_next_button"),
                ) {
                  Text("Continue", color = Color.White, fontWeight = FontWeight.Bold)
                }
              }
            }
          } else {
            Column(
              modifier = Modifier.fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(16.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector =
                      if (settings.googleSignedIn) Icons.Rounded.CheckCircle
                      else Icons.Rounded.AccountCircle,
                    contentDescription = null,
                    tint = if (settings.googleSignedIn) Color(0xFF2E7D32) else YouTubeRed,
                    modifier = Modifier.size(34.dp),
                  )
                  Spacer(modifier = Modifier.width(12.dp))
                  Text(
                    text =
                      if (settings.googleSignedIn) "Google Account Connected"
                      else "Google Account Sign-In (Optional)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }

              Button(
                onClick = { showLoginPopup = true },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = YouTubeRed),
                modifier = Modifier.fillMaxWidth().testTag("setup_wizard_google_login_button"),
              ) {
                Text(
                  text =
                    if (settings.googleSignedIn) "Switch Google Account"
                    else "Sign in with Google",
                  color = Color.White,
                  fontWeight = FontWeight.Bold,
                )
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                TextButton(onClick = { currentStep = 0 }) {
                  Text("Back", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                OutlinedButton(
                  onClick = onCompleteSetup,
                  shape = RoundedCornerShape(16.dp),
                  modifier = Modifier.testTag("setup_wizard_finish_button"),
                ) {
                  Text(
                    text = if (settings.googleSignedIn) "Finish" else "Skip & Finish",
                    fontWeight = FontWeight.Bold,
                  )
                }
              }
            }
          }
        }
      }
    }
    }
  }

  if (showLoginPopup) {
    GoogleLoginPopupDialog(
      onDismiss = { showLoginPopup = false },
      onLoginSuccess = {
        showLoginPopup = false
        onGoogleLoginDetected()
        onCompleteSetup()
      },
    )
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GoogleLoginPopupDialog(
  onDismiss: () -> Unit,
  onLoginSuccess: () -> Unit,
) {
  var isLoading by remember { mutableStateOf(true) }
  var isWebViewReady by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    withFrameNanos {}
    isWebViewReady = true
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
    Box(
      modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 16.dp),
      contentAlignment = Alignment.Center,
    ) {
      Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 12.dp,
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 520.dp)
            .fillMaxHeight(0.84f)
            .testTag("google_login_popup_dialog"),
      ) {
        Column(modifier = Modifier.fillMaxSize()) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Google Sign-In",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            IconButton(onClick = onDismiss) {
              Icon(imageVector = Icons.Rounded.Close, contentDescription = "Close login")
            }
          }

          if (isLoading) {
            LinearProgressIndicator(
              color = YouTubeRed,
              modifier = Modifier.fillMaxWidth().height(2.5.dp),
            )
          }

          if (!isWebViewReady) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
              CircularProgressIndicator(color = YouTubeRed)
            }
          } else {
          AndroidView(
          factory = { ctx ->
            WebView(ctx).apply {
              layoutParams =
                ViewGroup.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT,
                  ViewGroup.LayoutParams.MATCH_PARENT,
                )
              CookieManager.getInstance().setAcceptCookie(true)
              CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
              settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                userAgentString = userAgentString.replace("; wv", "")
              }
              webViewClient =
                object : WebViewClient() {
                  private fun checkIfLoggedIn(url: String?): Boolean {
                    val cookies =
                      runCatching {
                        CookieManager.getInstance().getCookie("https://m.youtube.com").orEmpty() +
                          ";" +
                          CookieManager.getInstance().getCookie("https://accounts.google.com").orEmpty()
                      }.getOrDefault("")
                    val hasAuthCookie =
                      cookies.contains("SID=") ||
                        cookies.contains("SSID=") ||
                        cookies.contains("SAPISID=")
                    val redirectedToYoutube =
                      url != null &&
                        (url.startsWith("https://m.youtube.com") ||
                          url.startsWith("https://www.youtube.com")) &&
                        !url.contains("accounts.google.com")
                    return hasAuthCookie && redirectedToYoutube
                  }

                  override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    isLoading = true
                    if (checkIfLoggedIn(url)) {
                      CookieManager.getInstance().flush()
                      onLoginSuccess()
                    }
                  }

                  override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    isLoading = false
                    if (checkIfLoggedIn(url)) {
                      CookieManager.getInstance().flush()
                      onLoginSuccess()
                    }
                  }
                }
              loadUrl(GOOGLE_YOUTUBE_LOGIN_URL)
            }
          },
          modifier = Modifier.fillMaxSize(),
        )
          }
        }
      }
    }
  }
}
