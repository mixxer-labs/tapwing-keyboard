// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import com.tapwing.keyboard.data.KeyboardLocales
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object LayoutJsonLoader {

    const val SUPPORTED_SCHEMA_VERSION = 1
    const val ASSETS_DIR = "layouts"
    const val MIN_LETTER_ROWS = 3
    const val MIN_BOTTOM_ROW_KEYS = 3
    const val MIN_KEY_WEIGHT = 0.25f
    const val MAX_KEY_WEIGHT = 10f
    const val MIN_ROW_WEIGHT_TOTAL = 5f
    const val MAX_ROW_WEIGHT_RATIO = 1.5f

    val REQUIRED_LETTER_ACTIONS: Set<KeyActionType> = setOf(
        KeyActionType.SHIFT,
        KeyActionType.BACKSPACE
    )

    val REQUIRED_BOTTOM_ACTIONS: Set<KeyActionType> = setOf(
        KeyActionType.SYMBOLS_TOGGLE,
        KeyActionType.SPACE,
        KeyActionType.PERIOD,
        KeyActionType.ENTER
    )

    internal val allowedRootFields = setOf(
        "schemaVersion",
        "code",
        "variant",
        "spaceLabel",
        "currency",
        "rtl",
        "bcp47Tag",
        "nativeLabel",
        "layoutLabel",
        "datePattern",
        "usesCommaDecimal",
        "domainAlternates",
        "commaKey",
        "periodAlternates",
        "rows",
        "extendedRows",
        "bottomRow"
    )

    internal val allowedKeyFields = setOf(
        "label",
        "output",
        "hint",
        "weight",
        "type",
        "alternates"
    )

    internal val keyActionByName: Map<String, KeyActionType> =
        KeyActionType.entries.associateBy { it.name }

    internal val registry = ConcurrentHashMap<String, JsonLayoutSpec>()

    fun parse(rawJson: String): LayoutLoadResult {
        if (rawJson.isBlank()) {
            return failure("Layout JSON is blank")
        }
        val root = try {
            JSONObject(rawJson)
        } catch (e: JSONException) {
            return failure("Invalid JSON syntax: ${e.message ?: "parse error"}")
        }

        val errors = mutableListOf<String>()
        checkUnknownFields(root, allowedRootFields, "root", errors)

        val schemaVersion = readRequiredInt(root, "schemaVersion", errors)
        val code = readRequiredNonBlankString(root, "code", errors)
        val variant = readRequiredNonBlankString(root, "variant", errors)
        val currency = readRequiredNonBlankString(root, "currency", errors)
        val rtl = readOptionalBoolean(root, "rtl", defaultValue = false, errors = errors)
        val bcp47Tag = readOptionalNonBlankString(root, "bcp47Tag", errors)
        val nativeLabel = readOptionalNonBlankString(root, "nativeLabel", errors)
        val layoutLabel = readOptionalNonBlankString(root, "layoutLabel", errors)
        val datePattern = readOptionalNonBlankString(root, "datePattern", errors)
        val usesCommaDecimal = readNullableBoolean(root, "usesCommaDecimal", errors)
        val domainAlternates = readOptionalStringList(root, "domainAlternates", "root", errors)
        val commaKey = readOptionalNonBlankString(root, "commaKey", errors)
        val periodAlternates = readOptionalStringList(root, "periodAlternates", "root", errors)

        val rows = readKeyRows(root, "rows", required = true, errors = errors).orEmpty()
        val extendedRows = readKeyRows(root, "extendedRows", required = false, errors = errors)
        val bottomRow = readKeyRow(root, "bottomRow", required = true, errors = errors).orEmpty()

        val explicitSpaceLabel = readOptionalNonBlankString(root, "spaceLabel", errors)
        val inferredSpaceLabel = bottomRow.firstOrNull { it.type == KeyActionType.SPACE }?.label
        val spaceLabel = explicitSpaceLabel ?: inferredSpaceLabel.orEmpty()

        if (errors.isNotEmpty()) {
            return LayoutLoadResult.Failure(
                reason = "Layout schema validation failed (${errors.size} error(s))",
                errors = errors
            )
        }

        val spec = JsonLayoutSpec(
            schemaVersion = schemaVersion ?: -1,
            code = code.orEmpty(),
            variant = variant.orEmpty(),
            spaceLabel = spaceLabel,
            currency = currency.orEmpty(),
            rtl = rtl,
            bcp47Tag = bcp47Tag,
            nativeLabel = nativeLabel,
            layoutLabel = layoutLabel,
            datePattern = datePattern,
            usesCommaDecimal = usesCommaDecimal,
            domainAlternates = domainAlternates,
            commaKey = commaKey,
            periodAlternates = periodAlternates,
            rows = rows,
            extendedRows = extendedRows,
            bottomRow = bottomRow
        )

        val semanticErrors = validate(spec)
        return if (semanticErrors.isEmpty()) {
            LayoutLoadResult.Success(spec)
        } else {
            LayoutLoadResult.Failure(
                reason = "Layout schema validation failed (${semanticErrors.size} error(s))",
                errors = semanticErrors
            )
        }
    }

    fun validate(spec: JsonLayoutSpec): List<String> {
        val errors = mutableListOf<String>()

        if (spec.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            errors.add("schemaVersion must be $SUPPORTED_SCHEMA_VERSION, got ${spec.schemaVersion}")
        }
        if (spec.code.isBlank()) errors.add("code must not be blank")
        if (spec.variant.isBlank()) errors.add("variant must not be blank")
        if (spec.currency.isBlank()) errors.add("currency must not be blank")
        if (spec.spaceLabel.isBlank()) errors.add("spaceLabel must not be blank")

        validateOptionalNonBlank(spec.bcp47Tag, "bcp47Tag", errors)
        validateOptionalNonBlank(spec.nativeLabel, "nativeLabel", errors)
        validateOptionalNonBlank(spec.layoutLabel, "layoutLabel", errors)
        validateOptionalNonBlank(spec.datePattern, "datePattern", errors)
        validateOptionalNonBlank(spec.commaKey, "commaKey", errors)
        validateDistinctNonBlankList(spec.domainAlternates, "domainAlternates", errors)
        validateDistinctNonBlankList(spec.periodAlternates, "periodAlternates", errors)

        validateLetterRows(spec.rows, "rows", errors)
        spec.extendedRows?.let { validateLetterRows(it, "extendedRows", errors) }
        validateBottomRow(spec.bottomRow, errors)

        val allRowTotals = buildList {
            spec.rows.forEachIndexed { idx, row ->
                if (row.isNotEmpty()) add("rows[$idx]" to row.sumOf { it.weight.toDouble() }.toFloat())
            }
            if (spec.bottomRow.isNotEmpty()) {
                add("bottomRow" to spec.bottomRow.sumOf { it.weight.toDouble() }.toFloat())
            }
        }
        validateRowWeightBalance(allRowTotals, "layout", errors)

        spec.extendedRows?.let { ext ->
            val extTotals = buildList {
                ext.forEachIndexed { idx, row ->
                    if (row.isNotEmpty()) add("extendedRows[$idx]" to row.sumOf { it.weight.toDouble() }.toFloat())
                }
                if (spec.bottomRow.isNotEmpty()) {
                    add("bottomRow" to spec.bottomRow.sumOf { it.weight.toDouble() }.toFloat())
                }
            }
            validateRowWeightBalance(extTotals, "extendedRows", errors)
        }

        if (spec.code.isNotBlank()) {
            val isKnownRtl = KeyboardLocales.isKnownRtlLanguage(spec.code)
            if (isKnownRtl && !spec.rtl) {
                errors.add("RTL flag must be true for RTL language '${spec.code}'")
            }
            val knownSpec = KeyboardLocales.findSpec(spec.code)
            if (knownSpec != null && knownSpec.isRtl != spec.rtl) {
                errors.add(
                    "RTL flag (${spec.rtl}) does not match locale spec for '${spec.code}' (expected ${knownSpec.isRtl})"
                )
            }
        }

        return errors
    }

    fun resolveOrFallback(
        rawJson: String?,
        locale: String,
        fallbackProvider: (String) -> JsonLayoutSpec = KeyboardLayouts::builtInFallbackSpec
    ): LayoutResolution {
        if (rawJson.isNullOrBlank()) {
            return LayoutResolution(
                spec = fallbackProvider(locale),
                usedFallback = true,
                errors = listOf("Layout JSON for '$locale' is missing or blank")
            )
        }
        return when (val parsed = parse(rawJson)) {
            is LayoutLoadResult.Success -> LayoutResolution(
                spec = parsed.spec,
                usedFallback = false
            )
            is LayoutLoadResult.Failure -> LayoutResolution(
                spec = fallbackProvider(locale),
                usedFallback = true,
                errors = parsed.errors
            )
        }
    }

    fun register(spec: JsonLayoutSpec): List<String> {
        val errors = validate(spec)
        if (errors.isEmpty()) {
            registry[spec.code] = spec
            registry[normalizeKey(spec.code)] = spec
        }
        return errors
    }

    fun registerFromJson(rawJson: String): LayoutLoadResult {
        val result = parse(rawJson)
        if (result is LayoutLoadResult.Success) {
            registry[result.spec.code] = result.spec
            registry[normalizeKey(result.spec.code)] = result.spec
        }
        return result
    }

    fun getRegistered(locale: String): JsonLayoutSpec? {
        registry[locale]?.let { return it }
        return registry[normalizeKey(locale)]
    }

    fun clearRegistry() {
        registry.clear()
    }

    fun loadFromAssetReader(
        assetNames: List<String>,
        readAsset: (String) -> String?
    ): Map<String, LayoutLoadResult> {
        val results = linkedMapOf<String, LayoutLoadResult>()
        for (name in assetNames.sorted()) {
            if (!name.endsWith(".json")) continue
            val content = readAsset("$ASSETS_DIR/$name")
            results[name] = if (content == null) {
                failure("Could not read asset '$ASSETS_DIR/$name'")
            } else {
                registerFromJson(content)
            }
        }
        return results
    }

    fun loadFromDirectory(dir: File): Map<String, LayoutLoadResult> {
        if (!dir.isDirectory) return emptyMap()
        val files = dir.listFiles { file -> file.isFile && file.extension == "json" }
            ?.sortedBy { it.name }
            .orEmpty()
        val results = linkedMapOf<String, LayoutLoadResult>()
        for (file in files) {
            results[file.name] = registerFromJson(file.readText(Charsets.UTF_8))
        }
        return results
    }

    fun toLetterRows(spec: JsonLayoutSpec, showExtendedRows: Boolean): List<List<KeySpec>> {
        val primaryRows = if (showExtendedRows && spec.extendedRows != null) {
            spec.extendedRows
        } else {
            spec.rows
        }
        return primaryRows + listOf(spec.bottomRow)
    }

}
