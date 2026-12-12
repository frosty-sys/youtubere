package com.frostysys.youtube.re.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.frostysys.youtube.re.model.DownloadTaskState
import com.frostysys.youtube.re.model.SavedDownloadItem
import com.frostysys.youtube.re.ui.theme.YouTubeRed
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Formats the download banner/queue subtitle including total MB left across the queue,
 * active downloaded/total size, and any additional queued items.
 */
fun formatRemainingDownloadDetail(
  downloadedBytes: Long,
  totalBytes: Long,
  queuedCount: Int = 0,
  totalQueueRemainingBytes: Long = 0L,
): String {
  val queueSuffix = if (queuedCount > 0) " • +$queuedCount queued" else ""
  val activeRemaining = (totalBytes - downloadedBytes).coerceAtLeast(0L)
  val totalRemaining = maxOf(activeRemaining, totalQueueRemainingBytes)
  return if (totalRemaining > 0L || totalBytes > 0L) {
    val totalLeftMb = totalRemaining / (1024.0 * 1024.0)
    val leftPrefix =
      if (queuedCount > 0) {
        String.format(Locale.US, "Total %.1f MB left", totalLeftMb)
      } else {
        String.format(Locale.US, "%.1f MB left", totalLeftMb)
      }
    val progressRatio =
      if (totalBytes > 0L) {
        " • ${formatBannerBytes(downloadedBytes)} / ${formatBannerBytes(totalBytes)}"
      } else {
        " • ${formatBannerBytes(downloadedBytes)} downloaded"
      }
    "$leftPrefix$progressRatio$queueSuffix"
  } else {
    "${formatBannerBytes(downloadedBytes)} downloaded$queueSuffix"
  }
}

/**
 * Chrome-style top floating download notification banner.
 * Shows live progress and total MB left while downloading, and auto-dismisses 5 seconds after completion.
 */
@Composable
fun TopDownloadNotificationBanner(
  downloadState: DownloadTaskState,
  onCancel: () -> Unit,
  onDismiss: () -> Unit,
  onOpenCompleted: (SavedDownloadItem) -> Unit,
  modifier: Modifier = Modifier,
) {
  LaunchedEffect(downloadState) {
    if (downloadState is DownloadTaskState.Completed || downloadState is DownloadTaskState.Failed) {
      delay(5000L)
      onDismiss()
    }
  }

  AnimatedVisibility(
    visible = downloadState !is DownloadTaskState.Idle,
    enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
    exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
    modifier =
      modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(14.dp),
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 8.dp,
      shadowElevation = 10.dp,
      modifier = Modifier.fillMaxWidth().testTag("top_download_banner"),
    ) {
      when (downloadState) {
        is DownloadTaskState.Preparing -> {
          val totalLeftSuffix =
            if (downloadState.totalQueueRemainingBytes > 0L) {
              val mbLeft = downloadState.totalQueueRemainingBytes / (1024.0 * 1024.0)
              String.format(Locale.US, " (Total %.1f MB left)", mbLeft)
            } else {
              ""
            }
          val queueLabel =
            if (downloadState.queuedCount > 0) {
              "Starting download (+${downloadState.queuedCount} queued)$totalLeftSuffix"
            } else {
              "Starting download$totalLeftSuffix"
            }
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.Download,
              contentDescription = null,
              tint = YouTubeRed,
              modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = queueLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = downloadState.fileName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Spacer(modifier = Modifier.height(6.dp))
              LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = YouTubeRed,
              )
            }
            IconButton(onClick = onCancel) {
              Icon(imageVector = Icons.Rounded.Close, contentDescription = "Cancel")
            }
          }
        }

        is DownloadTaskState.Downloading -> {
          val pctText =
            if (downloadState.progress >= 0f) "${(downloadState.progress * 100).toInt()}%"
            else formatBannerBytes(downloadState.downloadedBytes)
          val sizeDetail =
            formatRemainingDownloadDetail(
              downloadedBytes = downloadState.downloadedBytes,
              totalBytes = downloadState.totalBytes,
              queuedCount = downloadState.queuedCount,
              totalQueueRemainingBytes = downloadState.effectiveTotalRemainingBytes,
            )

          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.Download,
              contentDescription = null,
              tint = YouTubeRed,
              modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = downloadState.fileName,
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = pctText,
                  style = MaterialTheme.typography.labelSmall,
                  color = YouTubeRed,
                  fontWeight = FontWeight.Bold,
                )
              }
              Text(
                text = sizeDetail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("top_download_banner_mb_left"),
              )
              Spacer(modifier = Modifier.height(6.dp))
              if (downloadState.progress >= 0f) {
                LinearProgressIndicator(
                  progress = { downloadState.progress },
                  modifier = Modifier.fillMaxWidth().height(3.5.dp),
                  color = YouTubeRed,
                )
              } else {
                LinearProgressIndicator(
                  modifier = Modifier.fillMaxWidth().height(3.5.dp),
                  color = YouTubeRed,
                )
              }
            }
            IconButton(onClick = onCancel) {
              Icon(imageVector = Icons.Rounded.Close, contentDescription = "Cancel")
            }
          }
        }

        is DownloadTaskState.Completed -> {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = Color(0xFF2E7D32),
              modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "File downloaded",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = downloadState.destinationDescription,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            downloadState.item?.let { savedItem ->
              TextButton(onClick = { onOpenCompleted(savedItem) }) {
                Text("Open", color = YouTubeRed, fontWeight = FontWeight.Bold)
              }
            }
          }
        }

        is DownloadTaskState.Failed -> {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.ErrorOutline,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.error,
              modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Download failed",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.error,
              )
              Text(
                text = downloadState.reason,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            IconButton(onClick = onDismiss) {
              Icon(imageVector = Icons.Rounded.Close, contentDescription = "Dismiss")
            }
          }
        }

        DownloadTaskState.Idle -> {}
      }
    }
  }
}

private fun formatBannerBytes(bytes: Long): String {
  if (bytes < 1024L) return "$bytes B"
  val kb = bytes / 1024.0
  if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
  val mb = kb / 1024.0
  return String.format(Locale.US, "%.1f MB", mb)
}
