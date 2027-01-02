// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineSttLocaleRecommendationsTest {

    private val euLocales = listOf(
        "de-DE", "de-AT", "de_CH",
        "en-US", "en-GB", "en-AU",
        "fr-FR", "fr-CA",
        "es-ES", "es-MX",
        "it-IT", "pt-PT", "pt-BR", "nl-NL", "pl-PL",
        "ru-RU", "uk-UA", "el-GR",
        "cs-CZ", "sk-SK", "hu-HU", "ro-RO", "hr-HR", "sv-SE", "da-DK", "fi-FI",
        "colemak", "dvorak"
    )

    @Test
    fun normalizesRegionalAndLegacyLocaleCodesConsistently() {
        assertEquals("de", LocalModelCatalog.normalizeSpeechLocale("de-AT"))
        assertEquals("de", LocalModelCatalog.normalizeSpeechLocale("de_CH"))
        assertEquals("en", LocalModelCatalog.normalizeSpeechLocale("en-GB"))
        assertEquals("en", LocalModelCatalog.normalizeSpeechLocale("  EN_us "))
        assertEquals("en", LocalModelCatalog.normalizeSpeechLocale("colemak"))
        assertEquals("en", LocalModelCatalog.normalizeSpeechLocale("dvorak"))
        assertEquals("es", LocalModelCatalog.normalizeSpeechLocale("es-MX"))
        assertEquals("fr", LocalModelCatalog.normalizeSpeechLocale("fr-CA"))
        assertEquals("pt", LocalModelCatalog.normalizeSpeechLocale("pt-BR"))
        assertEquals("zh", LocalModelCatalog.normalizeSpeechLocale("zh-Hans-CN"))
        assertEquals("he", LocalModelCatalog.normalizeSpeechLocale("iw-IL"))
        assertEquals("id", LocalModelCatalog.normalizeSpeechLocale("in-ID"))
        assertEquals("nb", LocalModelCatalog.normalizeSpeechLocale("no-NO"))
        assertEquals("sr", LocalModelCatalog.normalizeSpeechLocale("sr-Latn-RS"))
        assertEquals("en", LocalModelCatalog.normalizeSpeechLocale(""))
        assertEquals("auto", LocalModelCatalog.normalizeSpeechLocale("auto"))
    }

    @Test
    fun recommendationsSelectOnlyPinnedModelsInThreeModelCatalog() {
        val speechIds = LocalModelCatalog.speechModels.map { it.id }.toSet()
        assertEquals(
            setOf(
                LocalModelCatalog.ID_PARAKEET_ULTRA,
                LocalModelCatalog.ID_FASTCONFORMER_DE,
                LocalModelCatalog.ID_STREAMING_KROKO_DE,
                LocalModelCatalog.ID_QWEN3_ASR_06B
            ),
            speechIds
        )

        for (locale in euLocales) {
            val rec6 = LocalModelCatalog.recommendedForLocale(locale, multilingual = false, totalRamGb = 6)
            assertEquals(LocalModelCatalog.ID_PARAKEET_ULTRA, rec6.id)
            assertTrue(rec6.supportsLocale(locale))
            assertEquals(64, rec6.sha256.length)
            assertTrue(rec6.exactSizeBytes > 0L)

            val curated = LocalModelCatalog.curatedPrimarySpeechModels(locale, totalRamGb = 6)
            assertTrue(curated.isNotEmpty())
            assertTrue(curated.all { it.id in speechIds })
        }

        // Compact German model is recommended on < 6 GB RAM for monolingual German.
        assertEquals(
            LocalModelCatalog.ID_FASTCONFORMER_DE,
            LocalModelCatalog.recommendedForLocale("de-AT", multilingual = false, totalRamGb = 4).id
        )
        assertEquals(
            LocalModelCatalog.ID_PARAKEET_ULTRA,
            LocalModelCatalog.recommendedForLocale("de-AT", multilingual = true, totalRamGb = 6).id
        )
    }

    @Test
    fun speechRecommendationGuidanceReportsSizeAndRamAccurately() {
        val deRec = LocalModelCatalog.speechRecommendationGuidance("de-AT", multilingual = false, totalRamGb = 4)
        assertEquals("de", deRec.normalizedLocale)
        assertEquals(103, deRec.approxSizeMb)
        assertEquals(3, deRec.minRamGb)
        assertTrue(deRec.fitsDeviceRam)
        assertTrue(deRec.guidanceDe.contains("103 MB"))
        assertTrue(deRec.guidanceEn.contains("3+ GB RAM"))

        val constrained = LocalModelCatalog.speechRecommendationGuidance("en-US", multilingual = false, totalRamGb = 2)
        assertFalse(constrained.fitsDeviceRam)
        assertEquals(LocalModelCatalog.ID_PARAKEET_ULTRA, constrained.spec.id)
        assertTrue(constrained.guidanceEn.contains("device: 2 GB"))
    }

    @Test
    fun modelManagerSelectsBestInstalledSpeechSpecRespectingLocaleAndRam() {
        assertNull(
            LocalModelManager.selectBestInstalledSpeechSpec(
                installedIds = emptySet(),
                preferredId = "",
                locale = "en-GB"
            )
        )

        val deLowRam = LocalModelManager.selectBestInstalledSpeechSpec(
            installedIds = setOf(LocalModelCatalog.ID_PARAKEET_ULTRA, LocalModelCatalog.ID_FASTCONFORMER_DE),
            preferredId = LocalModelCatalog.ID_PARAKEET_ULTRA,
            locale = "de-AT",
            preferMultilingual = false,
            totalRamGb = 4
        )
        assertNotNull(deLowRam)
        assertEquals(LocalModelCatalog.ID_FASTCONFORMER_DE, deLowRam?.id)

        val enPick = LocalModelManager.selectBestInstalledSpeechSpec(
            installedIds = setOf(LocalModelCatalog.ID_PARAKEET_ULTRA, LocalModelCatalog.ID_FASTCONFORMER_DE),
            preferredId = LocalModelCatalog.ID_FASTCONFORMER_DE,
            locale = "en-GB",
            preferMultilingual = false,
            totalRamGb = 6
        )
        assertEquals(LocalModelCatalog.ID_PARAKEET_ULTRA, enPick?.id)

        val lastResort = LocalModelManager.selectBestInstalledSpeechSpec(
            installedIds = setOf(LocalModelCatalog.ID_PARAKEET_ULTRA),
            preferredId = "",
            locale = "tr-TR",
            preferMultilingual = false,
            totalRamGb = 3
        )
        assertEquals(LocalModelCatalog.ID_PARAKEET_ULTRA, lastResort?.id)
    }
}
