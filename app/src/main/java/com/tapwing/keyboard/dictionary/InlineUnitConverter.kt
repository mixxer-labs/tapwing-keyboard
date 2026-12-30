// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

/**
 * Pure offline unit converter for the keyboard suggestion strip (zero network, zero latency).
 * Matches trailing queries such as:
 * - "250 km in mi" -> "155,34 mi" (DE) / "155.34 mi" (EN)
 * - "100 kg to lb" -> "220,46 lb" / "220.46 lb"
 * - "30 c in f" / "86°F in C" -> "86 °F" / "30 °C"
 * - "120 km/h in mph" -> "74,56 mph"
 * - "2 gb in mb" -> "2000 MB"
 */
object InlineUnitConverter {

    private enum class Category { LENGTH, MASS, VOLUME, SPEED, DATA, PRESSURE, POWER, TEMPERATURE }

    private data class UnitDef(
        val category: Category,
        val displayLabel: String,
        val toBaseFactor: Double = 1.0
    )

    private val units: Map<String, UnitDef> = mapOf(
        // Length (base: meter)
        "mm" to UnitDef(Category.LENGTH, "mm", 0.001),
        "cm" to UnitDef(Category.LENGTH, "cm", 0.01),
        "m" to UnitDef(Category.LENGTH, "m", 1.0),
        "km" to UnitDef(Category.LENGTH, "km", 1000.0),
        "in" to UnitDef(Category.LENGTH, "in", 0.0254),
        "inch" to UnitDef(Category.LENGTH, "in", 0.0254),
        "ft" to UnitDef(Category.LENGTH, "ft", 0.3048),
        "yd" to UnitDef(Category.LENGTH, "yd", 0.9144),
        "mi" to UnitDef(Category.LENGTH, "mi", 1609.344),
        // Mass (base: gram)
        "g" to UnitDef(Category.MASS, "g", 1.0),
        "kg" to UnitDef(Category.MASS, "kg", 1000.0),
        "oz" to UnitDef(Category.MASS, "oz", 28.349523125),
        "lb" to UnitDef(Category.MASS, "lb", 453.59237),
        "lbs" to UnitDef(Category.MASS, "lb", 453.59237),
        // Volume (base: milliliter)
        "ml" to UnitDef(Category.VOLUME, "ml", 1.0),
        "l" to UnitDef(Category.VOLUME, "L", 1000.0),
        "floz" to UnitDef(Category.VOLUME, "fl oz", 29.5735295625),
        "cup" to UnitDef(Category.VOLUME, "cup", 236.5882365),
        "cups" to UnitDef(Category.VOLUME, "cups", 236.5882365),
        "gal" to UnitDef(Category.VOLUME, "gal", 3785.411784),
        // Speed (base: m/s)
        "km/h" to UnitDef(Category.SPEED, "km/h", 1.0 / 3.6),
        "kmh" to UnitDef(Category.SPEED, "km/h", 1.0 / 3.6),
        "mph" to UnitDef(Category.SPEED, "mph", 0.44704),
        "m/s" to UnitDef(Category.SPEED, "m/s", 1.0),
        // Data (decimal SI, base: MB)
        "kb" to UnitDef(Category.DATA, "KB", 0.001),
        "mb" to UnitDef(Category.DATA, "MB", 1.0),
        "gb" to UnitDef(Category.DATA, "GB", 1000.0),
        "tb" to UnitDef(Category.DATA, "TB", 1_000_000.0),
        // Pressure (base: bar)
        "bar" to UnitDef(Category.PRESSURE, "bar", 1.0),
        "psi" to UnitDef(Category.PRESSURE, "psi", 0.06894757293168),
        "kpa" to UnitDef(Category.PRESSURE, "kPa", 0.01),
        // Power (base: kW)
        "kw" to UnitDef(Category.POWER, "kW", 1.0),
        "ps" to UnitDef(Category.POWER, "PS", 0.73549875),
        "hp" to UnitDef(Category.POWER, "hp", 0.745699872),
        // Temperature
        "c" to UnitDef(Category.TEMPERATURE, "°C"),
        "°c" to UnitDef(Category.TEMPERATURE, "°C"),
        "celsius" to UnitDef(Category.TEMPERATURE, "°C"),
        "f" to UnitDef(Category.TEMPERATURE, "°F"),
        "°f" to UnitDef(Category.TEMPERATURE, "°F"),
        "fahrenheit" to UnitDef(Category.TEMPERATURE, "°F"),
        "k" to UnitDef(Category.TEMPERATURE, "K"),
        "kelvin" to UnitDef(Category.TEMPERATURE, "K")
    )

    private val CONVERSION_REGEX = Regex(
        """(?i)(?:^|\s)(-?\d+(?:[.,]\d+)?)\s*(°?[a-z]+(?:/[a-z]+)?)\s+(?:in|to)\s+(°?[a-z]+(?:/[a-z]+)?)$"""
    )

    fun evaluateTrailingConversion(textBeforeCursor: String, locale: String): MathSuggestion? {
        if (textBeforeCursor.isEmpty() || textBeforeCursor.last().isWhitespace()) return null
        val match = CONVERSION_REGEX.find(textBeforeCursor) ?: return null
        val fullQuery = match.value.trimStart()
        val rawNumber = match.groupValues[1]
        val fromToken = match.groupValues[2].lowercase(Locale.ROOT)
        val toToken = match.groupValues[3].lowercase(Locale.ROOT)

        val fromUnit = units[fromToken] ?: return null
        val toUnit = units[toToken] ?: return null
        if (fromUnit.category != toUnit.category) return null
        if (fromUnit.displayLabel == toUnit.displayLabel) return null

        val value = rawNumber.replace(',', '.').toDoubleOrNull() ?: return null
        if (!value.isFinite()) return null

        val converted = if (fromUnit.category == Category.TEMPERATURE) {
            convertTemperature(value, fromUnit.displayLabel, toUnit.displayLabel) ?: return null
        } else {
            (value * fromUnit.toBaseFactor) / toUnit.toBaseFactor
        }
        if (!converted.isFinite() || abs(converted) > 1e15) return null

        val usesComma = KeyboardLocales.specFor(locale).usesCommaDecimal
        val formattedNumber = formatValue(converted, usesComma)
        return MathSuggestion(
            formattedResult = "$formattedNumber ${toUnit.displayLabel}",
            replaceCharCount = fullQuery.length,
            appendEqualsPrefix = false
        )
    }

    private fun convertTemperature(value: Double, from: String, to: String): Double? {
        val celsius = when (from) {
            "°C" -> value
            "°F" -> (value - 32.0) * 5.0 / 9.0
            "K" -> value - 273.15
            else -> return null
        }
        return when (to) {
            "°C" -> celsius
            "°F" -> celsius * 9.0 / 5.0 + 32.0
            "K" -> celsius + 273.15
            else -> null
        }
    }

    private fun formatValue(value: Double, usesCommaDecimal: Boolean): String {
        val symbols = DecimalFormatSymbols(if (usesCommaDecimal) Locale.GERMANY else Locale.US).apply {
            decimalSeparator = if (usesCommaDecimal) ',' else '.'
        }
        val cleaned = if (abs(value) < 1e-10) 0.0 else value
        val pattern = if (abs(cleaned) >= 1000.0) "0.##" else "0.##"
        return DecimalFormat(pattern, symbols).format(cleaned)
    }
}
