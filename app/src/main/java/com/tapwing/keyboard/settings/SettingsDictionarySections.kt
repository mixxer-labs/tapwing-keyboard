// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.res.stringResource
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.OfflineDictionaryPackManager
import com.tapwing.keyboard.dictionary.PackInstallState
import com.tapwing.keyboard.ui.keyboard.title
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyListScope

import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import android.content.res.Resources
import com.tapwing.keyboard.dictionary.TextSnippet

internal fun LazyListScope.dictionaryPacksAndSnippetsSections(
    prefs: TapwingPrefs,
    dictionaryStore: AdaptiveDictionaryStore,
    packManager: OfflineDictionaryPackManager,
    packStates: Map<String, PackInstallState>,
    snippets: List<TextSnippet>,
    filteredLearnedWords: List<Pair<String, Int>>,
    learnedWords: List<Pair<String, Int>>,
    voiceCorrections: List<Pair<String, String>>,
    rejectedWords: List<String>,
    query: String,
    resources: Resources,
    revisionState: MutableIntState,
    statusMessageState: MutableState<String?>,
    showAllLearnedState: MutableState<Boolean>,
    newSnippetTriggerState: MutableState<String>,
    newSnippetTitleState: MutableState<String>,
    newSnippetBodyState: MutableState<String>,
    showLearnedSection: Boolean = true,
    onDictionaryChanged: () -> Unit
) {
    var revision by revisionState
    var statusMessage by statusMessageState
    var showAllLearned by showAllLearnedState
    var newSnippetTrigger by newSnippetTriggerState
    var newSnippetTitle by newSnippetTitleState
    var newSnippetBody by newSnippetBodyState
    @Suppress("UNUSED_VARIABLE")
    val _ignoredStatus = statusMessage
    item {
        Column {
            AppleSectionHeader(stringResource(R.string.dict_packs_header))
            AppleGroupedSurface {
                OfflineDictionaryPackManager.availablePacks.forEachIndexed { idx, spec ->
                    if (idx > 0) AppleHairlineDivider(startIndent = 16.dp)
                    val state = packStates[spec.langCode] ?: PackInstallState.NotInstalled
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(spec.displayName, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                val sub = when (state) {
                                    PackInstallState.NotInstalled -> "~${spec.approxSizeKb} KB · Offline"
                                    is PackInstallState.Downloading -> "${(state.progress * 100).roundToInt()}%"
                                    is PackInstallState.Installed -> stringResource(R.string.dict_pack_installed_fmt, state.wordCount)
                                    is PackInstallState.Error -> state.message
                                }
                                Text(
                                    text = sub,
                                    fontSize = 12.sp,
                                    color = if (state is PackInstallState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            when (state) {
                                is PackInstallState.Downloading -> {
                                    TextButton(onClick = { packManager.cancelDownload(spec.langCode) }) {
                                        Text(stringResource(R.string.dict_pack_stop), fontSize = 12.sp)
                                    }
                                }
                                is PackInstallState.Installed -> {
                                    IconButton(
                                        onClick = { packManager.deletePack(spec.langCode) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = stringResource(R.string.dict_cd_delete_word, spec.displayName),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                else -> {
                                    FilledTonalButton(
                                        onClick = { packManager.startDownload(spec) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.dict_pack_download), fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        if (state is PackInstallState.Downloading) {
                            LinearProgressIndicator(
                                progress = { state.progress },
                                modifier = Modifier.fillMaxWidth().height(4.dp)
                            )
                        }
                    }
                }
            }
            AppleSectionFooter(stringResource(R.string.dict_packs_footer))
        }
    }

    item {
        Column {
            AppleSectionHeader(stringResource(R.string.dict_snippets_header))
            AppleGroupedSurface {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val hasProfilePlaceholders = prefs.personalProfile.fullName.isNotBlank() ||
                        prefs.personalProfile.primaryEmail.isNotBlank()
                    Text(
                        text = stringResource(
                            if (hasProfilePlaceholders) R.string.dict_snippets_profile_ready
                            else R.string.dict_snippets_profile_hint
                        ),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppleInlineField(
                            value = newSnippetTrigger,
                            onValueChange = { newSnippetTrigger = it },
                            placeholder = stringResource(R.string.dict_snippet_trigger_hint),
                            modifier = Modifier.weight(0.4f)
                        )
                        AppleInlineField(
                            value = newSnippetTitle,
                            onValueChange = { newSnippetTitle = it },
                            placeholder = stringResource(R.string.dict_snippet_title_hint),
                            modifier = Modifier.weight(0.6f)
                        )
                    }
                    OutlinedTextField(
                        value = newSnippetBody,
                        onValueChange = { newSnippetBody = it },
                        placeholder = {
                            Text(
                                stringResource(R.string.dict_snippet_body_hint),
                                fontSize = 13.sp
                            )
                        },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = {
                            dictionaryStore.addOrUpdateSnippet(
                                trigger = newSnippetTrigger,
                                title = newSnippetTitle,
                                body = newSnippetBody
                            )
                            newSnippetTrigger = ""
                            newSnippetTitle = ""
                            newSnippetBody = ""
                            revision++
                            onDictionaryChanged()
                        },
                        enabled = newSnippetTrigger.isNotBlank() && newSnippetBody.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.dict_save_snippet), fontSize = 13.sp)
                    }
                }
                snippets.forEach { snippet ->
                    AppleHairlineDivider(startIndent = 16.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${snippet.trigger} · ${snippet.title}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = snippet.body,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                dictionaryStore.deleteSnippet(snippet.id)
                                revision++
                                onDictionaryChanged()
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.dict_cd_delete_snippet, snippet.title),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            AppleSectionFooter(stringResource(R.string.dict_snippets_footer))
        }
    }

    if (showLearnedSection && (learnedWords.isNotEmpty() || voiceCorrections.isNotEmpty() || rejectedWords.isNotEmpty())) {
        item {
            Column {
                if (learnedWords.isNotEmpty()) {
                    AppleSectionHeader(stringResource(R.string.dict_top_learned_header))
                    AppleGroupedSurface {
                        learnedWords.forEachIndexed { idx, (word, count) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("$word ($count×)", modifier = Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                IconButton(
                                    onClick = {
                                        dictionaryStore.removeLearnedWord(word)
                                        revision++
                                        onDictionaryChanged()
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.dict_cd_remove_word, word),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                            if (idx < learnedWords.lastIndex) AppleHairlineDivider(startIndent = 16.dp)
                        }
                        if (query.isEmpty() && filteredLearnedWords.size > 12) {
                            AppleHairlineDivider(startIndent = 16.dp)
                            MinimalActionRow(
                                title = if (showAllLearned) {
                                    stringResource(R.string.dict_show_less)
                                } else {
                                    stringResource(R.string.dict_show_all, filteredLearnedWords.size)
                                },
                                textColor = MaterialTheme.colorScheme.primary
                            ) {
                                showAllLearned = !showAllLearned
                            }
                        }
                    }
                }
                if (voiceCorrections.isNotEmpty()) {
                    if (learnedWords.isNotEmpty()) Spacer(Modifier.height(14.dp))
                    AppleSectionHeader(stringResource(R.string.dict_voice_corrections_header))
                    AppleGroupedSurface {
                        voiceCorrections.forEachIndexed { idx, (heard, corrected) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$heard → $corrected",
                                    modifier = Modifier.weight(1f),
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(
                                    onClick = {
                                        dictionaryStore.removeVoiceCorrection(heard)
                                        revision++
                                        onDictionaryChanged()
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.dict_cd_remove_word, heard),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                            if (idx < voiceCorrections.lastIndex) AppleHairlineDivider(startIndent = 16.dp)
                        }
                    }
                    AppleSectionFooter(stringResource(R.string.dict_voice_corrections_footer))
                }
                if (rejectedWords.isNotEmpty()) {
                    if (learnedWords.isNotEmpty() || voiceCorrections.isNotEmpty()) Spacer(Modifier.height(14.dp))
                    AppleSectionHeader(stringResource(R.string.dict_ignored_header))
                    AppleGroupedSurface {
                        rejectedWords.forEachIndexed { idx, word ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(word, modifier = Modifier.weight(1f), fontSize = 14.sp)
                                TextButton(onClick = {
                                    dictionaryStore.unrejectCorrection(word)
                                    revision++
                                    onDictionaryChanged()
                                }) {
                                    Text(stringResource(R.string.dict_allow), fontSize = 12.sp)
                                }
                            }
                            if (idx < rejectedWords.lastIndex) AppleHairlineDivider(startIndent = 16.dp)
                        }
                    }
                }
            }
        }
    }

    item {
        AppleGroupedSurface {
            MinimalActionRow(
                title = stringResource(R.string.dict_reset_learned),
                textColor = MaterialTheme.colorScheme.error
            ) {
                dictionaryStore.clearLearnedData()
                revision++
                onDictionaryChanged()
                statusMessage = resources.getString(R.string.dict_learned_cleared)
            }
            AppleHairlineDivider(startIndent = 16.dp)
            MinimalActionRow(
                title = stringResource(R.string.dict_clear_custom),
                textColor = MaterialTheme.colorScheme.error
            ) {
                dictionaryStore.clearCustomWords()
                revision++
                onDictionaryChanged()
                statusMessage = resources.getString(R.string.dict_custom_cleared)
            }
        }
    }
}
