// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard



/**
 * Pure Kotlin representation of a schema-validated JSON keyboard layout asset
 * stored under `app/src/main/assets/layouts/<code>.json`.
 *
 * Schema v1 fields:
 * - `schemaVersion` (required Int): must equal [LayoutJsonLoader.SUPPORTED_SCHEMA_VERSION].
 * - `code` (required non-blank String): locale or layout code (e.g. `"de"`, `"de_CH"`, `"ar"`).
 * - `variant` (required non-blank String): layout family (e.g. `"qwertz"`, `"qwerty"`, `"azerty"`).
 * - `currency` (required non-blank String): primary currency symbol (e.g. `"€"`, `"$"`, `"CHF"`).
 * - `rtl` (optional Boolean, default `false`): right-to-left script direction flag.
 * - `spaceLabel` (optional non-blank String): defaults to the `SPACE` key label in `bottomRow`.
 * - `bcp47Tag`, `nativeLabel`, `layoutLabel`, `datePattern`, `commaKey` (optional non-blank Strings).
 * - `usesCommaDecimal` (optional Boolean).
 * - `domainAlternates`, `periodAlternates` (optional arrays of distinct non-blank Strings).
 * - `rows` (required): at least 3 non-empty rows of key objects, containing `SHIFT` and `BACKSPACE`.
 * - `extendedRows` (optional): alternate letter rows (e.g. direct umlaut keys) with the same rules.
 * - `bottomRow` (required): at least 3 key objects, containing `SYMBOLS_TOGGLE`, `SPACE`, `PERIOD`, `ENTER`.
 */
data class JsonLayoutSpec(
    val schemaVersion: Int,
    val code: String,
    val variant: String,
    val spaceLabel: String,
    val currency: String,
    val rtl: Boolean = false,
    val bcp47Tag: String? = null,
    val nativeLabel: String? = null,
    val layoutLabel: String? = null,
    val datePattern: String? = null,
    val usesCommaDecimal: Boolean? = null,
    val domainAlternates: List<String> = emptyList(),
    val commaKey: String? = null,
    val periodAlternates: List<String> = emptyList(),
    val rows: List<List<KeySpec>>,
    val extendedRows: List<List<KeySpec>>? = null,
    val bottomRow: List<KeySpec>
)

sealed class LayoutLoadResult {
    data class Success(val spec: JsonLayoutSpec) : LayoutLoadResult()
    data class Failure(val reason: String, val errors: List<String>) : LayoutLoadResult()
}

data class LayoutResolution(
    val spec: JsonLayoutSpec,
    val usedFallback: Boolean,
    val errors: List<String> = emptyList()
)

/**
 * Pure Kotlin, JVM-testable JSON keyboard layout parser, schema validator, and
 * in-memory registry with fallback to built-in DE/EN specs.
 *
 * Intentionally carries no Android imports so layout assets and error paths
 * can be validated directly in JVM unit tests.
 */
