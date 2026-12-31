package xtr.keymapper.ui.home.destinations

import android.os.Build
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import xtr.keymapper.R
import xtr.keymapper.log.FileSystemLogStore
import xtr.keymapper.log.LogFileInfo
import xtr.keymapper.log.XtLogger
import xtr.keymapper.ui.home.KeymapperTheme
import xtr.keymapper.ui.navigation.ServiceStatusPill

internal enum class LogSinkStatus {
    ACTIVE,
    ACCESS_NEEDED,
    UNSUPPORTED,
    UNAVAILABLE,
}

internal data class LogsUiState(
    val sinkStatus: LogSinkStatus = LogSinkStatus.UNAVAILABLE,
    val directoryPath: String = "",
    val files: List<LogFileInfo> = emptyList(),
    val selectedFileName: String? = null,
    val previewLines: List<String> = emptyList(),
)

internal fun loadLogsUiState(): LogsUiState {
    val directory = runCatching { XtLogger.canonicalDirectory() }.getOrNull()
    val directoryPath = directory?.absolutePath.orEmpty()
    val isAndroid11OrLater = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    val hasAllFilesAccess = isAndroid11OrLater &&
        runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    val isSinkAvailable = runCatching { XtLogger.isFileSinkAvailable }.getOrDefault(false)

    val sinkStatus = when {
        !isAndroid11OrLater -> LogSinkStatus.UNSUPPORTED
        !hasAllFilesAccess -> LogSinkStatus.ACCESS_NEEDED
        isSinkAvailable -> LogSinkStatus.ACTIVE
        else -> LogSinkStatus.UNAVAILABLE
    }

    val files = if (directory != null && hasAllFilesAccess) {
        runCatching { FileSystemLogStore(directory).listFiles().sortedByDescending { it.name } }
            .getOrDefault(emptyList())
    } else {
        emptyList()
    }

    return LogsUiState(
        sinkStatus = sinkStatus,
        directoryPath = directoryPath,
        files = files,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogsScreen(
    state: LogsUiState,
    isServiceActive: Boolean = false,
    onGrantAccess: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onSelectFile: (LogFileInfo) -> Unit = {},
    onDismissPreview: () -> Unit = {},
    onCopyText: (String) -> Unit = {},
    onShareText: (String, String) -> Unit = { _, _ -> },
    onOpenDrawer: (() -> Unit)? = null,
    onServiceStatusClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val listState = rememberLazyListState()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = KeymapperTheme.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.nav_logs),
                        color = KeymapperTheme.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    if (onOpenDrawer != null) {
                        xtr.keymapper.ui.navigation.XtTooltip(text = stringResource(R.string.nav_open_menu)) {
                            IconButton(onClick = onOpenDrawer) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = stringResource(R.string.nav_open_menu),
                                    tint = KeymapperTheme.TextPrimary,
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.logs_refresh),
                            tint = KeymapperTheme.TextPrimary,
                        )
                    }
                    if (onOpenDrawer != null) {
                        ServiceStatusPill(
                            isServiceActive = isServiceActive,
                            onClick = onServiceStatusClick,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = KeymapperTheme.Background,
                    scrolledContainerColor = KeymapperTheme.Surface,
                    titleContentColor = KeymapperTheme.TextPrimary,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "status_banner") {
                    LogStatusBannerCard(
                        sinkStatus = state.sinkStatus,
                        directoryPath = state.directoryPath,
                        onGrantAccess = onGrantAccess,
                    )
                }

                item(key = "files_header") {
                    Text(
                        text = stringResource(R.string.logs_recent_files),
                        color = KeymapperTheme.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                if (state.files.isEmpty()) {
                    item(key = "empty") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
                        ) {
                            Text(
                                text = stringResource(R.string.logs_empty),
                                color = KeymapperTheme.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    }
                } else {
                    items(
                        items = state.files,
                        key = { it.name },
                    ) { file ->
                        val payload = if (state.selectedFileName == file.name && state.previewLines.isNotEmpty()) {
                            state.previewLines.joinToString("\n")
                        } else {
                            file.name
                        }
                        LogFileRowCard(
                            file = file,
                            onClick = { onSelectFile(file) },
                            onCopy = { onCopyText(payload) },
                            onShare = { onShareText(file.name, payload) },
                        )
                    }
                }
            }
        }
    }

    val selectedName = state.selectedFileName
    if (selectedName != null) {
        val previewText = state.previewLines.joinToString("\n")
        LogPreviewDialog(
            fileName = selectedName,
            previewText = previewText,
            onCopy = { onCopyText(previewText) },
            onShare = { onShareText(selectedName, previewText) },
            onDismiss = onDismissPreview,
        )
    }
}

@Composable
private fun LogStatusBannerCard(
    sinkStatus: LogSinkStatus,
    directoryPath: String,
    onGrantAccess: () -> Unit,
) {
    val (badgeLabelRes, messageRes, badgeColor) = when (sinkStatus) {
        LogSinkStatus.ACTIVE -> Triple(
            R.string.logs_status_active_label,
            R.string.logs_active,
            KeymapperTheme.Success,
        )
        LogSinkStatus.ACCESS_NEEDED -> Triple(
            R.string.logs_status_access_needed_label,
            R.string.logs_access_needed,
            KeymapperTheme.Warning,
        )
        LogSinkStatus.UNSUPPORTED -> Triple(
            R.string.logs_status_unsupported_label,
            R.string.logs_unsupported,
            KeymapperTheme.TextSecondary,
        )
        LogSinkStatus.UNAVAILABLE -> Triple(
            R.string.logs_status_unavailable_label,
            R.string.logs_unavailable,
            KeymapperTheme.Error,
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            LogStatusBadge(
                label = stringResource(badgeLabelRes),
                color = badgeColor,
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(messageRes),
                color = KeymapperTheme.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
            )

            if (directoryPath.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.logs_directory_label),
                    color = KeymapperTheme.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = KeymapperTheme.SurfaceElevated,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = directoryPath,
                        color = KeymapperTheme.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            if (sinkStatus == LogSinkStatus.ACCESS_NEEDED) {
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onGrantAccess,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = KeymapperTheme.Accent,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.logs_grant_access),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun LogStatusBadge(
    label: String,
    color: Color,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.16f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color, CircleShape),
            )
            Text(
                text = label,
                color = color,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun LogFileRowCard(
    file: LogFileInfo,
    onClick: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Description,
                contentDescription = null,
                tint = KeymapperTheme.Accent,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    color = KeymapperTheme.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = formatLogFileSize(file.sizeBytes),
                    color = KeymapperTheme.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = stringResource(R.string.logs_copy),
                    tint = KeymapperTheme.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = stringResource(R.string.share),
                    tint = KeymapperTheme.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun LogPreviewDialog(
    fileName: String,
    previewText: String,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = KeymapperTheme.Surface,
        titleContentColor = KeymapperTheme.TextPrimary,
        textContentColor = KeymapperTheme.TextPrimary,
        title = {
            Column {
                Text(
                    text = stringResource(R.string.logs_preview_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = fileName,
                    color = KeymapperTheme.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = KeymapperTheme.Background,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 380.dp),
            ) {
                Box(
                    modifier = Modifier
                        .verticalScroll(verticalScroll)
                        .horizontalScroll(horizontalScroll)
                        .padding(12.dp),
                ) {
                    Text(
                        text = previewText,
                        color = KeymapperTheme.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCopy) {
                    Text(
                        text = stringResource(R.string.logs_copy),
                        color = KeymapperTheme.TextPrimary,
                    )
                }
                TextButton(onClick = onShare) {
                    Text(
                        text = stringResource(R.string.share),
                        color = KeymapperTheme.TextPrimary,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.logs_close),
                        color = KeymapperTheme.Accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
    )
}

private fun formatLogFileSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
}
