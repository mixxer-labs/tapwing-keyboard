// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

/**
 * High-precision DACH-Denglisch phonetic repair for bilingual DE+EN dictation.
 *
 * Active **only** when `multilingual == true`. Every rule is word-boundary anchored
 * (and context-guarded where ambiguous) so legitimate German words like *kalt*, *Kohle*,
 * *Miete*, *Fall*, *Brand*, or *Regie* are never altered.
 */
object CodeSwitchLexiconRepair {

    private data class RepairRule(
        val regex: Regex,
        val replacement: String
    )

    private val CONTEXT_CALL_REGEX = Regex(
        """\b(im|in\s+dem|den|einen|einem|zum|nach\s+dem|beim|vor\s+dem)\s+(?:käll|koll|kahl)\b""",
        RegexOption.IGNORE_CASE
    )

    private val RULES: List<RepairRule> = listOf(
        RepairRule(Regex("""\b(?:mieting|miting|mietin)\b""", RegexOption.IGNORE_CASE), "Meeting"),
        RepairRule(Regex("""\b(?:mietings|mitings)\b""", RegexOption.IGNORE_CASE), "Meetings"),
        RepairRule(Regex("""\b(?:dedlein|dädlain|dedlain|dädlein)\b""", RegexOption.IGNORE_CASE), "Deadline"),
        RepairRule(Regex("""\b(?:feadback|fiedbäck|fidbäck|fiedbeck)\b""", RegexOption.IGNORE_CASE), "Feedback"),
        RepairRule(Regex("""\b(?:abgedatet|upgedäitet|abgedäitet)\b""", RegexOption.IGNORE_CASE), "upgedatet"),
        RepairRule(Regex("""\b(?:kommittet|kommitet|komittet)\b""", RegexOption.IGNORE_CASE), "committet"),
        RepairRule(Regex("""\b(?:gemörtscht|gemörscht|gemergt)\b""", RegexOption.IGNORE_CASE), "gemerged"),
        RepairRule(Regex("""\b(?:bäklock|bäcklog|bäkklog|becklog)\b""", RegexOption.IGNORE_CASE), "Backlog"),
        RepairRule(Regex("""\b(?:scheduelen|skedjulen|schedjulen)\b""", RegexOption.IGNORE_CASE), "schedulen"),
        RepairRule(Regex("""\b(?:riwju|riwiew|rewiu|riwiu)\b""", RegexOption.IGNORE_CASE), "Review"),
        RepairRule(Regex("""\b(?:diploiment|diplojment|deploiment)\b""", RegexOption.IGNORE_CASE), "Deployment"),
        RepairRule(Regex("""\b(?:stäking|stätsching|städsching|steidsching)\b""", RegexOption.IGNORE_CASE), "Staging"),
        RepairRule(Regex("""\b(?:pulrikwest|pullrikwest|pull\s+rekwest)\b""", RegexOption.IGNORE_CASE), "Pull Request"),
        RepairRule(Regex("""\b(?:bränch|bräntsch|brentsch)\b""", RegexOption.IGNORE_CASE), "Branch"),
        RepairRule(Regex("""\b(?:ischu|ischju)\b""", RegexOption.IGNORE_CASE), "Issue"),
        RepairRule(Regex("""\b(?:standap|ständap|stendap)\b""", RegexOption.IGNORE_CASE), "Standup")
    )

    private val TECH_SPRINT_CONTEXT = Regex(
        """\b(im|diesem|nächsten|letzten|aktuellen|neuen|unserem|den|der)\s+sprint\b""",
        RegexOption.IGNORE_CASE
    )

    fun repair(text: String, multilingual: Boolean): String {
        if (!multilingual || text.isEmpty()) return text
        var out = CONTEXT_CALL_REGEX.replace(text) { m ->
            "${m.groupValues[1]} Call"
        }
        out = TECH_SPRINT_CONTEXT.replace(out) { m ->
            "${m.groupValues[1]} Sprint"
        }
        for (rule in RULES) {
            out = rule.regex.replace(out, rule.replacement)
        }
        return out
    }
}
