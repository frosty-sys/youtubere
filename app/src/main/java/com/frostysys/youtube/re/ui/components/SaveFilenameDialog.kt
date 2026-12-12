package com.frostysys.youtube.re.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.frostysys.youtube.re.download.YouTubeDownloader
import com.frostysys.youtube.re.model.PendingWebDownload
import com.frostysys.youtube.re.ui.theme.YouTubeRed

/**
 * Prompts the user to confirm/customize their filename and format (defaults to .mp4 even when
 * the download website outputs .bin) and saves to Downloads/YouTube! Downloads.
 */
@Composable
fun SaveFilenameDialog(
  pendingDownload: PendingWebDownload,
  defaultFormat: String = "mp4",
  onFormatSelected: (String) -> Unit = {},
  onDismiss: () -> Unit,
  onConfirmDefaultLocation: (chosenFileName: String) -> Unit,
  onConfirmSaveAs: (chosenFileName: String) -> Unit,
) {
  val initialFileName =
    remember(pendingDownload, defaultFormat) {
      val raw = pendingDownload.suggestedFileName
      val ext = raw.substringAfterLast('.', "").lowercase()
      val base = raw.substringBeforeLast('.').ifBlank { "youtube_video" }
      if (ext in setOf("", "bin", "dat", "tmp", "unk", "octet-stream")) {
        "$base.${defaultFormat.ifBlank { "mp4" }}"
      } else {
        raw
      }
    }

  var fileName by remember(initialFileName) { mutableStateOf(initialFileName) }
  val formats = listOf("mp4", "mkv", "webm", "mp3", "m4a")
  val currentExt = fileName.substringAfterLast('.', defaultFormat).lowercase()

  val qualityTags = listOf("1080p", "720p", "480p", "360p", "Audio")
  var selectedTag by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = "Save Video",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
      )
    },
    text = {
      Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
          value = fileName,
          onValueChange = { fileName = it },
          label = { Text("File name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("filename_input"),
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
          text = "Format",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          formats.forEach { fmt ->
            val isSelected = currentExt == fmt
            FilterChip(
              selected = isSelected,
              onClick = {
                val cleanBase = fileName.substringBeforeLast('.').ifBlank { "youtube_video" }
                fileName = "$cleanBase.$fmt"
                onFormatSelected(fmt)
              },
              label = { Text(fmt.uppercase()) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = YouTubeRed.copy(alpha = 0.18f),
                  selectedLabelColor = YouTubeRed,
                ),
              modifier = Modifier.testTag("format_chip_$fmt"),
            )
          }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
          text = "Quality tag",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          qualityTags.forEach { tag ->
            FilterChip(
              selected = selectedTag == tag,
              onClick = {
                selectedTag = if (selectedTag == tag) null else tag
                val ext = fileName.substringAfterLast('.', defaultFormat)
                val cleanBase =
                  fileName
                    .substringBeforeLast('.')
                    .replace(Regex("_(1080p|720p|480p|360p|Audio)$"), "")
                fileName =
                  if (selectedTag != null) "${cleanBase}_$tag.$ext" else "$cleanBase.$ext"
              },
              label = { Text(tag) },
            )
          }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "Downloads/${YouTubeDownloader.DOWNLOAD_FOLDER_NAME}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
          onClick = { onConfirmSaveAs(fileName.ifBlank { initialFileName }) },
          shape = RoundedCornerShape(20.dp),
          modifier = Modifier.testTag("filename_save_as_btn"),
        ) {
          Icon(
            imageVector = Icons.Rounded.FolderOpen,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text("Save As")
        }

        Button(
          onClick = { onConfirmDefaultLocation(fileName.ifBlank { initialFileName }) },
          colors =
            ButtonDefaults.buttonColors(containerColor = YouTubeRed, contentColor = Color.White),
          shape = RoundedCornerShape(20.dp),
          modifier = Modifier.testTag("filename_confirm_btn"),
        ) {
          Icon(
            imageVector = Icons.Rounded.SaveAlt,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text("Download")
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}
