package org.hermes.bridge

/** Explicit allowlist and parser for device-side ODIN actions.
 * This registry describes valid calls; it does not grant execution permission.
 * Existing lifecycle, pending-action, permission, and draft safeguards remain authoritative.
 */
internal enum class OdinTool(val category: Category) {
    DEVICE_TIME(Category.READ_ONLY),
    DEVICE_STATUS(Category.READ_ONLY),
    DIAGNOSTICS(Category.READ_ONLY),
    UPDATE_SELF(Category.UPDATE),
    CONFIRM_NOT_SENT(Category.RECOVERY),
    ODIN_SHOUT(Category.AUTOMATION);

    internal enum class Category { READ_ONLY, UPDATE, RECOVERY, AUTOMATION }
}

internal data class OdinToolCall(
    val tool: OdinTool,
    val requestId: String,
    val targetId: String?
)

internal object OdinToolRegistry {
    private val actionPattern = Regex(
        """(?:\[\[ODIN_ACTION:\s*|(?:HERMES|ODIN)_ACTION:\s*)""" +
            "(" + OdinTool.values().joinToString("|") { it.name } + ")" +
            """\s+id=([A-Za-z0-9_-]{1,64})(?![A-Za-z0-9_.-])(?:\s+target=([A-Za-z0-9_-]{1,64})(?![A-Za-z0-9_.-]))?(?!\s+target=)(?:\s*\]\])?"""
    )

    fun parse(text: String): OdinToolCall? {
        val match = actionPattern.find(text) ?: return null
        val tool = runCatching { OdinTool.valueOf(match.groupValues[1]) }.getOrNull()
            ?: return null
        val requestId = match.groupValues[2]
        if (requestId.isBlank()) return null
        return OdinToolCall(tool, requestId, match.groupValues.getOrNull(3)?.ifBlank { null })
    }

    /** Regex fragment that tolerates whitespace inserted inside split tool names. */
    fun spacedToolPattern(): String = OdinTool.values().joinToString("|") { token ->
        token.name.map { Regex.escape(it.toString()) }.joinToString("\\s*")
    }
}
