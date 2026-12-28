// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.settings

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.CloudTransparencyLog
import com.tapwing.keyboard.data.LocalDataWiper
import com.tapwing.keyboard.data.PassphraseStrength
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.clipboard.ClipboardStore
import com.tapwing.keyboard.data.BackupFileTooLargeException
import com.tapwing.keyboard.data.FullBackupArchiveCodec
import com.tapwing.keyboard.data.FullBackupPinnedClip
import com.tapwing.keyboard.data.FullBackupRestoreCoordinator
import com.tapwing.keyboard.data.FullBackupSnippet
import com.tapwing.keyboard.data.ProfileEncryptionCodec
import com.tapwing.keyboard.data.SettingsBackupCodec
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.util.runCatchingCancellable
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

internal const val ONLINE_PRIVACY_URL = "https://tapwing.pages.dev/privacy"

@Composable
internal fun PrivacySettingsScreen(
    prefs: TapwingPrefs,
    secureKeyStorage: SecureKeyStorage,
    dictionaryStore: AdaptiveDictionaryStore? = null,
    statsStore: TypingStatsStore? = null,
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit,
    onOpenDictionary: () -> Unit,
    onOpenLicenses: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var wipeStatus by remember { mutableStateOf<String?>(null) }
    var showWipeConfirmDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val snapshotPrefs = prefs
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = SettingsBackupCodec.exportToJson(snapshotPrefs).toByteArray(Charsets.UTF_8)
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(payload)
                        } ?: return@runCatching false
                        true
                    }.getOrDefault(false)
                }
                backupStatus = if (ok) {
                    resources.getString(R.string.privacy_export_ok)
                } else {
                    resources.getString(R.string.privacy_export_failed)
                }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val basePrefs = prefs
            scope.launch {
                val readResult = withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            FullBackupArchiveCodec.readUtf8Bounded(
                                stream,
                                FullBackupArchiveCodec.MAX_SETTINGS_BACKUP_BYTES
                            ).getOrThrow()
                        } ?: error("Unreadable backup file")
                    }
                }
                val tooLarge = readResult.exceptionOrNull() is BackupFileTooLargeException
                val raw = readResult.getOrNull()
                val restored = if (!raw.isNullOrBlank()) {
                    runCatchingCancellable { SettingsBackupCodec.importFromJson(raw, basePrefs) }.getOrNull()
                } else {
                    null
                }
                if (restored != null) {
                    onUpdatePrefs { restored }
                    backupStatus = resources.getString(R.string.privacy_restore_ok)
                } else if (tooLarge) {
                    backupStatus = resources.getString(R.string.privacy_backup_too_large)
                } else {
                    backupStatus = resources.getString(R.string.privacy_restore_invalid)
                }
            }
        }
    }
    var pendingEncryptedBackup by remember { mutableStateOf<String?>(null) }
    var fullBackupPassphrase by remember { mutableStateOf("") }
    var showFullExportDialog by remember { mutableStateOf(false) }
    var exportPassphrase by remember { mutableStateOf("") }
    var exportPassphraseConfirm by remember { mutableStateOf("") }
    var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }

    fun applyFullBackup(raw: String, passphrase: String?) {
        val basePrefs = prefs
        val store = dictionaryStore
        scope.launch {
            val restoreResult = withContext(Dispatchers.IO) {
                val dictAdapter = store?.let { s ->
                    object : FullBackupRestoreCoordinator.DictionaryRestoreAdapter {
                        override fun exportFullSnapshotJson(): String = s.exportFullSnapshotJson()
                        override fun replaceFromFullSnapshotJson(rawJson: String): Boolean =
                            s.replaceFromFullSnapshotJson(rawJson)
                        override fun restoreFromExportJson(rawJson: String): Boolean =
                            s.restoreFromExportJson(rawJson)
                        override fun addOrUpdateSnippet(snippet: FullBackupSnippet): Boolean =
                            runCatching {
                                s.addOrUpdateSnippet(snippet.trigger, snippet.title, snippet.body, existingId = snippet.id)
                            }.isSuccess
                    }
                }
                val clipStore = ClipboardStore.createForContext(context)
                val clipAdapter = object : FullBackupRestoreCoordinator.ClipboardRestoreAdapter {
                    override fun snapshotClips(): List<ClipboardClip> = clipStore.snapshotAllClips()
                    override fun replaceSnapshot(clips: List<ClipboardClip>): Boolean = clipStore.replaceSnapshot(clips)
                    override fun addPinnedClip(text: String): Boolean =
                        clipStore.addManualClip(text, pinned = true) != null
                }
                FullBackupRestoreCoordinator.restore(
                    raw = raw,
                    passphrase = passphrase,
                    basePrefs = basePrefs,
                    dictionaryAdapter = dictAdapter,
                    clipboardAdapter = clipAdapter,
                    applyPrefs = { next ->
                        onUpdatePrefs { next }
                        true
                    }
                )
            }
            fullBackupPassphrase = ""
            backupStatus = when (restoreResult) {
                is FullBackupRestoreCoordinator.Result.Success -> {
                    if (restoreResult.wasLegacyUnencrypted) {
                        resources.getString(R.string.privacy_full_backup_restored_legacy)
                    } else {
                        resources.getString(R.string.privacy_full_backup_restored)
                    }
                }
                is FullBackupRestoreCoordinator.Result.Failed -> {
                    if (restoreResult.stage == FullBackupRestoreCoordinator.RestoreStage.ARCHIVE ||
                        restoreResult.stage == FullBackupRestoreCoordinator.RestoreStage.SETTINGS_VALIDATION ||
                        restoreResult.stage == FullBackupRestoreCoordinator.RestoreStage.DICTIONARY_VALIDATION
                    ) {
                        resources.getString(R.string.privacy_restore_invalid)
                    } else {
                        resources.getString(R.string.privacy_full_backup_restore_rolled_back, restoreResult.stage.name)
                    }
                }
                is FullBackupRestoreCoordinator.Result.PartialFailure -> {
                    resources.getString(R.string.privacy_full_backup_restore_partial, restoreResult.failedStage.name)
                }
            }
        }
    }

    val fullExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val passphrase = pendingExportPassphrase
        pendingExportPassphrase = null
        if (uri != null && !passphrase.isNullOrBlank()) {
            val snapshotPrefs = prefs
            val store = dictionaryStore
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        val pinned = ClipboardStore.createForContext(context).items.value
                            .filter { it.pinned && !it.isImage }
                            .map { FullBackupPinnedClip(it.text, it.timestampMs) }
                        val result = FullBackupArchiveCodec.exportArchive(
                            prefs = snapshotPrefs,
                            dictionaryJson = store?.exportJson(),
                            snippets = store?.listSnippets().orEmpty().map {
                                FullBackupSnippet(it.id, it.trigger, it.title, it.body)
                            },
                            pinnedClips = pinned,
                            passphrase = passphrase,
                            requireEncryption = true
                        ).getOrThrow()
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(result.toByteArray(Charsets.UTF_8))
                        } ?: return@runCatchingCancellable false
                        true
                    }.getOrDefault(false)
                }
                backupStatus = if (ok) {
                    resources.getString(R.string.privacy_full_backup_ok)
                } else {
                    resources.getString(R.string.privacy_export_failed)
                }
            }
        }
    }
    val fullImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val readResult = withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            FullBackupArchiveCodec.readUtf8Bounded(
                                stream,
                                FullBackupArchiveCodec.MAX_FULL_BACKUP_BYTES
                            ).getOrThrow()
                        } ?: error("Unreadable backup file")
                    }
                }
                val raw = readResult.getOrNull()
                if (readResult.exceptionOrNull() is BackupFileTooLargeException) {
                    backupStatus = resources.getString(R.string.privacy_backup_too_large)
                } else if (raw.isNullOrBlank()) {
                    backupStatus = resources.getString(R.string.privacy_restore_invalid)
                } else if (ProfileEncryptionCodec.isEncryptedProfile(raw)) {
                    pendingEncryptedBackup = raw
                    fullBackupPassphrase = ""
                } else {
                    applyFullBackup(raw, null)
                }
            }
        }
    }

    if (showFullExportDialog) {
        FullBackupExportDialog(
            exportPassphrase = exportPassphrase,
            exportPassphraseConfirm = exportPassphraseConfirm,
            onExportPassphraseChange = { exportPassphrase = it },
            onExportPassphraseConfirmChange = { exportPassphraseConfirm = it },
            onDismiss = {
                showFullExportDialog = false
                exportPassphrase = ""
                exportPassphraseConfirm = ""
            },
            onLaunchExport = { trimmedPass ->
                pendingExportPassphrase = trimmedPass
                showFullExportDialog = false
                exportPassphrase = ""
                exportPassphraseConfirm = ""
                fullExportLauncher.launch("tapwing-full-backup.json")
            }
        )
    }

    if (pendingEncryptedBackup != null) {
        FullBackupImportPassphraseDialog(
            passphrase = fullBackupPassphrase,
            onPassphraseChange = { fullBackupPassphrase = it },
            onDismiss = {
                pendingEncryptedBackup = null
                fullBackupPassphrase = ""
            },
            onConfirm = { pass ->
                val raw = pendingEncryptedBackup
                pendingEncryptedBackup = null
                fullBackupPassphrase = ""
                if (raw != null) applyFullBackup(raw, pass)
            }
        )
    }

    val consentedList = prefs.consentedCloudProviders
        .mapNotNull { runCatching { AiProviderType.valueOf(it) }.getOrNull() }
        .filter { CloudProviderPolicy.isCloudProvider(it) }

    var escrowPassphrase by remember { mutableStateOf("") }
    var escrowConfigured by remember(secureKeyStorage) {
        mutableStateOf(secureKeyStorage.isBackupEscrowConfigured())
    }
    var escrowStatus by remember { mutableStateOf<String?>(null) }
    var showCloudLog by remember { mutableStateOf(false) }
    var logEntries by remember {
        mutableStateOf(CloudTransparencyLog.instanceOrNull()?.entries().orEmpty())
    }

    if (showWipeConfirmDialog) {
        WipeAllDataConfirmDialog(
            onDismiss = { showWipeConfirmDialog = false },
            onConfirm = {
                showWipeConfirmDialog = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        LocalDataWiper.wipeAllLocalData(
                            context = context,
                            dictionaryStore = dictionaryStore,
                            statsStore = statsStore,
                            secureKeyStorage = secureKeyStorage,
                            onUpdatePrefs = onUpdatePrefs
                        )
                    }
                    escrowConfigured = secureKeyStorage.isBackupEscrowConfigured()
                    logEntries = CloudTransparencyLog.instanceOrNull()?.entries().orEmpty()
                    wipeStatus = resources.getString(R.string.privacy_wipe_done)
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Column {
                AppleSectionHeader(stringResource(R.string.privacy_protection_header))
                AppleGroupedSurface {
                    MinimalToggleRow(
                        title = stringResource(R.string.privacy_incognito_toggle),
                        checked = prefs.incognitoMode
                    ) { v -> onUpdatePrefs { it.copy(incognitoMode = v) } }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalToggleRow(
                        title = stringResource(R.string.privacy_learning_toggle),
                        checked = prefs.learningEnabled
                    ) { v -> onUpdatePrefs { it.copy(learningEnabled = v) } }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalToggleRow(
                        title = stringResource(R.string.privacy_per_app_learning_toggle),
                        checked = prefs.perAppLearningEnabled
                    ) { v -> onUpdatePrefs { it.copy(perAppLearningEnabled = v) } }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalToggleRow(
                        title = stringResource(R.string.privacy_clipboard_toggle),
                        checked = prefs.clipboardEnabled
                    ) { v -> onUpdatePrefs { it.copy(clipboardEnabled = v) } }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalNavRow(
                        icon = Icons.Rounded.Book,
                        badgeColor = MaterialTheme.colorScheme.tertiary,
                        title = stringResource(R.string.privacy_learning_nav),
                        value = stringResource(if (prefs.learningEnabled) R.string.privacy_status_on else R.string.basics_off),
                        onClick = onOpenDictionary
                    )
                }
                AppleSectionFooter(stringResource(R.string.privacy_protection_footer))
            }
        }

        item {
            Column {
                AppleSectionHeader(stringResource(R.string.privacy_backup_header))
                AppleGroupedSurface {
                    MinimalActionRow(
                        title = stringResource(R.string.privacy_export_json),
                        textColor = MaterialTheme.colorScheme.primary
                    ) {
                        exportLauncher.launch("tapwing-settings-backup.json")
                    }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalActionRow(
                        title = stringResource(R.string.privacy_import_json),
                        textColor = MaterialTheme.colorScheme.primary
                    ) {
                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalActionRow(
                        title = stringResource(R.string.privacy_full_backup_export),
                        textColor = MaterialTheme.colorScheme.primary
                    ) {
                        exportPassphrase = ""
                        exportPassphraseConfirm = ""
                        showFullExportDialog = true
                    }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalActionRow(
                        title = stringResource(R.string.privacy_full_backup_import),
                        textColor = MaterialTheme.colorScheme.primary
                    ) {
                        fullImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalToggleRow(
                        title = stringResource(R.string.backup_settings_only_toggle),
                        checked = prefs.backupSettingsOnly
                    ) { v -> onUpdatePrefs { it.copy(backupSettingsOnly = v) } }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalActionRow(
                        title = stringResource(R.string.backup_open_android_settings),
                        textColor = MaterialTheme.colorScheme.primary
                    ) {
                        val started = runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_PRIVACY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                            true
                        }.getOrDefault(false)
                        if (!started) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    }
                }
                AppleSectionFooter(backupStatus ?: stringResource(R.string.privacy_backup_footer))
            }
        }

        item {
            Column {
                AppleSectionHeader(stringResource(R.string.backup_escrow_header))
                AppleGroupedSurface {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.backup_escrow_hint),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AppleInlineField(
                            value = escrowPassphrase,
                            onValueChange = { escrowPassphrase = it },
                            placeholder = stringResource(R.string.backup_escrow_pass_label),
                            isPassword = true
                        )
                        if (escrowPassphrase.isNotEmpty()) {
                            val strength = SecureKeyStorage.evaluatePassphraseStrength(escrowPassphrase)
                            val strengthRes = when (strength) {
                                PassphraseStrength.TOO_SHORT -> R.string.backup_escrow_strength_too_short
                                PassphraseStrength.WEAK -> R.string.backup_escrow_strength_weak
                                PassphraseStrength.FAIR -> R.string.backup_escrow_strength_fair
                                PassphraseStrength.STRONG -> R.string.backup_escrow_strength_strong
                            }
                            val strengthColor = if (
                                strength == PassphraseStrength.TOO_SHORT || strength == PassphraseStrength.WEAK
                            ) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                            Text(
                                text = stringResource(strengthRes),
                                fontSize = 12.sp,
                                color = strengthColor
                            )
                        }
                        TextButton(
                            onClick = {
                                val pass = escrowPassphrase
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching { secureKeyStorage.setBackupPassphrase(pass) }
                                            .getOrDefault(false)
                                    }
                                    escrowConfigured = secureKeyStorage.isBackupEscrowConfigured()
                                    escrowStatus = resources.getString(
                                        when {
                                            !ok && pass.trim().length < SecureKeyStorage.MIN_BACKUP_PASSPHRASE_LENGTH ->
                                                R.string.backup_escrow_too_short
                                            ok -> R.string.backup_escrow_set_ok
                                            else -> R.string.backup_escrow_failed
                                        }
                                    )
                                    if (ok) escrowPassphrase = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.backup_escrow_set_btn))
                        }
                        if (escrowConfigured) {
                            TextButton(
                                onClick = {
                                    secureKeyStorage.clearBackupEscrow()
                                    escrowConfigured = false
                                    escrowStatus = resources.getString(R.string.backup_escrow_cleared)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(R.string.backup_escrow_clear_btn),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                AppleSectionFooter(
                    escrowStatus ?: stringResource(
                        if (escrowConfigured) R.string.backup_escrow_active else R.string.backup_escrow_inactive
                    )
                )
            }
        }

        privacyFooterSections(
            consentedList = consentedList,
            showCloudLog = showCloudLog,
            logEntries = logEntries,
            wipeStatus = wipeStatus,
            onToggleCloudLog = {
                logEntries = CloudTransparencyLog.instanceOrNull()?.entries().orEmpty()
                showCloudLog = !showCloudLog
            },
            onClearCloudLog = {
                CloudTransparencyLog.instanceOrNull()?.clear()
                logEntries = emptyList()
            },
            onRequestWipe = { showWipeConfirmDialog = true },
            onOpenPrivacyOnline = { context.openSettingsLink(ONLINE_PRIVACY_URL) },
            onOpenLicenses = onOpenLicenses,
            onUpdatePrefs = onUpdatePrefs
        )
    }
}
