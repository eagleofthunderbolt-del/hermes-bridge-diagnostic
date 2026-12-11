package org.hermes.bridge

import java.util.Locale

/**
 * Extracts only allowlisted Odin action markers from visible accessibility text.
 *
 * ChatGPT can split a single rendered marker across several accessibility nodes.
 * Whitespace is removed only in this transient search stream, then a strict
 * allowlist/id pattern reconstructs a canonical marker for the existing parser.
 * The caller supplies only visible, non-editable fragments and a hard size limit.
 */
internal fun findActionMarkerAcrossFragments(
    fragments: Iterable<String>,
    maxChars: Int
): String? {
    if (maxChars <= 0) return null
    val compact = buildString {
        for (fragment in fragments) {
            for (character in fragment) {
                if (!character.isWhitespace()) append(character)
                if (length >= maxChars) break
            }
            if (length >= maxChars) break
        }
    }
    val match = Regex(
        "(?:\\[\\[)?(?:ODIN_ACTION:|HERMES_ACTION:)" +
            "(DEVICE_TIME|DEVICE_STATUS|DIAGNOSTICS|UPDATE_SELF|CONFIRM_NOT_SENT)" +
            "id=([A-Za-z0-9_-]{1,64})(?:target=([A-Za-z0-9_-]{1,64}))?(?:\\]\\])?",
        RegexOption.IGNORE_CASE
    ).find(compact) ?: return null

    val tool = match.groupValues[1].uppercase(Locale.ROOT)
    val id = match.groupValues[2]
    val target = match.groupValues.getOrNull(3).orEmpty()
    return buildString {
        append("ODIN_ACTION: ").append(tool).append(" id=").append(id)
        if (target.isNotBlank()) append(" target=").append(target)
    }
}
