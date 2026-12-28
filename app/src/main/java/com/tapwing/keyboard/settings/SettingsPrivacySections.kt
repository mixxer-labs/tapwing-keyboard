// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.settings

import androidx.compose.foundation.lazy.LazyListScope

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
import com.tapwing.keyboard.data.CloudRequestLogEntry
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

internal fun LazyListScope.privacyFooterSections(
    consentedList: List<AiProviderType>,
    showCloudLog: Boolean,
    logEntries: List<CloudRequestLogEntry>,
    wipeStatus: String?,
    onToggleCloudLog: () -> Unit,
    onClearCloudLog: () -> Unit,
    onRequestWipe: () -> Unit,
    onOpenPrivacyOnline: () -> Unit,
    onOpenLicenses: () -> Unit,
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit
) {
    item {
        Column {
            AppleSectionHeader(stringResource(R.string.privacy_consents_header))
            if (consentedList.isEmpty()) {
                AppleGroupedSurface {
                    MinimalValueRow(
                        title = stringResource(R.string.privacy_active_permissions),
                        value = stringResource(R.string.privacy_none_offline)
                    )
                }
            } else {
                AppleGroupedSurface {
                    consentedList.forEachIndexed { index, provider ->
                        if (index > 0) AppleHairlineDivider(startIndent = 16.dp)
                        val disclosure = CloudProviderPolicy.disclosureFor(provider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = disclosure?.displayName ?: provider.name,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = stringResource(R.string.privacy_consented_use),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = {
                                onUpdatePrefs { current ->
                                    current.copy(consentedCloudProviders = current.consentedCloudProviders - provider.name)
                                }
                            }) {
                                Text(stringResource(R.string.privacy_revoke), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalActionRow(
                        title = stringResource(R.string.privacy_revoke_all),
                        textColor = MaterialTheme.colorScheme.error
                    ) {
                        onUpdatePrefs { it.copy(consentedCloudProviders = emptySet()) }
                    }
                }
            }
            AppleSectionFooter(stringResource(R.string.privacy_consents_footer))
        }
    }

    item {
        Column {
            AppleSectionHeader(stringResource(R.string.privacy_cloud_log_header))
            AppleGroupedSurface {
                MinimalActionRow(
                    title = if (showCloudLog) {
                        stringResource(R.string.privacy_cloud_log_hide)
                    } else {
                        stringResource(R.string.privacy_cloud_log_show, logEntries.size)
                    },
                    textColor = MaterialTheme.colorScheme.primary
                ) {
                    onToggleCloudLog()
                }
                if (showCloudLog) {
                    AppleHairlineDivider(startIndent = 16.dp)
                    if (logEntries.isEmpty()) {
                        Text(
                            text = stringResource(R.string.privacy_cloud_log_empty),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    } else {
                        val dateFmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
                        logEntries.forEachIndexed { idx, entry ->
                            if (idx > 0) AppleHairlineDivider(startIndent = 16.dp)
                            MinimalValueRow(
                                title = "${entry.providerLabel} · ${entry.requestKind}",
                                value = dateFmt.format(Date(entry.timestampMs))
                            )
                        }
                        AppleHairlineDivider(startIndent = 16.dp)
                        MinimalActionRow(
                            title = stringResource(R.string.privacy_cloud_log_clear),
                            textColor = MaterialTheme.colorScheme.error
                        ) {
                            onClearCloudLog()
                        }
                    }
                }
            }
            AppleSectionFooter(stringResource(R.string.privacy_cloud_log_footer))
        }
    }

    item {
        Column {
            AppleSectionHeader(stringResource(R.string.privacy_wipe_header))
            AppleGroupedSurface {
                MinimalActionRow(
                    title = stringResource(R.string.privacy_wipe_all_btn),
                    textColor = MaterialTheme.colorScheme.error
                ) {
                    onRequestWipe()
                }
            }
            AppleSectionFooter(wipeStatus ?: stringResource(R.string.privacy_wipe_footer))
        }
    }

    item {
        Column {
            AppleSectionHeader(stringResource(R.string.privacy_docs_header))
            AppleGroupedSurface {
                MinimalActionRow(
                    title = stringResource(R.string.privacy_open_online),
                    textColor = MaterialTheme.colorScheme.primary
                ) {
                    onOpenPrivacyOnline()
                }
                AppleHairlineDivider(startIndent = 16.dp)
                MinimalActionRow(
                    title = stringResource(R.string.privacy_view_licenses),
                    textColor = MaterialTheme.colorScheme.primary,
                    onClick = onOpenLicenses
                )
            }
        }
    }
}
