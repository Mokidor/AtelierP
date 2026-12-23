package com.mokidor.atelierp.domain.parser

/**
 * Character-by-character fault-tolerant JSON sanitizer that repairs non-standard JavaScript
 * literals (`undefined`, `NaN`, `-Infinity`, `Infinity`) and trailing commas outside JSON
 * string literals, while leaving content inside `"..."` strings completely untouched.
 */
object JsonSanitizer {

    private val nonStandardTokens = listOf("undefined", "NaN", "-Infinity", "Infinity")

    /**
     * Converts non-standard JSON text (such as ComfyUI / discovery `meta.comfy` blobs
     * containing `"workflow": undefined`, `NaN`, `Infinity`, `-Infinity`, or trailing commas)
     * into standards-compliant JSON.
     */
    fun sanitizeNonStandardJson(raw: String): String {
        if (raw.isEmpty()) return raw
        val replacedLiterals = replaceNonStandardValueLiterals(raw)
        return stripTrailingCommas(replacedLiterals)
    }

    private fun replaceNonStandardValueLiterals(raw: String): String {
        val len = raw.length
        val out = StringBuilder(len)
        var i = 0
        var lastSignificant = '\u0000'

        while (i < len) {
            val ch = raw[i]
            if (ch == '"') {
                val end = copyStringLiteral(raw, i, out)
                lastSignificant = '"'
                i = end
                continue
            }

            if (isValueStartContext(lastSignificant)) {
                val matchedToken = matchNonStandardToken(raw, i)
                if (matchedToken != null) {
                    out.append("null")
                    lastSignificant = 'l'
                    i += matchedToken.length
                    continue
                }
            }

            out.append(ch)
            if (!ch.isWhitespace()) {
                lastSignificant = ch
            }
            i++
        }

        return out.toString()
    }

    private fun stripTrailingCommas(raw: String): String {
        val len = raw.length
        val out = StringBuilder(len)
        var i = 0

        while (i < len) {
            val ch = raw[i]
            if (ch == '"') {
                i = copyStringLiteral(raw, i, out)
                continue
            }
            if (ch == ',') {
                var lookAhead = i + 1
                while (lookAhead < len && raw[lookAhead].isWhitespace()) {
                    lookAhead++
                }
                if (lookAhead < len && (raw[lookAhead] == '}' || raw[lookAhead] == ']')) {
                    i++
                    continue
                }
            }
            out.append(ch)
            i++
        }

        return out.toString()
    }

    private fun copyStringLiteral(raw: String, startQuoteIndex: Int, out: StringBuilder): Int {
        val len = raw.length
        out.append('"')
        var i = startQuoteIndex + 1
        var escaped = false
        while (i < len) {
            val c = raw[i]
            out.append(c)
            if (escaped) {
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == '"') {
                return i + 1
            }
            i++
        }
        return len
    }

    private fun isValueStartContext(lastSignificant: Char): Boolean =
        lastSignificant == '\u0000' ||
            lastSignificant == ':' ||
            lastSignificant == '[' ||
            lastSignificant == ','

    private fun matchNonStandardToken(raw: String, index: Int): String? {
        for (token in nonStandardTokens) {
            if (raw.startsWith(token, startIndex = index)) {
                val afterIndex = index + token.length
                if (afterIndex == raw.length || isValueDelimiter(raw[afterIndex])) {
                    return token
                }
            }
        }
        return null
    }

    private fun isValueDelimiter(ch: Char): Boolean =
        ch == ',' || ch == '}' || ch == ']' || ch.isWhitespace()
}

/**
 * Result of capping a prompt row's `workflowApiJson` + `workflowUiJson` pair against
 * Room / Android `CursorWindow`'s 2 MB UTF-8 byte row limit.
 */
data class CappedWorkflowJson(
    val workflowApiJson: String?,
    val workflowUiJson: String?,
    val droppedApi: Boolean = false,
    val droppedUi: Boolean = false,
) {
    val anyDropped: Boolean
        get() = droppedApi || droppedUi

    val warningNotice: String?
        get() = when {
            !anyDropped -> null
            droppedUi && !droppedApi && workflowApiJson != null ->
                "${WorkflowStorageGuard.WORKFLOW_TOO_LARGE_NOTICE}（已保留可执行 API 工作流）"
            else -> WorkflowStorageGuard.WORKFLOW_TOO_LARGE_NOTICE
        }
}

/**
 * Guards persisted workflow JSON columns against exceeding Room / Android `CursorWindow`
 * 2 MB row size limits (`SQLiteBlobTooBigException`), counting actual UTF-8 byte length across
 * BOTH `workflowApiJson` and `workflowUiJson` combined.
 */
object WorkflowStorageGuard {
    const val MAX_COMBINED_WORKFLOW_UTF8_BYTES: Int = 900_000
    const val MAX_STORED_WORKFLOW_CHARS: Int = 512_000
    const val WORKFLOW_TOO_LARGE_NOTICE: String = "工作流过大，未保存"

    /**
     * Computes exact UTF-8 encoded byte length in O(N) without allocating a `ByteArray`.
     */
    fun utf8ByteLength(text: String): Int {
        var total = 0
        var i = 0
        val len = text.length
        while (i < len) {
            val c = text[i].code
            when {
                c < 0x80 -> {
                    total += 1
                    i += 1
                }
                c < 0x800 -> {
                    total += 2
                    i += 1
                }
                c in 0xD800..0xDBFF && i + 1 < len && text[i + 1].code in 0xDC00..0xDFFF -> {
                    total += 4
                    i += 2
                }
                else -> {
                    total += 3
                    i += 1
                }
            }
        }
        return total
    }

    /**
     * Caps a single workflow JSON column against [maxUtf8Bytes] (defaults to
     * [MAX_COMBINED_WORKFLOW_UTF8_BYTES]). Prefer [capPair] when saving both API and UI columns
     * into the same Room row.
     */
    fun capOrNull(
        json: String?,
        maxUtf8Bytes: Int = MAX_COMBINED_WORKFLOW_UTF8_BYTES,
    ): String? {
        val trimmed = json?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (utf8ByteLength(trimmed) <= maxUtf8Bytes) trimmed else null
    }

    /**
     * Caps the combined UTF-8 byte size of [apiJson] + [uiJson] to [maxCombinedUtf8Bytes]
     * (default `900_000` bytes ≈ 900 KB) so the full Room row stays well below Android's 2 MB
     * `CursorWindow` limit even alongside `resourcesJson`, prompts, and notes.
     *
     * When the combined size exceeds the budget, drops the larger column first (preferring to
     * preserve the executable [apiJson] on a tie). Drops both if neither fits individually.
     */
    fun capPair(
        apiJson: String?,
        uiJson: String?,
        maxCombinedUtf8Bytes: Int = MAX_COMBINED_WORKFLOW_UTF8_BYTES,
    ): CappedWorkflowJson {
        val cleanApi = apiJson?.trim()?.takeIf { it.isNotEmpty() }
        val cleanUi = uiJson?.trim()?.takeIf { it.isNotEmpty() }

        val apiBytes = cleanApi?.let(::utf8ByteLength) ?: 0
        val uiBytes = cleanUi?.let(::utf8ByteLength) ?: 0

        if (apiBytes + uiBytes <= maxCombinedUtf8Bytes) {
            return CappedWorkflowJson(
                workflowApiJson = cleanApi,
                workflowUiJson = cleanUi,
                droppedApi = false,
                droppedUi = false,
            )
        }

        val dropUiFirst = uiBytes >= apiBytes
        return if (dropUiFirst) {
            if (cleanApi != null && apiBytes <= maxCombinedUtf8Bytes) {
                CappedWorkflowJson(
                    workflowApiJson = cleanApi,
                    workflowUiJson = null,
                    droppedApi = false,
                    droppedUi = cleanUi != null,
                )
            } else {
                CappedWorkflowJson(
                    workflowApiJson = null,
                    workflowUiJson = null,
                    droppedApi = cleanApi != null,
                    droppedUi = cleanUi != null,
                )
            }
        } else {
            if (cleanUi != null && uiBytes <= maxCombinedUtf8Bytes) {
                CappedWorkflowJson(
                    workflowApiJson = null,
                    workflowUiJson = cleanUi,
                    droppedApi = cleanApi != null,
                    droppedUi = false,
                )
            } else {
                CappedWorkflowJson(
                    workflowApiJson = null,
                    workflowUiJson = null,
                    droppedApi = cleanApi != null,
                    droppedUi = cleanUi != null,
                )
            }
        }
    }
}
