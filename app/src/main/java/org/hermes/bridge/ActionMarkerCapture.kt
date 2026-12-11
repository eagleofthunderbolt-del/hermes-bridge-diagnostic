package org.hermes.bridge

import java.util.Locale

/**
 * Extracts only allowlisted Odin action markers from visible accessibility text.
 *
 * ChatGPT can split a rendered marker across several accessibility nodes. Search
 * bounded adjacent-fragment windows, retaining fragment boundaries as whitespace.
 * The pattern tolerates whitespace inside split tokens but requires a real token
 * boundary between the action ID and optional target ID.
 */
internal fun findActionMarkerAcrossFragments(
    fragments: Iterable<String>,
    maxChars: Int
): String? {
    if (maxChars <= 0) return null
    val parts = fragments.toList()
    val markerPattern = Regex(
        """(?:\[\s*\[\s*)?(?:O\s*D\s*I\s*N\s*_\s*A\s*C\s*T\s*I\s*O\s*N\s*:|H\s*E\s*R\s*M\s*E\s*S\s*_\s*A\s*C\s*T\s*I\s*O\s*N\s*:)\s*""" +
            """(D\s*E\s*V\s*I\s*C\s*E\s*_\s*T\s*I\s*M\s*E|D\s*E\s*V\s*I\s*C\s*E\s*_\s*S\s*T\s*A\s*T\s*U\s*S|D\s*I\s*A\s*G\s*N\s*O\s*S\s*T\s*I\s*C\s*S|U\s*P\s*D\s*A\s*T\s*E\s*_\s*S\s*E\s*L\s*F|C\s*O\s*N\s*F\s*I\s*R\s*M\s*_\s*N\s*O\s*T\s*_\s*S\s*E\s*N\s*T)\s*""" +
            """I\s*D\s*=\s*([A-Za-z0-9_-](?:\s*[A-Za-z0-9_-]){0,63})(?=\s|\]\]|$)""" +
            """(?:\s+T\s*A\s*R\s*G\s*E\s*T\s*=\s*([A-Za-z0-9_-](?:\s*[A-Za-z0-9_-]){0,63}))?""",
        RegexOption.IGNORE_CASE
    )

    // A small window prevents unrelated distant messages from being joined into
    // a synthetic command while still allowing the marker to span several nodes.
    for (start in parts.indices) {
        val window = buildString {
            val end = minOf(parts.size, start + 8)
            for (index in start until end) {
                if (isNotEmpty()) append(' ')
                append(parts[index])
                if (length >= maxChars) break
            }
        }.take(maxChars)
        val match = markerPattern.find(window) ?: continue
        val tool = match.groupValues[1].filterNot { it.isWhitespace() }.uppercase(Locale.ROOT)
        val id = match.groupValues[2].filterNot { it.isWhitespace() }
        val target = match.groupValues.getOrNull(3).orEmpty()
            .filterNot { it.isWhitespace() }
        if (tool.isBlank() || id.isBlank()) continue
        return buildString {
            append("ODIN_ACTION: ").append(tool).append(" id=").append(id)
            if (target.isNotBlank()) append(" target=").append(target)
        }
    }
    return null
}
