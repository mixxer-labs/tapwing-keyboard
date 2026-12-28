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

@Composable
internal fun FullBackupExportDialog(
    exportPassphrase: String,
    exportPassphraseConfirm: String,
    onExportPassphraseChange: (String) -> Unit,
    onExportPassphraseConfirmChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onLaunchExport: (String) -> Unit
) {
    val trimmedPass = exportPassphrase.trim()
    val canExport = trimmedPass.length >= FullBackupArchiveCodec.MIN_PASSPHRASE_LENGTH &&
        exportPassphrase == exportPassphraseConfirm
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.privacy_full_backup_export_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.privacy_full_backup_export_dialog_body))
                AppleInlineField(
                    value = exportPassphrase,
                    onValueChange = { onExportPassphraseChange(it) },
                    placeholder = stringResource(R.string.privacy_full_backup_passphrase_label),
                    isPassword = true
                )
                AppleInlineField(
                    value = exportPassphraseConfirm,
                    onValueChange = { onExportPassphraseConfirmChange(it) },
                    placeholder = stringResource(R.string.privacy_full_backup_passphrase_confirm_label),
                    isPassword = true
                )
                if (exportPassphrase.isNotEmpty() && trimmedPass.length < FullBackupArchiveCodec.MIN_PASSPHRASE_LENGTH) {
                    Text(
                        text = stringResource(R.string.privacy_full_backup_passphrase_too_short),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (exportPassphraseConfirm.isNotEmpty() && exportPassphrase != exportPassphraseConfirm) {
                    Text(
                        text = stringResource(R.string.privacy_full_backup_passphrase_mismatch),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canExport,
                onClick = { onLaunchExport(trimmedPass) }
            ) { Text(stringResource(R.string.privacy_full_backup_export_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = {
                onDismiss()
            }) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}

@Composable
internal fun FullBackupImportPassphraseDialog(
    passphrase: String,
    onPassphraseChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.privacy_full_backup_passphrase_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.privacy_full_backup_passphrase_body))
                AppleInlineField(
                    value = passphrase,
                    onValueChange = { onPassphraseChange(it) },
                    placeholder = stringResource(R.string.privacy_full_backup_passphrase_label),
                    isPassword = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(passphrase) }) { Text(stringResource(R.string.btn_done)) }
        },
        dismissButton = {
            TextButton(onClick = {
                onDismiss()
            }) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}

@Composable
internal fun WipeAllDataConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.privacy_wipe_confirm_title)) },
        text = { Text(stringResource(R.string.privacy_wipe_confirm_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.cd_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}
