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
