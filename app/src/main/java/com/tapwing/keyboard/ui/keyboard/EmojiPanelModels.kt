// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.EmojiFoodBeverage
import androidx.compose.material.icons.outlined.EmojiPeople
import androidx.compose.material.icons.outlined.EmojiSymbols
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.OutlinedFlag
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material.icons.outlined.SportsBasketball
import androidx.compose.ui.graphics.vector.ImageVector
import com.tapwing.keyboard.emoji.EmojiCatalog
import com.tapwing.keyboard.emoji.EmojiCategory


internal const val MAX_EMOJI_QUERY_LENGTH = 64
internal val trailingEmojiSearchWord = Regex("""\s*\S+\s*$""")

enum class EmojiPanelTab {
    EMOJI,
    STICKERS,
    KAOMOJI,
    COMBOS,
    SYMBOLS
}

internal sealed interface EmojiGridItem {
    val key: String
    val categoryId: String

    data class Header(
        override val categoryId: String,
        val titleDe: String,
        val titleEn: String
    ) : EmojiGridItem {
        override val key: String = "hdr_$categoryId"
    }

    data class EmptyRecent(
        override val categoryId: String = "recent"
    ) : EmojiGridItem {
        override val key: String = "empty_recent"
    }

    data class EmojiCell(
        override val categoryId: String,
        val emoji: String,
        val ordinal: Int
    ) : EmojiGridItem {
        override val key: String = "em_${categoryId}_${ordinal}_$emoji"
    }
}

internal data class ContinuousEmojiGridModel(
    val items: List<EmojiGridItem>,
    val categoryHeaderIndex: Map<String, Int>,
    val categoryIds: List<String>
)

internal fun buildEmojiGridItems(
    recentEmojis: List<String>,
    categories: List<EmojiCategory> = EmojiCatalog.categories
): ContinuousEmojiGridModel {
    val items = ArrayList<EmojiGridItem>(2048)
    val headerIndex = LinkedHashMap<String, Int>(categories.size + 1)
    val catIds = ArrayList<String>(categories.size + 1)

    headerIndex["recent"] = items.size
    catIds.add("recent")
    items.add(EmojiGridItem.Header("recent", "HÄUFIG VERWENDET", "FREQUENTLY USED"))
    val distinctRecent = recentEmojis.distinct().take(32)
    if (distinctRecent.isEmpty()) {
        items.add(EmojiGridItem.EmptyRecent())
    } else {
        distinctRecent.forEachIndexed { idx, emoji ->
            items.add(EmojiGridItem.EmojiCell("recent", emoji, idx))
        }
    }

    categories.forEach { cat ->
        headerIndex[cat.id] = items.size
        catIds.add(cat.id)
        items.add(EmojiGridItem.Header(cat.id, cat.titleDe, cat.titleEn))
        cat.emojis.forEachIndexed { idx, (emoji, _) ->
            items.add(EmojiGridItem.EmojiCell(cat.id, emoji, idx))
        }
    }

    return ContinuousEmojiGridModel(
        items = items,
        categoryHeaderIndex = headerIndex,
        categoryIds = catIds
    )
}

/**
 * Results for the inline emoji search. Non-empty queries go through
 * [EmojiCatalog.search] with the user's enabled locales (plus the active
 * locale) so CLDR keywords for fr/ru/ar and the other localized languages
 * match; an empty query keeps the previous recent + first-category fallback.
 * Skin-tone preferences are applied and results are de-duplicated, exactly
 * as before the locale wiring.
 */
internal fun emojiSearchResults(
    query: String,
    recentEmojis: List<String>,
    emojiSkinTones: Map<String, String>,
    activeLocales: List<String>
): List<String> {
    val q = query.trim()
    val raw = if (q.isEmpty()) {
        (recentEmojis + EmojiCatalog.categories.first().emojis.take(32).map { it.first }).distinct().take(40)
    } else {
        EmojiCatalog.search(q, activeLocales).take(80)
    }
    return raw.map { EmojiCatalog.applyPreferredSkinTone(it, emojiSkinTones) }.distinct()
}

internal fun resolveActiveCategoryForScrollIndex(
    firstVisibleIndex: Int,
    model: ContinuousEmojiGridModel
): String {
    if (model.items.isEmpty()) return "smileys"
    val clamped = firstVisibleIndex.coerceIn(0, model.items.lastIndex)
    return model.items[clamped].categoryId
}

internal fun emojiCategoryIcon(catId: String): ImageVector = when (catId) {
    "recent" -> Icons.Outlined.Schedule
    "smileys" -> Icons.Outlined.SentimentSatisfied
    "people" -> Icons.Outlined.EmojiPeople
    "animals" -> Icons.Outlined.Pets
    "food" -> Icons.Outlined.EmojiFoodBeverage
    "travel" -> Icons.Outlined.DirectionsCar
    "activities" -> Icons.Outlined.SportsBasketball
    "objects" -> Icons.Outlined.Lightbulb
    "symbols" -> Icons.Outlined.EmojiSymbols
    "flags" -> Icons.Outlined.OutlinedFlag
    else -> Icons.Outlined.SentimentSatisfied
}
