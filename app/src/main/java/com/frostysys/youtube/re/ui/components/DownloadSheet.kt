package com.frostysys.youtube.re.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frostysys.youtube.re.R
import com.frostysys.youtube.re.download.YouTubeDownloader
import com.frostysys.youtube.re.model.DownloadSortOption
import com.frostysys.youtube.re.model.DownloadSource
import com.frostysys.youtube.re.model.DownloadSourceMode
import com.frostysys.youtube.re.model.QueueTaskStatus
import com.frostysys.youtube.re.model.QueuedDownloadTask
import com.frostysys.youtube.re.model.SavedDownloadItem
import com.frostysys.youtube.re.model.SettingsCategory
import com.frostysys.youtube.re.ui.theme.YouTubeRed
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class MediaThumbnailData(
  val bitmap: Bitmap?,
  val durationMs: Long,
)

private object ThumbnailCache {
  private val bitmapCache = LruCache<String, Bitmap>(36)
  private val durationCache = HashMap<String, Long>()

  @Synchronized
  fun get(key: String): MediaThumbnailData? {
    val bmp = bitmapCache.get(key)
    val dur = durationCache[key]
    if (bmp == null && dur == null) return null
    return MediaThumbnailData(bmp, dur ?: 0L)
  }

  @Synchronized
  fun put(key: String, bitmap: Bitmap?, durationMs: Long) {
    if (bitmap != null) {
      bitmapCache.put(key, bitmap)
    }
    durationCache[key] = durationMs
  }
}

fun filterAndSortDownloads(
  items: List<SavedDownloadItem>,
  searchQuery: String,
  sortOption: DownloadSortOption,
  sortAscending: Boolean,
): List<SavedDownloadItem> {
  val trimmedQuery = searchQuery.trim()
  val filtered =
    if (trimmedQuery.isEmpty()) {
      items
    } else {
      val queryTokens =
        trimmedQuery
          .lowercase(Locale.getDefault())
          .replace('_', ' ')
          .replace('-', ' ')
          .split(Regex("\\s+"))
          .filter { it.isNotEmpty() }

      items.filter { item ->
        val normalizedName =
          item.name
            .lowercase(Locale.getDefault())
            .replace('_', ' ')
            .replace('-', ' ')
        queryTokens.all { token -> normalizedName.contains(token) }
      }
    }

  val sorted =
    when (sortOption) {
      DownloadSortOption.DATE_ADDED -> filtered.sortedByDescending { it.modifiedAtMillis }
      DownloadSortOption.FILE_SIZE -> filtered.sortedByDescending { it.sizeBytes }
      DownloadSortOption.ALPHABETICAL ->
        filtered.sortedBy { it.name.lowercase(Locale.getDefault()) }
    }
  return if (sortAscending) sorted.reversed() else sorted
}

private suspend fun loadMediaThumbnail(
  context: Context,
  item: SavedDownloadItem,
): MediaThumbnailData =
  withContext(Dispatchers.IO) {
    ThumbnailCache.get(item.uriString)?.let { return@withContext it }

    val isAudio =
      item.mimeType.startsWith("audio/") ||
        item.name.endsWith(".m4a", ignoreCase = true) ||
        item.name.endsWith(".mp3", ignoreCase = true)

    var extractedBitmap: Bitmap? = null
    var durationMs = 0L

    val retriever = MediaMetadataRetriever()
    try {
      val path = item.absolutePath
      if (!path.isNullOrBlank() && File(path).exists()) {
        retriever.setDataSource(path)
      } else {
        val uri = Uri.parse(item.uriString)
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
        if (pfd != null) {
          pfd.use { retriever.setDataSource(it.fileDescriptor) }
        } else {
          retriever.setDataSource(context, uri)
        }
      }

      durationMs =
        retriever
          .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
          ?.toLongOrNull() ?: 0L

      if (!isAudio) {
        val rawFrame =
          retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.frameAtTime
        if (rawFrame != null) {
          extractedBitmap =
            Bitmap.createScaledBitmap(rawFrame, 160, 90, true).also { scaled ->
              if (scaled != rawFrame) rawFrame.recycle()
            }
        }
      } else {
        val embeddedArt = retriever.embeddedPicture
        if (embeddedArt != null && embeddedArt.isNotEmpty()) {
          val decoded =
            android.graphics.BitmapFactory.decodeByteArray(embeddedArt, 0, embeddedArt.size)
          if (decoded != null) {
            extractedBitmap =
              Bitmap.createScaledBitmap(decoded, 120, 90, true).also { scaled ->
                if (scaled != decoded) decoded.recycle()
              }
          }
        }
      }
    } catch (_: Exception) {
      if (!isAudio && !item.absolutePath.isNullOrBlank()) {
        runCatching {
          @Suppress("DEPRECATION")
          extractedBitmap =
            ThumbnailUtils.createVideoThumbnail(
              item.absolutePath,
              MediaStore.Images.Thumbnails.MINI_KIND,
            )
        }
      }
    } finally {
      runCatching { retriever.release() }
    }

    val result = MediaThumbnailData(extractedBitmap, durationMs)
    ThumbnailCache.put(item.uriString, extractedBitmap, durationMs)
    result
  }

@Composable
fun BottomLeftDownloadControls(
  showDownloadAction: Boolean,
  isDownloading: Boolean,
  savedCount: Int,
  onDownloadClick: () -> Unit,
  onOpenDownloadsClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.navigationBarsPadding().padding(start = 8.dp, bottom = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(2.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (showDownloadAction) {
      Box(
        contentAlignment = Alignment.Center,
        modifier =
          Modifier.size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onDownloadClick)
            .testTag("bottom_left_download_button"),
      ) {
        Surface(
          shape = CircleShape,
          color = Color(0xE6141414),
          border = BorderStroke(1.dp, YouTubeRed.copy(alpha = 0.85f)),
          shadowElevation = 4.dp,
          modifier = Modifier.size(36.dp),
        ) {
          Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            if (isDownloading) {
              CircularProgressIndicator(
                color = YouTubeRed,
                strokeWidth = 2.dp,
                modifier = Modifier.size(26.dp),
              )
            }
            Icon(
              imageVector = Icons.Rounded.Download,
              contentDescription = stringResource(R.string.download_video),
              tint = YouTubeRed,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }

    Box(
      contentAlignment = Alignment.Center,
      modifier =
        Modifier.size(48.dp)
          .clip(CircleShape)
          .clickable(onClick = onOpenDownloadsClick)
          .testTag("bottom_left_downloads_library_button"),
    ) {
      Surface(
        shape = CircleShape,
        color = Color(0xD91A1A1A),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
        shadowElevation = 4.dp,
        modifier = Modifier.size(34.dp),
      ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
          Icon(
            imageVector = Icons.Rounded.Folder,
            contentDescription = stringResource(R.string.offline_downloads),
            tint = Color.White,
            modifier = Modifier.size(16.dp),
          )
          if (savedCount > 0) {
            Box(
              modifier =
                Modifier.align(Alignment.TopEnd)
                  .padding(top = 5.dp, end = 5.dp)
                  .size(7.dp)
                  .clip(CircleShape)
                  .background(YouTubeRed)
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedDownloadsSheet(
  savedDownloads: List<SavedDownloadItem>,
  downloadQueue: List<QueuedDownloadTask> = emptyList(),
  autoScrollEnabled: Boolean = true,
  onAutoScrollChanged: (Boolean) -> Unit = {},
  defaultFormat: String = "mp4",
  onDefaultFormatChanged: (String) -> Unit = {},
  defaultDownloadSourceId: String = DownloadSource.ID_SSYOUTUBE,
  customDownloadSources: List<DownloadSource> = emptyList(),
  onDefaultDownloadSourceChanged: (String) -> Unit = {},
  onAddCustomDownloadSource:
    (name: String, url: String, mode: DownloadSourceMode, makeDefault: Boolean) -> DownloadSource? =
    { _, _, _, _ ->
      null
    },
  onOpenFullSettings: (SettingsCategory) -> Unit = {},
  onCancelQueuedTask: (String) -> Unit = {},
  onRetryQueuedTask: (String) -> Unit = {},
  onRemoveQueuedTask: (String) -> Unit = {},
  onClearFinishedQueue: () -> Unit = {},
  onDismiss: () -> Unit,
  onPlaySavedItem: (SavedDownloadItem) -> Unit,
  onOpenInOverlaySavedItem: (SavedDownloadItem) -> Unit = {},
  onOpenExternalSavedItem: (SavedDownloadItem) -> Unit,
  onDeleteSavedItem: (SavedDownloadItem) -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  var searchQuery by remember { mutableStateOf("") }
  var sortOption by remember { mutableStateOf(DownloadSortOption.DATE_ADDED) }
  var sortAscending by remember { mutableStateOf(false) }
  var showSettingsPanel by remember { mutableStateOf(false) }
  var showAddCustomSourceDialog by remember { mutableStateOf(false) }
  val allSources = remember(customDownloadSources) {
    DownloadSource.BUILT_IN_SOURCES + customDownloadSources
  }

  val sortedDownloads =
    remember(savedDownloads, searchQuery, sortOption, sortAscending) {
      filterAndSortDownloads(
        items = savedDownloads,
        searchQuery = searchQuery,
        sortOption = sortOption,
        sortAscending = sortAscending,
      )
    }

  val totalDownloadedBytes =
    remember(savedDownloads) { savedDownloads.sumOf { it.sizeBytes.coerceAtLeast(0L) } }

  var freeDeviceBytes by remember { mutableStateOf(0L) }
  LaunchedEffect(savedDownloads) {
    freeDeviceBytes =
      withContext(Dispatchers.IO) {
        runCatching {
          val stat = StatFs(Environment.getDataDirectory().path)
          stat.availableBytes.coerceAtLeast(0L)
        }.getOrDefault(0L)
      }
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 20.dp)
          .padding(bottom = 20.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "${YouTubeDownloader.DOWNLOAD_FOLDER_NAME} (${savedDownloads.size})",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.weight(1f),
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = { onOpenFullSettings(SettingsCategory.UPDATES) },
            modifier = Modifier.testTag("downloads_updates_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.SystemUpdate,
              contentDescription = "Updates",
              tint = YouTubeRed,
            )
          }

          IconButton(
            onClick = { showSettingsPanel = !showSettingsPanel },
            modifier = Modifier.testTag("downloads_settings_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Settings,
              contentDescription = "Download settings",
              tint =
                if (showSettingsPanel) YouTubeRed else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      AnimatedVisibility(visible = showSettingsPanel) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
          border = BorderStroke(1.dp, YouTubeRed.copy(alpha = 0.35f)),
          modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
          Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "Auto-scroll download page",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
              )
              Switch(
                checked = autoScrollEnabled,
                onCheckedChange = onAutoScrollChanged,
                colors =
                  SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = YouTubeRed,
                  ),
                modifier = Modifier.testTag("auto_scroll_ssyoutube_switch"),
              )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
              text = "Default download source",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              allSources.forEach { src ->
                val selected = defaultDownloadSourceId == src.id
                FilterChip(
                  selected = selected,
                  onClick = { onDefaultDownloadSourceChanged(src.id) },
                  label = { Text(src.name) },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = YouTubeRed.copy(alpha = 0.18f),
                      selectedLabelColor = YouTubeRed,
                    ),
                  modifier = Modifier.testTag("sheet_download_source_chip_${src.id}"),
                )
              }
              FilterChip(
                selected = false,
                onClick = { showAddCustomSourceDialog = true },
                label = { Text("+ Custom") },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                  )
                },
                modifier = Modifier.testTag("sheet_add_custom_source_chip"),
              )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
              text = "Default format",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf("mp4", "mkv", "webm", "mp3", "m4a").forEach { fmt ->
                val selected = defaultFormat.equals(fmt, ignoreCase = true)
                FilterChip(
                  selected = selected,
                  onClick = { onDefaultFormatChanged(fmt) },
                  label = { Text(fmt.uppercase()) },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = YouTubeRed.copy(alpha = 0.18f),
                      selectedLabelColor = YouTubeRed,
                    ),
                  modifier = Modifier.testTag("default_format_chip_$fmt"),
                )
              }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = { onOpenFullSettings(SettingsCategory.OVERVIEW) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = YouTubeRed),
                modifier = Modifier.weight(1f).testTag("open_full_settings_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Settings,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Full Settings", color = Color.White, fontWeight = FontWeight.Bold)
              }

              OutlinedButton(
                onClick = { onOpenFullSettings(SettingsCategory.UPDATES) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("open_updates_settings_button"),
              ) {
                Text("Updates")
              }
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      // Storage Space Indicator (Downloaded space vs Device remaining free space)
      StorageUsageCard(
        downloadedBytes = totalDownloadedBytes,
        freeDeviceBytes = freeDeviceBytes,
      )

      // Background Download Queue Manager Section
      if (downloadQueue.isNotEmpty()) {
        Spacer(modifier = Modifier.height(10.dp))
        DownloadQueueManagerSection(
          queue = downloadQueue,
          onCancelTask = onCancelQueuedTask,
          onRetryTask = onRetryQueuedTask,
          onRemoveTask = onRemoveQueuedTask,
          onClearFinished = onClearFinishedQueue,
        )
      }

      Spacer(modifier = Modifier.height(10.dp))

      // Local Search Input Bar for finding specific videos by title
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = { Text("Search downloads") },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        leadingIcon = {
          Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = "Search downloads",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        },
        trailingIcon = {
          if (searchQuery.isNotEmpty()) {
            IconButton(
              onClick = { searchQuery = "" },
              modifier = Modifier.testTag("clear_downloads_search_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Clear search",
              )
            }
          }
        },
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = YouTubeRed,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
          ),
        modifier = Modifier.fillMaxWidth().testTag("downloads_search_input"),
      )

      Spacer(modifier = Modifier.height(10.dp))

      // Sorting Controls Row (Date Added, File Size, Alphabetical + Direction Toggle)
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Sort,
            contentDescription = "Sort by",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
          DownloadSortOption.entries.forEach { option ->
            val selected = sortOption == option
            FilterChip(
              selected = selected,
              onClick = {
                if (sortOption == option) {
                  sortAscending = !sortAscending
                } else {
                  sortOption = option
                  sortAscending = false
                }
              },
              label = { Text(option.label) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = YouTubeRed.copy(alpha = 0.16f),
                  selectedLabelColor = YouTubeRed,
                ),
              modifier = Modifier.testTag("sort_chip_${option.name.lowercase()}"),
            )
          }
        }

        IconButton(
          onClick = { sortAscending = !sortAscending },
          modifier = Modifier.size(36.dp).testTag("sort_direction_button"),
        ) {
          Icon(
            imageVector =
              if (sortAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
            contentDescription = if (sortAscending) "Ascending order" else "Descending order",
            tint = YouTubeRed,
            modifier = Modifier.size(18.dp),
          )
        }
      }

      Spacer(modifier = Modifier.height(8.dp))

      if (savedDownloads.isEmpty()) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
          )
          Spacer(modifier = Modifier.height(10.dp))
          Text(
            text = "No saved downloads yet",
            style = MaterialTheme.typography.titleMedium,
          )
        }
      } else if (sortedDownloads.isEmpty()) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(36.dp),
          )
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = "No matching downloads",
            style = MaterialTheme.typography.titleMedium,
          )
          TextButton(onClick = { searchQuery = "" }) {
            Text(text = "Clear search", color = YouTubeRed)
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxWidth().height(280.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(sortedDownloads, key = { it.uriString }) { item ->
            SavedDownloadRowItem(
              item = item,
              onPlaySavedItem = onPlaySavedItem,
              onOpenInOverlaySavedItem = onOpenInOverlaySavedItem,
              onOpenExternalSavedItem = onOpenExternalSavedItem,
              onDeleteSavedItem = onDeleteSavedItem,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
          }
        }
      }
    }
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
private fun DownloadQueueManagerSection(
  queue: List<QueuedDownloadTask>,
  onCancelTask: (String) -> Unit,
  onRetryTask: (String) -> Unit,
  onRemoveTask: (String) -> Unit,
  onClearFinished: () -> Unit,
) {
  val totalRemainingBytes =
    remember(queue) {
      queue
        .filter {
          it.status == QueueTaskStatus.QUEUED ||
            it.status == QueueTaskStatus.PREPARING ||
            it.status == QueueTaskStatus.DOWNLOADING
        }
        .sumOf { it.remainingBytes }
    }
  val totalLeftText =
    if (totalRemainingBytes > 0L) {
      " • ${formatSavedBytes(totalRemainingBytes)} total left"
    } else {
      ""
    }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
    border = BorderStroke(1.dp, YouTubeRed.copy(alpha = 0.3f)),
    modifier = Modifier.fillMaxWidth().testTag("download_queue_manager_section"),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Download Queue (${queue.size})$totalLeftText",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold,
          color = YouTubeRed,
          modifier = Modifier.weight(1f).testTag("download_queue_total_mb_left"),
        )
        if (
          queue.any {
            it.status == QueueTaskStatus.COMPLETED ||
              it.status == QueueTaskStatus.FAILED ||
              it.status == QueueTaskStatus.CANCELED
          }
        ) {
          TextButton(onClick = onClearFinished) {
            Text("Clear Done", color = YouTubeRed, style = MaterialTheme.typography.labelSmall)
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      queue.take(6).forEach { task ->
        val sizeDetail =
          when (task.status) {
            QueueTaskStatus.DOWNLOADING ->
              formatRemainingDownloadDetail(task.downloadedBytes, task.totalBytes)
            QueueTaskStatus.QUEUED, QueueTaskStatus.PREPARING ->
              if (task.remainingBytes > 0L) {
                "${formatSavedBytes(task.remainingBytes)} left • ${task.status.label}"
              } else {
                task.status.label
              }
            QueueTaskStatus.FAILED -> task.errorReason ?: "Failed"
            else -> task.status.label
          }

        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = task.fileName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = sizeDetail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
              if (
                task.status == QueueTaskStatus.FAILED || task.status == QueueTaskStatus.CANCELED
              ) {
                IconButton(
                  onClick = { onRetryTask(task.id) },
                  modifier = Modifier.size(28.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Retry",
                    tint = YouTubeRed,
                    modifier = Modifier.size(16.dp),
                  )
                }
              }
              IconButton(
                onClick = {
                  if (
                    task.status == QueueTaskStatus.QUEUED ||
                      task.status == QueueTaskStatus.PREPARING ||
                      task.status == QueueTaskStatus.DOWNLOADING
                  ) {
                    onCancelTask(task.id)
                  } else {
                    onRemoveTask(task.id)
                  }
                },
                modifier = Modifier.size(28.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Close,
                  contentDescription = "Cancel or remove",
                  modifier = Modifier.size(16.dp),
                )
              }
            }
          }

          if (
            task.status == QueueTaskStatus.DOWNLOADING ||
              task.status == QueueTaskStatus.PREPARING
          ) {
            Spacer(modifier = Modifier.height(4.dp))
            if (task.progress >= 0f && task.status == QueueTaskStatus.DOWNLOADING) {
              LinearProgressIndicator(
                progress = { task.progress },
                color = YouTubeRed,
                modifier = Modifier.fillMaxWidth().height(3.dp),
              )
            } else {
              LinearProgressIndicator(
                color = YouTubeRed,
                modifier = Modifier.fillMaxWidth().height(3.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StorageUsageCard(
  downloadedBytes: Long,
  freeDeviceBytes: Long,
) {
  val combinedPool = (downloadedBytes + freeDeviceBytes).coerceAtLeast(1L)
  val rawFraction = downloadedBytes.toFloat() / combinedPool.toFloat()
  val displayFraction =
    if (downloadedBytes > 0L) rawFraction.coerceIn(0.02f, 1f) else 0f

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
    modifier = Modifier.fillMaxWidth().testTag("storage_usage_indicator"),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Rounded.Storage,
            contentDescription = null,
            tint = YouTubeRed,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "Downloads: ${formatSavedBytes(downloadedBytes)}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        Text(
          text = "${formatSavedBytes(freeDeviceBytes)} free",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Spacer(modifier = Modifier.height(6.dp))

      LinearProgressIndicator(
        progress = { displayFraction },
        color = YouTubeRed,
        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
        modifier =
          Modifier.fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .testTag("storage_progress_bar"),
      )
    }
  }
}

@Composable
private fun SavedDownloadRowItem(
  item: SavedDownloadItem,
  onPlaySavedItem: (SavedDownloadItem) -> Unit,
  onOpenInOverlaySavedItem: (SavedDownloadItem) -> Unit,
  onOpenExternalSavedItem: (SavedDownloadItem) -> Unit,
  onDeleteSavedItem: (SavedDownloadItem) -> Unit,
) {
  val context = LocalContext.current
  val isAudio =
    item.mimeType.startsWith("audio/") ||
      item.name.endsWith(".m4a", ignoreCase = true) ||
      item.name.endsWith(".mp3", ignoreCase = true)
  val isPlayableMedia =
    item.mimeType.startsWith("video/") ||
      isAudio ||
      item.name.endsWith(".mp4", ignoreCase = true) ||
      item.name.endsWith(".mkv", ignoreCase = true) ||
      item.name.endsWith(".webm", ignoreCase = true)

  var thumbData by remember(item.uriString) {
    mutableStateOf(ThumbnailCache.get(item.uriString))
  }

  LaunchedEffect(item.uriString) {
    if (thumbData == null && isPlayableMedia) {
      thumbData = loadMediaThumbnail(context, item)
    }
  }

  val formattedDate =
    remember(item.modifiedAtMillis) {
      if (item.modifiedAtMillis > 0L) {
        SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(item.modifiedAtMillis))
      } else {
        ""
      }
    }

  Row(
    modifier =
      Modifier.fillMaxWidth()
        .clickable {
          if (isPlayableMedia) onPlaySavedItem(item) else onOpenExternalSavedItem(item)
        }
        .padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    // 16:9 Visual Video/Audio Thumbnail Preview
    Box(
      modifier =
        Modifier.width(96.dp)
          .height(54.dp)
          .clip(RoundedCornerShape(8.dp))
          .background(Color(0xFF1E1E1E))
          .testTag("download_item_thumbnail"),
      contentAlignment = Alignment.Center,
    ) {
      val bitmap = thumbData?.bitmap
      if (bitmap != null && !bitmap.isRecycled) {
        Image(
          bitmap = bitmap.asImageBitmap(),
          contentDescription = item.name,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
        Box(
          modifier =
            Modifier.fillMaxSize()
              .background(Color.Black.copy(alpha = 0.2f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.size(22.dp),
          )
        }
      } else {
        Box(
          modifier =
            Modifier.fillMaxSize()
              .background(
                Brush.linearGradient(
                  colors = listOf(Color(0xFF2B2B2B), Color(0xFF161616))
                )
              ),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = if (isAudio) Icons.Rounded.AudioFile else Icons.Rounded.VideoFile,
            contentDescription = null,
            tint = YouTubeRed,
            modifier = Modifier.size(26.dp),
          )
        }
      }

      // Duration badge overlay on bottom-right of thumbnail
      val durationMs = thumbData?.durationMs ?: 0L
      if (durationMs > 0L) {
        Box(
          modifier =
            Modifier.align(Alignment.BottomEnd)
              .padding(3.dp)
              .clip(RoundedCornerShape(4.dp))
              .background(Color.Black.copy(alpha = 0.8f))
              .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
          Text(
            text = formatDurationBadge(durationMs),
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }

    Spacer(modifier = Modifier.width(12.dp))

    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = item.name,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text =
          if (formattedDate.isNotBlank()) {
            "${formatSavedBytes(item.sizeBytes)} • $formattedDate"
          } else {
            formatSavedBytes(item.sizeBytes)
          },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    if (isPlayableMedia) {
      IconButton(
        onClick = { onPlaySavedItem(item) },
        modifier = Modifier.size(34.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.PlayCircleOutline,
          contentDescription = "Play ${item.name}",
          tint = YouTubeRed,
          modifier = Modifier.size(22.dp),
        )
      }
      IconButton(
        onClick = { onOpenInOverlaySavedItem(item) },
        modifier = Modifier.size(34.dp).testTag("download_item_overlay_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.PictureInPictureAlt,
          contentDescription = "Open ${item.name} in floating overlay",
          tint = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(19.dp),
        )
      }
    }
    IconButton(
      onClick = { onOpenExternalSavedItem(item) },
      modifier = Modifier.size(34.dp),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
        contentDescription = "Open ${item.name}",
        modifier = Modifier.size(19.dp),
      )
    }
    IconButton(
      onClick = { onDeleteSavedItem(item) },
      modifier = Modifier.size(34.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.DeleteOutline,
        contentDescription = "Delete ${item.name}",
        modifier = Modifier.size(19.dp),
      )
    }
  }
}

private fun formatDurationBadge(durationMs: Long): String {
  val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
  val hours = totalSec / 3600L
  val mins = (totalSec % 3600L) / 60L
  val secs = totalSec % 60L
  return if (hours > 0L) {
    String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
  } else {
    String.format(Locale.US, "%d:%02d", mins, secs)
  }
}

private fun formatSavedBytes(bytes: Long): String {
  if (bytes < 1024L) return "$bytes B"
  val kb = bytes / 1024.0
  if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
  val mb = kb / 1024.0
  if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
  val gb = mb / 1024.0
  return String.format(Locale.US, "%.2f GB", gb)
}
