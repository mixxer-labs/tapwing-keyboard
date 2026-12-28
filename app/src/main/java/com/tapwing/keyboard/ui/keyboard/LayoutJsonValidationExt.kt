// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import org.json.JSONArray
import org.json.JSONObject

internal fun LayoutJsonLoader.normalizeKey(raw: String): String = raw.trim().replace('-', '_').lowercase()

internal fun LayoutJsonLoader.failure(message: String): LayoutLoadResult.Failure =
    LayoutLoadResult.Failure(reason = message, errors = listOf(message))

internal fun LayoutJsonLoader.validateLetterRows(
    rows: List<List<KeySpec>>,
    fieldName: String,
    errors: MutableList<String>
) {
    if (rows.size < MIN_LETTER_ROWS) {
        errors.add("$fieldName must contain at least $MIN_LETTER_ROWS rows, got ${rows.size}")
    }
    val presentActions = mutableSetOf<KeyActionType>()
    rows.forEachIndexed { rowIndex, row ->
        if (row.isEmpty()) {
            errors.add("$fieldName[$rowIndex] must not be empty")
            return@forEachIndexed
        }
        row.forEachIndexed { keyIndex, key ->
            validateKey(key, "$fieldName[$rowIndex][$keyIndex]", errors)
            presentActions.add(key.type)
        }
    }
    for (required in REQUIRED_LETTER_ACTIONS) {
        if (required !in presentActions) {
            errors.add("$fieldName is missing required action key $required")
        }
    }
}

internal fun LayoutJsonLoader.validateBottomRow(bottomRow: List<KeySpec>, errors: MutableList<String>) {
    if (bottomRow.size < MIN_BOTTOM_ROW_KEYS) {
        errors.add("bottomRow must contain at least $MIN_BOTTOM_ROW_KEYS keys, got ${bottomRow.size}")
    }
    val presentActions = mutableSetOf<KeyActionType>()
    bottomRow.forEachIndexed { keyIndex, key ->
        validateKey(key, "bottomRow[$keyIndex]", errors)
        presentActions.add(key.type)
    }
    for (required in REQUIRED_BOTTOM_ACTIONS) {
        if (required !in presentActions) {
            errors.add("bottomRow is missing required action key $required")
        }
    }
}

internal fun LayoutJsonLoader.validateKey(key: KeySpec, path: String, errors: MutableList<String>) {
    if (key.label.isBlank()) {
        errors.add("$path.label must not be empty or blank")
    }
    if (key.output.isEmpty()) {
        errors.add("$path.output must not be empty")
    } else if (key.type != KeyActionType.SPACE && key.output.isBlank()) {
        errors.add("$path.output must not be blank for non-SPACE key type ${key.type}")
    }
    val hint = key.hint
    if (hint != null && hint.isBlank()) {
        errors.add("$path.hint must not be blank")
    }
    if (!key.weight.isFinite() || key.weight < MIN_KEY_WEIGHT || key.weight > MAX_KEY_WEIGHT) {
        errors.add("$path.weight must be between $MIN_KEY_WEIGHT and $MAX_KEY_WEIGHT, got ${key.weight}")
    }
    validateDistinctNonBlankList(key.alternates, "$path.alternates", errors)
}

internal fun LayoutJsonLoader.validateRowWeightBalance(
    rowTotals: List<Pair<String, Float>>,
    scope: String,
    errors: MutableList<String>
) {
    if (rowTotals.isEmpty()) return
    for ((label, total) in rowTotals) {
        if (!total.isFinite() || total < MIN_ROW_WEIGHT_TOTAL) {
            errors.add("$label total weight must be >= $MIN_ROW_WEIGHT_TOTAL, got $total")
        }
    }
    val positiveTotals = rowTotals.map { it.second }.filter { it.isFinite() && it > 0f }
    if (positiveTotals.size >= 2) {
        val minTotal = positiveTotals.min()
        val maxTotal = positiveTotals.max()
        if (maxTotal > minTotal * MAX_ROW_WEIGHT_RATIO) {
            errors.add(
                "$scope row weights are unbalanced: min=$minTotal, max=$maxTotal (ratio > $MAX_ROW_WEIGHT_RATIO)"
            )
        }
    }
}

internal fun LayoutJsonLoader.validateOptionalNonBlank(value: String?, fieldName: String, errors: MutableList<String>) {
    if (value != null && value.isBlank()) {
        errors.add("$fieldName must not be blank")
    }
}

internal fun LayoutJsonLoader.validateDistinctNonBlankList(
    values: List<String>,
    fieldName: String,
    errors: MutableList<String>
) {
    val seen = mutableSetOf<String>()
    values.forEachIndexed { idx, value ->
        if (value.isBlank()) {
            errors.add("$fieldName[$idx] must not be empty or blank")
        } else if (!seen.add(value)) {
            errors.add("$fieldName contains duplicate value '$value'")
        }
    }
}

internal fun LayoutJsonLoader.checkUnknownFields(
    obj: JSONObject,
    allowed: Set<String>,
    path: String,
    errors: MutableList<String>
) {
    val keys = obj.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        if (key !in allowed) {
            errors.add("$path contains unknown field '$key'")
        }
    }
}

internal fun LayoutJsonLoader.readRequiredInt(obj: JSONObject, field: String, errors: MutableList<String>): Int? {
    if (!obj.has(field) || obj.isNull(field)) {
        errors.add("$field is required")
        return null
    }
    val raw = obj.get(field)
    return when (raw) {
        is Int -> raw
        is Long -> if (raw in Int.MIN_VALUE..Int.MAX_VALUE) raw.toInt() else {
            errors.add("$field is out of Int range")
            null
        }
        else -> {
            errors.add("$field must be an integer")
            null
        }
    }
}

internal fun LayoutJsonLoader.readRequiredNonBlankString(
    obj: JSONObject,
    field: String,
    errors: MutableList<String>
): String? {
    if (!obj.has(field) || obj.isNull(field)) {
        errors.add("$field is required")
        return null
    }
    val raw = obj.get(field)
    if (raw !is String) {
        errors.add("$field must be a string")
        return null
    }
    if (raw.isBlank()) {
        errors.add("$field must not be blank")
        return null
    }
    return raw
}

internal fun LayoutJsonLoader.readOptionalNonBlankString(
    obj: JSONObject,
    field: String,
    errors: MutableList<String>
): String? {
    if (!obj.has(field) || obj.isNull(field)) return null
    val raw = obj.get(field)
    if (raw !is String) {
        errors.add("$field must be a string")
        return null
    }
    if (raw.isBlank()) {
        errors.add("$field must not be blank")
        return null
    }
    return raw
}

internal fun LayoutJsonLoader.readOptionalBoolean(
    obj: JSONObject,
    field: String,
    defaultValue: Boolean,
    errors: MutableList<String>
): Boolean {
    if (!obj.has(field) || obj.isNull(field)) return defaultValue
    val raw = obj.get(field)
    if (raw !is Boolean) {
        errors.add("$field must be a boolean")
        return defaultValue
    }
    return raw
}

internal fun LayoutJsonLoader.readNullableBoolean(
    obj: JSONObject,
    field: String,
    errors: MutableList<String>
): Boolean? {
    if (!obj.has(field) || obj.isNull(field)) return null
    val raw = obj.get(field)
    if (raw !is Boolean) {
        errors.add("$field must be a boolean")
        return null
    }
    return raw
}

internal fun LayoutJsonLoader.readOptionalStringList(
    obj: JSONObject,
    field: String,
    path: String,
    errors: MutableList<String>
): List<String> {
    if (!obj.has(field) || obj.isNull(field)) return emptyList()
    val raw = obj.get(field)
    if (raw !is JSONArray) {
        errors.add("$path.$field must be an array of strings")
        return emptyList()
    }
    val result = mutableListOf<String>()
    for (i in 0 until raw.length()) {
        val item = raw.get(i)
        if (item !is String) {
            errors.add("$path.$field[$i] must be a string")
        } else {
            result.add(item)
        }
    }
    return result
}

internal fun LayoutJsonLoader.readKeyRows(
    root: JSONObject,
    field: String,
    required: Boolean,
    errors: MutableList<String>
): List<List<KeySpec>>? {
    if (!root.has(field) || root.isNull(field)) {
        if (required) errors.add("$field is required")
        return null
    }
    val rawRows = root.get(field)
    if (rawRows !is JSONArray) {
        errors.add("$field must be an array of rows")
        return null
    }
    val rows = mutableListOf<List<KeySpec>>()
    for (r in 0 until rawRows.length()) {
        val rawRow = rawRows.get(r)
        if (rawRow !is JSONArray) {
            errors.add("$field[$r] must be an array of keys")
            continue
        }
        rows.add(parseKeyArray(rawRow, "$field[$r]", errors))
    }
    return rows
}

internal fun LayoutJsonLoader.readKeyRow(
    root: JSONObject,
    field: String,
    required: Boolean,
    errors: MutableList<String>
): List<KeySpec>? {
    if (!root.has(field) || root.isNull(field)) {
        if (required) errors.add("$field is required")
        return null
    }
    val rawRow = root.get(field)
    if (rawRow !is JSONArray) {
        errors.add("$field must be an array of keys")
        return null
    }
    return parseKeyArray(rawRow, field, errors)
}

internal fun LayoutJsonLoader.parseKeyArray(
    rawRow: JSONArray,
    path: String,
    errors: MutableList<String>
): List<KeySpec> {
    val keys = mutableListOf<KeySpec>()
    for (i in 0 until rawRow.length()) {
        val rawKey = rawRow.get(i)
        val keyPath = "$path[$i]"
        if (rawKey !is JSONObject) {
            errors.add("$keyPath must be an object")
            continue
        }
        parseKeyObject(rawKey, keyPath, errors)?.let { keys.add(it) }
    }
    return keys
}

internal fun LayoutJsonLoader.parseKeyObject(
    obj: JSONObject,
    path: String,
    errors: MutableList<String>
): KeySpec? {
    checkUnknownFields(obj, allowedKeyFields, path, errors)

    val label = if (!obj.has("label") || obj.isNull("label")) {
        errors.add("$path.label is required")
        return null
    } else {
        val raw = obj.get("label")
        if (raw !is String) {
            errors.add("$path.label must be a string")
            return null
        }
        raw
    }

    val output = if (!obj.has("output") || obj.isNull("output")) {
        label
    } else {
        val raw = obj.get("output")
        if (raw !is String) {
            errors.add("$path.output must be a string")
            label
        } else {
            raw
        }
    }

    val hint = if (!obj.has("hint") || obj.isNull("hint")) {
        null
    } else {
        val raw = obj.get("hint")
        if (raw !is String) {
            errors.add("$path.hint must be a string")
            null
        } else {
            raw
        }
    }

    val weight = if (!obj.has("weight") || obj.isNull("weight")) {
        1f
    } else {
        val raw = obj.get("weight")
        if (raw !is Number) {
            errors.add("$path.weight must be a number")
            1f
        } else {
            raw.toFloat()
        }
    }

    val type = if (!obj.has("type") || obj.isNull("type")) {
        KeyActionType.CHAR
    } else {
        val raw = obj.get("type")
        if (raw !is String) {
            errors.add("$path.type must be a string")
            KeyActionType.CHAR
        } else {
            keyActionByName[raw] ?: run {
                errors.add("$path.type '$raw' is not a valid KeyActionType")
                KeyActionType.CHAR
            }
        }
    }

    val alternates = readOptionalStringList(obj, "alternates", path, errors)

    return KeySpec(
        label = label,
        output = output,
        hint = hint,
        weight = weight,
        type = type,
        alternates = alternates
    )
}
