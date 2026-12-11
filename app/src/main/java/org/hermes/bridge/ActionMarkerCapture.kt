package org.hermes.bridge

import java.util.Locale

/**
 * Extracts only allowlisted Odin action markers from visible accessibility text.
 * Search bounded adjacent-fragment windows, retaining fragment boundaries as whitespace.
 */
internal fun findActionMarkerAcrossFragments(
    fragments: Iterable<String>,
    maxChars: Int
): String? {
    if (maxChars <= 0) return null
    val parts = fragments.toList()
    val markerPattern = Regex(
        """(?:\[\s*\[\s*)?(?:O\s*D\s*I\s*N\s*_\s*A\s*C\s*T\s*I\s*O\s*N\s*:|H\s*E\s*R\s*M\s*E\s*S\s*_\s*A\s*C\s*T\s*I\s*O\s*N\s*:)\s*""" +
            """(${OdinToolRegistry.spacedToolPattern()})\s*""" +
            """I\s*D\s*=\s*([A-Za-z0-9_-](?:\s*[A-Za-z0-9_-]){0,63})(?=\s+T\s*A\s*R\s*G\s*E*T\s*=|\s*\]\]|$)""" +
            """(?:\s+T\s*A\s*R\s*G\s*E*T\s*=\s*([A-Za-z0-9_-](?:\s*[A-Za-z0-9_-]){0,63}))?(?=\s*\]\]|$)""" +
            """\s*(?:\]\])?""",
        RegexOption.IGNORE_CASE
    )

    // Prefer the largest bounded window so split IDs and target fields are complete.
    // The marker grammar's explicit target/closing boundaries prevent field merging.
    for (start in parts.indices) {
        val endLimit = minOf(parts.size, start + 8)
        for (end in endLimit - 1 downTo start) {
            val window = buildString {
                for (index in start..end) {
                    if (isNotEmpty()) append(' ')
                    append(parts[index])
                    if (length >= maxChars) break
                }
            }.take(maxChars)
            val match = markerPattern.find(window) ?: continue
            val tool = match.groupValues[1].filterNot { it.isWhitespace() }.uppercase(Locale.ROOT)
            val id = match.groupValues[2].filterNot { it.isWhitespace() }
            val target = match.groupValues.getOrNull(3).orEmpty().filterNot { it.isWhitespace() }
            if (tool.isBlank() || id.isBlank()) continue
            return buildString {
                append("ODIN_ACTION: ").append(tool).append(" id=").append(id)
                if (target.isNotBlank()) append(" target=").append(target)
            }
        }
    }
    return null
}
