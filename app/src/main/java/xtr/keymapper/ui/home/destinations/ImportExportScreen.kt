package xtr.keymapper.ui.home.destinations

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.launch
import xtr.keymapper.R
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.ui.home.KeymapperTheme
import xtr.keymapper.ui.navigation.ServiceStatusPill

private const val TAG = "ImportExportScreen"
private const val MIME_ZIP = "application/zip"

internal data class ImportExportProfileItem(
    val name: String,
    val packageName: String,
    val keyCount: Int,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImportExportScreen(
    profiles: List<ImportExportProfileItem>,
    isServiceActive: Boolean = false,
    onExportProfiles: (List<String>) -> ByteArray? = { null },
    onImportZip: (Uri) -> Int = { 0 },
    onWriteZip: (Uri, ByteArray) -> Boolean = { _, _ -> false },
    onProfilesChanged: () -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null,
    onServiceStatusClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var selectedProfileNames by rememberSaveable { mutableStateOf(ArrayList<String>()) }
    var pendingExportBytes by remember { mutableStateOf<ByteArray?>(null) }

    val availableNames = remember(profiles) { profiles.map { it.name }.toSet() }
    val activeSelectedNames = selectedProfileNames.filter { it in availableNames }

    val defaultBackupName = stringResource(R.string.default_backup_name)
    val backupSavedMessage = stringResource(R.string.msg_backup_saved)
    val saveFailedMessage = stringResource(R.string.error_save_failed)
    val exportFailedMessage = stringResource(R.string.error_export_failed)
    val profilesImportedMessage = stringResource(R.string.msg_profiles_imported)
    val allProfilesExistMessage = stringResource(R.string.msg_all_profiles_exist)
    val importFailedMessage = stringResource(R.string.error_import_failed)
    val retryLabel = stringResource(R.string.action_retry)

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(MIME_ZIP),
    ) { uri ->
        val bytes = pendingExportBytes
        if (uri != null && bytes != null) {
            val saved = onWriteZip(uri, bytes)
            if (saved) {
                pendingExportBytes = null
                scope.launch {
                    snackbarHostState.showSnackbar(
                        message = backupSavedMessage,
                        duration = SnackbarDuration.Short,
                    )
                }
            } else {
                scope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = saveFailedMessage,
                        actionLabel = retryLabel,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        val retried = onWriteZip(uri, bytes)
                        if (retried) {
                            pendingExportBytes = null
                            snackbarHostState.showSnackbar(
                                message = backupSavedMessage,
                                duration = SnackbarDuration.Short,
                            )
                        }
                    }
                }
            }
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val importedCount = onImportZip(uri)
            onProfilesChanged()
            when {
                importedCount > 0 -> {
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            message = profilesImportedMessage,
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
                importedCount < 0 -> {
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            message = importFailedMessage,
                            duration = SnackbarDuration.Long,
                        )
                    }
                }
                else -> {
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            message = allProfilesExistMessage,
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
            }
        }
    }

    val startExport: () -> Unit = {
        val toExport = activeSelectedNames
        if (toExport.isNotEmpty()) {
            val bytes = onExportProfiles(toExport)
            if (bytes != null) {
                pendingExportBytes = bytes
                createDocumentLauncher.launch(defaultBackupName)
            } else {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        message = exportFailedMessage,
                        duration = SnackbarDuration.Long,
                    )
                }
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = KeymapperTheme.Background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.nav_import_export),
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
                item(key = "import_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    tint = KeymapperTheme.Accent,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.import_profiles),
                                    color = KeymapperTheme.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.import_previously_exported_profiles_from_storage),
                                color = KeymapperTheme.TextPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.import_export_import_hint),
                                color = KeymapperTheme.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = { openDocumentLauncher.launch(arrayOf(MIME_ZIP)) },
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = stringResource(R.string.import_button))
                            }
                        }
                    }
                }

                item(key = "export_header") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Upload,
                                        contentDescription = null,
                                        tint = KeymapperTheme.Accent,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = stringResource(R.string.export_profiles),
                                        color = KeymapperTheme.TextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.import_export_selected_count,
                                        activeSelectedNames.size,
                                    ),
                                    color = if (activeSelectedNames.isNotEmpty()) {
                                        KeymapperTheme.Accent
                                    } else {
                                        KeymapperTheme.TextSecondary
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.export_profiles_to_disk_for_restoring_later_or_sharing),
                                color = KeymapperTheme.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(
                                    onClick = startExport,
                                    enabled = activeSelectedNames.isNotEmpty(),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = KeymapperTheme.Accent,
                                        contentColor = Color.White,
                                        disabledContainerColor = KeymapperTheme.Card,
                                        disabledContentColor = KeymapperTheme.TextSecondary,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Upload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = stringResource(R.string.export_selected))
                                }
                                TextButton(
                                    onClick = {
                                        selectedProfileNames = ArrayList(profiles.map { it.name })
                                    },
                                    enabled = profiles.isNotEmpty(),
                                ) {
                                    Text(
                                        text = stringResource(R.string.select_all),
                                        color = if (profiles.isNotEmpty()) {
                                            KeymapperTheme.TextPrimary
                                        } else {
                                            KeymapperTheme.TextSecondary
                                        },
                                    )
                                }
                                TextButton(
                                    onClick = { selectedProfileNames = ArrayList() },
                                    enabled = activeSelectedNames.isNotEmpty(),
                                ) {
                                    Text(
                                        text = stringResource(R.string.import_export_clear_selection),
                                        color = if (activeSelectedNames.isNotEmpty()) {
                                            KeymapperTheme.TextPrimary
                                        } else {
                                            KeymapperTheme.TextSecondary
                                        },
                                    )
                                }
                            }
                            if (profiles.isNotEmpty() && activeSelectedNames.isEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.import_export_select_profiles_hint),
                                    color = KeymapperTheme.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }

                if (profiles.isEmpty()) {
                    item(key = "empty_profiles") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
                        ) {
                            Text(
                                text = stringResource(R.string.import_export_empty_profiles),
                                color = KeymapperTheme.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    }
                } else {
                    items(
                        items = profiles,
                        key = { it.name },
                    ) { profile ->
                        val isSelected = profile.name in activeSelectedNames
                        val toggleSelection: () -> Unit = {
                            val updated = ArrayList(activeSelectedNames)
                            if (isSelected) {
                                updated.remove(profile.name)
                            } else {
                                updated.add(profile.name)
                            }
                            selectedProfileNames = updated
                        }
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = toggleSelection),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) {
                                    KeymapperTheme.Card
                                } else {
                                    KeymapperTheme.Surface
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { toggleSelection() },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = KeymapperTheme.Accent,
                                        uncheckedColor = KeymapperTheme.TextSecondary,
                                        checkmarkColor = Color.White,
                                    ),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = profile.name,
                                        color = KeymapperTheme.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (profile.packageName.isNotBlank()) {
                                        Text(
                                            text = profile.packageName,
                                            color = KeymapperTheme.TextSecondary,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = stringResource(
                                            R.string.profile_keys_mapped,
                                            profile.keyCount,
                                        ),
                                        color = KeymapperTheme.TextSecondary,
                                        style = MaterialTheme.typography.labelSmall,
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

internal fun buildProfilesZipBytes(context: Context, profileNames: List<String>): ByteArray? {
    if (profileNames.isEmpty()) return null
    val keymapProfiles = KeymapProfiles(context)
    return try {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            profileNames.forEach { profileName ->
                val zipEntry = ZipEntry(profileName)
                zos.putNextEntry(zipEntry)
                keymapProfiles.sharedPref.getStringSet(profileName, emptySet())?.forEach { line ->
                    zos.write(line.toByteArray())
                    zos.write("\n".toByteArray())
                }
                zos.closeEntry()
            }
        }
        baos.toByteArray()
    } catch (e: IOException) {
        Log.e(TAG, "Export process failed", e)
        null
    }
}

internal fun writeZipBytesToUri(context: Context, uri: Uri, bytes: ByteArray): Boolean = try {
    val outputStream = context.contentResolver.openOutputStream(uri) ?: return false
    outputStream.use { os ->
        os.write(bytes)
    }
    true
} catch (e: IOException) {
    Log.e(TAG, "Failed to write bytes to URI", e)
    false
}

internal fun importProfilesFromZipUri(context: Context, dataUri: Uri): Int {
    val stagedProfiles = linkedMapOf<String, Set<String>>()
    return try {
        val profilesManager = KeymapProfiles(context)
        context.contentResolver.openInputStream(dataUri)?.use { inputStream ->
            ZipInputStream(inputStream).use { zis ->
                var zipEntry: ZipEntry? = zis.nextEntry

                while (zipEntry != null) {
                    val profileName = zipEntry.name
                    // Never overwrite an existing local profile with an imported one
                    if (profilesManager.sharedPref.contains(profileName) ||
                        stagedProfiles.containsKey(profileName)
                    ) {
                        zis.closeEntry()
                        zipEntry = zis.nextEntry
                        continue
                    }
                    val stringSet = mutableSetOf<String>()
                    // Reader must not close the underlying zip stream
                    val reader = BufferedReader(InputStreamReader(zis))

                    var line: String? = reader.readLine()
                    while (line != null) {
                        stringSet.add(line)
                        line = reader.readLine()
                    }

                    stagedProfiles[profileName] = stringSet

                    zis.closeEntry()
                    zipEntry = zis.nextEntry
                }
            }
        }
        if (stagedProfiles.isNotEmpty()) {
            profilesManager.sharedPref.edit {
                stagedProfiles.forEach { (profileName, stringSet) ->
                    putStringSet(profileName, stringSet)
                }
            }
        }
        stagedProfiles.size
    } catch (e: IOException) {
        Log.e(TAG, "Import failed from URI", e)
        -1
    }
}
