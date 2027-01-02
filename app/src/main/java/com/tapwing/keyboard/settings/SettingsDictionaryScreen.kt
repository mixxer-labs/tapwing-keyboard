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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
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

internal fun filterDisplayableCustomWords(
    entries: List<Pair<String, Int>>,
    stockVocabLower: Set<String>,
    showStockWords: Boolean
): List<Pair<String, Int>> {
    if (showStockWords || stockVocabLower.isEmpty()) return entries
    return entries.filter { (word, _) ->
        val lower = word.trim().lowercase()
        lower.isNotEmpty() && lower !in stockVocabLower
    }
}

internal enum class DictionaryTab {
    CUSTOM,
    SHORTCUTS,
    LEARNED
}

@Composable
internal fun DictionaryLearningScreen(
    prefs: TapwingPrefs,
    dictionaryStore: AdaptiveDictionaryStore,
    packManager: OfflineDictionaryPackManager,
    externalRevision: Int = 0,
    onDictionaryChanged: () -> Unit,
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val packStates by packManager.states.collectAsState()
    val revisionState = remember { mutableIntStateOf(0) }
    var revision by revisionState
    val effectiveRevision = revision + externalRevision
    val statusMessageState = remember { mutableStateOf<String?>(null) }
    var statusMessage by statusMessageState
    var searchQuery by remember { mutableStateOf("") }
    var activeTab by rememberSaveable { mutableStateOf(DictionaryTab.CUSTOM) }
    var showAllCustomWords by remember { mutableStateOf(false) }
    var showAllShortcuts by remember { mutableStateOf(false) }
    val showAllLearnedState = remember { mutableStateOf(false) }
    var showAllLearned by showAllLearnedState
    var newWordInput by remember { mutableStateOf("") }
    var newShortcutTrigger by remember { mutableStateOf("") }
    var newShortcutExpansion by remember { mutableStateOf("") }
    val newSnippetTriggerState = remember { mutableStateOf("") }
    var newSnippetTrigger by newSnippetTriggerState
    val newSnippetTitleState = remember { mutableStateOf("") }
    var newSnippetTitle by newSnippetTitleState
    val newSnippetBodyState = remember { mutableStateOf("") }
    var newSnippetBody by newSnippetBodyState

    val stats = remember(effectiveRevision) { dictionaryStore.stats() }
    val allCustomWordsRaw = remember(effectiveRevision) { dictionaryStore.listCustomWords() }
    var showStockWordsInCustom by rememberSaveable { mutableStateOf(false) }
    val primaryStockVocab = remember(prefs.activeLocale) {
        com.tapwing.keyboard.dictionary.LanguageVocabularies.indexFor(prefs.activeLocale).lowerToCanonical.keys
    }
    val allCustomWords = remember(allCustomWordsRaw, primaryStockVocab, showStockWordsInCustom) {
        filterDisplayableCustomWords(allCustomWordsRaw, primaryStockVocab, showStockWordsInCustom)
    }
    var showDictTechnicalStats by rememberSaveable { mutableStateOf(false) }
    val allLearnedWords = remember(effectiveRevision) { dictionaryStore.listTopLearnedWords(200) }
    val allVoiceCorrections = remember(effectiveRevision) { dictionaryStore.listVoiceCorrections() }
    val allRejectedWords = remember(effectiveRevision) { dictionaryStore.listRejectedCorrections() }
    val allShortcuts = remember(effectiveRevision) { dictionaryStore.listShortcuts() }
    val snippets = remember(effectiveRevision) { dictionaryStore.listSnippets() }

    val query = searchQuery.trim()
    val filteredCustomWords = remember(allCustomWords, query) {
        if (query.isEmpty()) allCustomWords
        else allCustomWords.filter { it.first.contains(query, ignoreCase = true) }
    }
    val customWords = remember(filteredCustomWords, showAllCustomWords, query) {
        if (showAllCustomWords || query.isNotEmpty()) filteredCustomWords else filteredCustomWords.take(25)
    }
    val filteredShortcuts = remember(allShortcuts, query) {
        if (query.isEmpty()) allShortcuts
        else allShortcuts.filter {
            it.first.contains(query, ignoreCase = true) || it.second.contains(query, ignoreCase = true)
        }
    }
    val shortcuts = remember(filteredShortcuts, showAllShortcuts, query) {
        if (showAllShortcuts || query.isNotEmpty()) filteredShortcuts else filteredShortcuts.take(20)
    }
    val filteredLearnedWords = remember(allLearnedWords, query) {
        if (query.isEmpty()) allLearnedWords
        else allLearnedWords.filter { it.first.contains(query, ignoreCase = true) }
    }
    val learnedWords = remember(filteredLearnedWords, showAllLearned, query) {
        if (showAllLearned || query.isNotEmpty()) filteredLearnedWords else filteredLearnedWords.take(12)
    }
    val voiceCorrections = remember(allVoiceCorrections, query) {
        val base = if (query.isEmpty()) allVoiceCorrections else allVoiceCorrections.filter {
            it.first.contains(query, ignoreCase = true) || it.second.contains(query, ignoreCase = true)
        }
        if (query.isNotEmpty()) base else base.take(20)
    }
    val rejectedWords = remember(allRejectedWords, query) {
        val base = if (query.isEmpty()) allRejectedWords else allRejectedWords.filter {
            it.contains(query, ignoreCase = true)
        }
        if (query.isNotEmpty()) base else base.take(12)
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            dictionaryStore.importStream(stream)
                        } ?: throw IllegalStateException(resources.getString(R.string.dict_err_read_file))
                    }
                }.onSuccess { result ->
                    revision++
                    onDictionaryChanged()
                    statusMessage = when (result.sourceFormat) {
                        "gboard_zip" -> resources.getString(R.string.dict_import_zip_fmt, result.addedWords, result.addedShortcuts)
                        "gboard_tsv" -> resources.getString(R.string.dict_import_tsv_fmt, result.addedWords, result.addedShortcuts)
                        else -> resources.getString(R.string.dict_import_default_fmt, result.addedWords, result.addedShortcuts)
                    }
                }.onFailure { err ->
                    statusMessage = err.localizedMessage ?: "Import error"
                }
            }
        }
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val localeTag = when {
                            prefs.activeLocale.startsWith("de") -> "de-DE"
                            prefs.activeLocale.startsWith("en") -> "en-US"
                            else -> prefs.activeLocale
                        }
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            dictionaryStore.exportGboardZip(out, defaultLocaleTag = localeTag)
                        } ?: 0
                    }
                }.onSuccess { count ->
                    statusMessage = resources.getString(R.string.dict_export_zip_fmt, count)
                }.onFailure { err ->
                    statusMessage = err.localizedMessage ?: "Export error"
                }
            }
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                            it.write(dictionaryStore.exportJson())
                        }
                    }
                }.onSuccess {
                    statusMessage = resources.getString(R.string.dict_export_json_ok)
                }.onFailure { err ->
                    statusMessage = err.localizedMessage ?: "Export error"
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Column {
                AppleSectionHeader(stringResource(R.string.dict_stats_header))
                AppleGroupedSurface {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatBadge(stringResource(R.string.dict_stat_words), stats.customWordCount.toString())
                        StatBadge(stringResource(R.string.dict_stat_shortcuts), stats.shortcutCount.toString())
                        StatBadge(stringResource(R.string.dict_stat_learned), stats.learnedWordCount.toString())
                    }
                    AppleHairlineDivider(startIndent = 16.dp)
                    SettingsDisclosure(
                        title = stringResource(R.string.settings_more_details),
                        expanded = showDictTechnicalStats
                    ) { showDictTechnicalStats = !showDictTechnicalStats }
                    if (showDictTechnicalStats) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            StatBadge(stringResource(R.string.dict_stat_bigrams), stats.learnedBigramCount.toString())
                            StatBadge(stringResource(R.string.dict_stat_trigrams), stats.learnedTrigramCount.toString())
                        }
                    }
                }
                AppleSectionFooter(stringResource(R.string.dict_stats_footer))
            }
        }

        item {
            Column {
                AppleSectionHeader("Import & Export")
                AppleGroupedSurface {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                importLauncher.launch(
                                    arrayOf(
                                        "application/zip",
                                        "application/x-zip-compressed",
                                        "application/octet-stream",
                                        "text/*",
                                        "application/json",
                                        "*/*"
                                    )
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(stringResource(R.string.dict_import_btn), fontSize = 13.sp)
                        }
                        FilledTonalButton(
                            onClick = { exportZipLauncher.launch("Tapwing-PersonalDictionary.zip") },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Export (.zip)", fontSize = 13.sp)
                        }
                    }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalActionRow(
                        title = stringResource(R.string.dict_export_json_btn),
                        textColor = MaterialTheme.colorScheme.primary
                    ) {
                        exportJsonLauncher.launch("tapwing-dictionary.json")
                    }
                    statusMessage?.let { status ->
                        AppleHairlineDivider(startIndent = 16.dp)
                        Text(
                            text = status,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
                AppleSectionFooter(stringResource(R.string.dict_import_export_footer))
            }
        }

        item {
            AppleGroupedSurface {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppleInlineField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = stringResource(R.string.dict_search_hint),
                        modifier = Modifier.weight(1f)
                    )
                    if (searchQuery.isNotEmpty()) {
                        TextButton(onClick = { searchQuery = "" }) {
                            Text(stringResource(R.string.search_clear), fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item {
            val tabs = listOf(
                DictionaryTab.CUSTOM to "${stringResource(R.string.dict_tab_custom)} (${filteredCustomWords.size})",
                DictionaryTab.SHORTCUTS to "${stringResource(R.string.dict_tab_shortcuts)} (${filteredShortcuts.size})",
                DictionaryTab.LEARNED to "${stringResource(R.string.dict_tab_learned)} (${filteredLearnedWords.size})"
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { index, (tab, label) ->
                    val selected = activeTab == tab
                    SegmentedButton(
                        selected = selected,
                        onClick = { activeTab = tab },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (activeTab == DictionaryTab.CUSTOM || query.isNotEmpty()) item {
            Column {
                AppleSectionHeader(stringResource(R.string.dict_custom_words_header))
                AppleGroupedSurface {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppleInlineField(
                            value = newWordInput,
                            onValueChange = { newWordInput = it },
                            placeholder = stringResource(R.string.dict_add_word_hint),
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = {
                                dictionaryStore.addCustomWord(newWordInput)
                                newWordInput = ""
                                revision++
                                onDictionaryChanged()
                            },
                            enabled = newWordInput.trim().length >= 2,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.height(42.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.dict_cd_add_word),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    customWords.forEach { (word, weight) ->
                        AppleHairlineDivider(startIndent = 16.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("$word ($weight)", modifier = Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(
                                onClick = {
                                    dictionaryStore.removeCustomWord(word)
                                    revision++
                                    onDictionaryChanged()
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.dict_cd_delete_word, word),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (query.isEmpty() && filteredCustomWords.size > 25) {
                        AppleHairlineDivider(startIndent = 16.dp)
                        MinimalActionRow(
                            title = if (showAllCustomWords) {
                                stringResource(R.string.dict_show_less)
                            } else {
                                stringResource(R.string.dict_show_all, filteredCustomWords.size)
                            },
                            textColor = MaterialTheme.colorScheme.primary
                        ) {
                            showAllCustomWords = !showAllCustomWords
                        }
                    }
                }
            }
        }

        if (activeTab == DictionaryTab.SHORTCUTS || query.isNotEmpty()) item {
            Column {
                AppleSectionHeader(stringResource(R.string.dict_shortcuts_header))
                AppleGroupedSurface {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppleInlineField(
                                value = newShortcutTrigger,
                                onValueChange = { newShortcutTrigger = it },
                                placeholder = stringResource(R.string.dict_shortcut_trigger_hint),
                                modifier = Modifier.weight(0.38f)
                            )
                            AppleInlineField(
                                value = newShortcutExpansion,
                                onValueChange = { newShortcutExpansion = it },
                                placeholder = stringResource(R.string.dict_shortcut_phrase_hint),
                                modifier = Modifier.weight(0.62f)
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                dictionaryStore.addShortcut(newShortcutTrigger, newShortcutExpansion)
                                newShortcutTrigger = ""
                                newShortcutExpansion = ""
                                revision++
                                onDictionaryChanged()
                            },
                            enabled = newShortcutTrigger.isNotBlank() && newShortcutExpansion.isNotBlank(),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.dict_save_shortcut), fontSize = 13.sp)
                        }
                    }
                    shortcuts.forEach { (trigger, expansion) ->
                        AppleHairlineDivider(startIndent = 16.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$trigger → $expansion",
                                modifier = Modifier.weight(1f),
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = {
                                    dictionaryStore.removeShortcut(trigger)
                                    revision++
                                    onDictionaryChanged()
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.dict_cd_delete_shortcut, trigger),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (query.isEmpty() && filteredShortcuts.size > 20) {
                        AppleHairlineDivider(startIndent = 16.dp)
                        MinimalActionRow(
                            title = if (showAllShortcuts) {
                                stringResource(R.string.dict_show_less)
                            } else {
                                stringResource(R.string.dict_show_all, filteredShortcuts.size)
                            },
                            textColor = MaterialTheme.colorScheme.primary
                        ) {
                            showAllShortcuts = !showAllShortcuts
                        }
                    }
                }
                AppleSectionFooter(stringResource(R.string.dict_builtin_triggers_footer))
            }
        }
        dictionaryPacksAndSnippetsSections(
            prefs = prefs,
            dictionaryStore = dictionaryStore,
            packManager = packManager,
            packStates = packStates,
            snippets = snippets,
            filteredLearnedWords = filteredLearnedWords,
            learnedWords = learnedWords,
            voiceCorrections = voiceCorrections,
            rejectedWords = rejectedWords,
            query = query,
            resources = resources,
            revisionState = revisionState,
            statusMessageState = statusMessageState,
            showAllLearnedState = showAllLearnedState,
            newSnippetTriggerState = newSnippetTriggerState,
            newSnippetTitleState = newSnippetTitleState,
            newSnippetBodyState = newSnippetBodyState,
            showLearnedSection = activeTab == DictionaryTab.LEARNED || query.isNotEmpty(),
            onDictionaryChanged = onDictionaryChanged
        )
    }
}
