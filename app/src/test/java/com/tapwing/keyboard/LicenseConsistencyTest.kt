// SPDX-License-Identifier: MIT

package com.tapwing.keyboard

import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.OpenSourceLicensesCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * License-consistency guard: REUSE.toml, SPDX headers, the LICENSE head, app
 * strings (all locales), the website, the OpenSourceLicensesCatalog and the
 * Play Data Safety doc must all agree on `MIT`. Third-party data keeps its own
 * license and is annotated per path in REUSE.toml. Any drift fails here.
 */
class LicenseConsistencyTest {

    private fun repoFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File("../..", relativePath),
        )
        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("Could not locate $relativePath (tried ${candidates.map { it.path }})", file)
        return file!!
    }

    private fun repoText(relativePath: String): String = repoFile(relativePath).readText()

    @Test
    fun reuseTomlDeclaresMitAndKeepsDataLicenses() {
        val reuse = repoText("REUSE.toml")
        val tag = listOf("SPDX", "License-Identifier").joinToString("-")
        assertTrue(
            "REUSE.toml default annotation must be MIT",
            "$tag = \"MIT\"" in reuse
        )
        assertTrue("REUSE.toml must annotate the Apache text", "LICENSES/Apache-2.0.txt" in reuse)
        assertTrue("REUSE.toml must annotate the dictionary data", "CC-BY-SA-4.0" in reuse)
        assertTrue("REUSE.toml must annotate the n-gram data", "LicenseRef-CC-BY-2.0-FR" in reuse)
        assertTrue(
            "NOTICE.md must document the runtime-downloaded model data",
            "ODC-By-1.0" in repoText("NOTICE.md")
        )
        assertFalse("The GPL text must not stay behind", "GPL-3.0" in reuse)
    }

    @Test
    fun licenseHeadIsMitAndExceptionIsGone() {
        val head = repoText("LICENSE").lineSequence().take(5).joinToString("\n")
        assertTrue("LICENSE head must be the MIT text", "MIT License" in head)
        assertTrue(
            "LICENSE must name the copyright holder",
            "Copyright (c) 2026 Manuel Blasaditsch" in repoText("LICENSE")
        )
        assertFalse("LICENSE-EXCEPTION.md must be removed", File("LICENSE-EXCEPTION.md").exists())
        assertTrue(
            "NOTICE.md must list the third-party data",
            "CC-BY-SA-4.0" in repoText("NOTICE.md")
        )
    }

    @Test
    fun kotlinSpdxHeadersUseCanonicalIdentifier() {
        val keyFiles = listOf(
            "app/src/main/java/com/tapwing/keyboard/settings/SettingsAboutAndLicensesScreen.kt",
            "app/src/main/java/com/tapwing/keyboard/ai/OpenSourceLicensesCatalog.kt",
            "app/src/main/java/com/tapwing/keyboard/ai/LocalModelCatalog.kt",
        )
        val spdxTag = listOf("SPDX", "License-Identifier").joinToString("-")
        val expectedHeader = "// $spdxTag: MIT"
        keyFiles.forEach { path ->
            val header = repoText(path).lineSequence().take(3).joinToString("\n")
            assertTrue("$path must carry the MIT SPDX header in its first lines", expectedHeader in header)
        }
    }

    @Test
    fun appStringsUseCanonicalLicenseInAllLocales() {
        val locales = listOf("", "-de", "-es", "-fr", "-it", "-nl", "-pl", "-pt", "-tr")
        locales.forEach { suffix ->
            val path = "app/src/main/res/values$suffix/strings.xml"
            val xml = repoText(path)
            val note = Regex("""<string name="license_tapwing_note"[^>]*>([^<]*)</string>""")
                .find(xml)?.groupValues?.get(1)
            assertNotNull("license_tapwing_note missing in $path", note)
            assertTrue("license_tapwing_note in $path must name MIT", "MIT" in note!!)
            val trademark = Regex("""<string name="license_tapwing_trademark_note"[^>]*>([^<]*)</string>""")
                .find(xml)?.groupValues?.get(1)
            assertNotNull("license_tapwing_trademark_note missing in $path", trademark)
            assertTrue("Trademark note in $path must name Tapwing", "Tapwing" in trademark!!)
            assertTrue("Trademark note in $path must reference the MIT license", "MIT" in trademark)
            assertFalse("Pixelboard wording must not remain in $path", "Pixelboard" in xml)
        }

        val enXml = repoText("app/src/main/res/values/strings.xml")
        val licenseId = Regex("""<string name="license_tapwing_license"[^>]*>([^<]*)</string>""")
            .find(enXml)?.groupValues?.get(1)
        assertEquals("MIT", licenseId)
    }

    @Test
    fun websiteUsesCanonicalLicense() {
        val pages = listOf(
            "site/public/index.html",
            "site/public/en/index.html",
            "site/public/kontakt.html",
            "site/public/privacy.html",
            "site/public/impressum.html",
        )
        pages.forEach { path ->
            val html = repoText(path)
            assertTrue("$path must name MIT", "MIT" in html)
            assertFalse("$path must not claim GPL licensing", "GPL" in html)
        }
        assertTrue(
            "site-config.js must declare the canonical license",
            "license: 'MIT'" in repoText("site/public/js/site-config.js")
        )
    }

    @Test
    fun publicDocsUseCanonicalWording() {
        val readme = repoText("README.md")
        assertTrue(
            "README EN headline must use the canonical phrase",
            readme.contains("free and open-source software (MIT)", ignoreCase = true)
        )
        val readmeDe = repoText("docs/README.de.md")
        assertTrue(
            "README DE license line must use the canonical phrase",
            "freie Open-Source-Software unter der MIT-Lizenz" in readmeDe
        )

        val enStore = repoText("docs/play-store/STORE_LISTING_EN.md")
        assertTrue("EN store text must carry the canonical license phrase", "MIT" in enStore)
        assertTrue("EN store text must link the source code", "github.com/mixxer-labs/tapwing-keyboard" in enStore)
        val deStore = repoText("docs/play-store/STORE_LISTING_DE.md")
        assertTrue("DE store text must carry the canonical license phrase", "MIT" in deStore)
        assertTrue("DE store text must link the source code", "github.com/mixxer-labs/tapwing-keyboard" in deStore)

        val trademarks = repoText("TRADEMARKS.md")
        assertFalse("TRADEMARKS.md must not claim blanket all-rights-reserved copyright", "All rights reserved" in trademarks)
        assertTrue("TRADEMARKS.md must state the mark is not MIT-licensed", "not licensed under the MIT" in trademarks)
    }

    @Test
    fun catalogCoversEveryDirectRuntimeDependency() {
        val gradle = repoText("app/build.gradle.kts")
        val aliases = Regex("""implementation\((?:platform\()?libs\.([\w.]+)\)""")
            .findAll(gradle).map { it.groupValues[1] }.toSet()
        assertTrue("Expected direct runtime dependencies in app/build.gradle.kts", aliases.isNotEmpty())

        val catalogText = OpenSourceLicensesCatalog.libraries.joinToString("\n") { notice ->
            "${notice.name} ${notice.license} ${notice.note}"
        }
        aliases.forEach { alias ->
            val keyword = when {
                alias.startsWith("androidx.") -> "AndroidX"
                alias.startsWith("kotlinx.coroutines") -> "Coroutines"
                alias == "play.services.mlkit.text.recognition" ||
                    alias.startsWith("mlkit.genai") -> "ML Kit"
                alias == "sherpa.onnx" -> "Sherpa-ONNX"
                alias == "commons.compress" -> "Commons Compress"
                alias == "okhttp" -> "OkHttp"
                alias == "litertlm.android" -> "LiteRT-LM"
                else -> null
            }
            assertNotNull("Unmapped direct dependency alias '$alias' — extend this test and the catalog", keyword)
            assertTrue(
                "Catalog must cover '$alias' (keyword '$keyword')",
                keyword!! in catalogText
            )
        }

        OpenSourceLicensesCatalog.libraries.forEach { notice ->
            assertTrue("Catalog entry ${notice.name} needs a license", notice.license.isNotBlank())
            assertTrue("Catalog entry ${notice.name} needs an https URL", notice.url.startsWith("https://"))
        }
    }

    @Test
    fun catalogCoversAllDownloadableModelsAndDictionaries() {
        val models = OpenSourceLicensesCatalog.downloadableModels
        assertEquals(
            "Catalog must list every downloadable model from LocalModelCatalog",
            LocalModelCatalog.allModels.size,
            models.size
        )
        models.forEach { notice ->
            assertTrue("Model ${notice.name} needs a license name", notice.license.isNotBlank())
            assertTrue("Model ${notice.name} needs a license/repo URL", notice.url.startsWith("https://"))
        }
        assertTrue(OpenSourceLicensesCatalog.dictionaryPacks.isNotEmpty())
        OpenSourceLicensesCatalog.dictionaryPacks.forEach { notice ->
            assertTrue("Dictionary pack ${notice.name} needs a license", notice.license.isNotBlank())
            assertTrue("Dictionary pack ${notice.name} needs a URL", notice.url.startsWith("https://"))
        }
    }

    @Test
    fun gemma4UsesApache2License() {
        val gemma4 = LocalModelCatalog.findById("gemma-4-e2b-it-litertlm")
        assertNotNull("Gemma 4 E2B model spec missing", gemma4)
        assertEquals("Apache-2.0", gemma4!!.licenseName)
    }

    @Test
    fun manifestPermissionsMatchDataSafetyDoc() {
        val permissionRegex = Regex("""android:name="android\.permission\.([A-Z_]+)"""")
        val mainManifest = repoText("app/src/main/AndroidManifest.xml")
        val permissions = (mainManifest + repoText("app/src/play/AndroidManifest.xml"))
            .let { permissionRegex.findAll(it).map { m -> m.groupValues[1] }.toSet() }
        val fossManifest = repoText("app/src/foss/AndroidManifest.xml")
        assertFalse(
            "foss must not request INTERNET",
            Regex("""<uses-permission\s+android:name="android\.permission\.INTERNET"\s*/>""").containsMatchIn(fossManifest)
        )
        assertFalse(
            "foss must not request INTERNET",
            Regex("""<uses-permission\s+android:name="android\.permission\.INTERNET"\s*/>""").containsMatchIn(mainManifest)
        )
        assertEquals(
            "Manifest permissions must stay exactly the declared set",
            setOf("INTERNET", "RECORD_AUDIO", "VIBRATE"),
            permissions
        )

        val doc = repoText("docs/play-store/DATA_SAFETY_AND_REVIEW.md")
        permissions.forEach { permission ->
            assertTrue("DATA_SAFETY_AND_REVIEW.md must declare `$permission`", "`$permission`" in doc)
        }
        assertTrue("Data Safety doc must mention the photo picker flow", "PickVisualMedia" in doc)
    }
}
