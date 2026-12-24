package com.mokidor.atelierp.domain

import com.mokidor.atelierp.data.local.CrashLogStore
import com.mokidor.atelierp.data.local.LocalImageStoreImpl
import com.mokidor.atelierp.data.network.ComfyUiApiClient
import com.mokidor.atelierp.data.repository.DiscoveryRepositoryImpl
import com.mokidor.atelierp.data.repository.PromptRepositoryImpl
import com.mokidor.atelierp.data.sync.ModelDownloadUrlResolver
import com.mokidor.atelierp.data.update.AppUpdateRepositoryImpl
import com.mokidor.atelierp.domain.comfyui.ComfyWorkflowBuilder
import com.mokidor.atelierp.domain.comfyui.ComfyWorkflowPatcher
import com.mokidor.atelierp.domain.comfyui.DiscoveryContentFilterMatcher
import com.mokidor.atelierp.domain.comfyui.DiscoveryUrlBuilder
import com.mokidor.atelierp.domain.comfyui.LoraFuzzyMatcher
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.comfyui.NsfwContentDetector
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.GenerationMode
import com.mokidor.atelierp.domain.model.GenerationRequest
import com.mokidor.atelierp.domain.model.ImageGenreCategories
import com.mokidor.atelierp.domain.model.ImageSearchSyntaxParser
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.parser.ComfyPromptGraphParser
import com.mokidor.atelierp.domain.parser.DeduplicationEngine
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.domain.parser.ParameterTextParser
import com.mokidor.atelierp.domain.parser.WorkflowDependencyExtractor
import com.mokidor.atelierp.ui.discover.DiscoverViewModel
import com.mokidor.atelierp.ui.library.LibraryViewModel
import com.mokidor.atelierp.ui.studio.StudioViewModel
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.regex.Pattern

/**
 * Permanent regression suite preventing Android ART ICU `RegexMatcher` syntax crashes.
 *
 * OpenJDK's desktop JVM `java.util.regex.Pattern` leniently accepts constructs such as
 * unescaped literal `}` outside quantifiers (e.g. `\{\{[A-Z_]+}}`), whereas Android ART's
 * ICU regex engine strictly rejects them at pattern compilation time with
 * `PatternSyntaxException: Syntax error in regexp pattern`.
 */
class AndroidIcuRegexCompatibilityTest {

    @Test
    fun `ComfyWorkflowBuilder substitutes known placeholders and preserves unknown tokens`() {
        val template = """
            {
              "1": {
                "class_type": "CLIPTextEncode",
                "inputs": {
                  "text": "style: {{POSITIVE}} | neg={{NEGATIVE}} | seed={{SEED}} | keep={{UNKNOWN_TOKEN}} | single={NOT_TOKEN} | lower={{lowercase}}"
                }
              },
              "2": {
                "class_type": "KSampler",
                "inputs": {
                  "seed": "{{SEED}}",
                  "steps": "{{STEPS}}",
                  "cfg": "{{CFG}}",
                  "sampler_name": "{{SAMPLER}}",
                  "scheduler": "{{SCHEDULER}}",
                  "denoise": "{{DENOISE}}"
                }
              },
              "3": {
                "class_type": "EmptyLatentImage",
                "inputs": {
                  "width": "{{WIDTH}}",
                  "height": "{{HEIGHT}}",
                  "batch_size": "{{BATCH_SIZE}}"
                }
              },
              "4": {
                "class_type": "LoadImage",
                "inputs": {
                  "image": "{{IMAGE}}"
                }
              }
            }
        """.trimIndent()

        assertTrue(
            "Valid custom template with known and unknown placeholders must pass validation",
            ComfyWorkflowBuilder.validateCustomTemplate(template).isSuccess,
        )

        val request = GenerationRequest(
            serverId = "srv-icu",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "moonlit \"atelier\"\nline2\\end",
            negativePrompt = "lowres, blurry",
            seed = "9007199254740999",
            steps = 24,
            cfg = 6.5,
            sampler = "euler_ancestral",
            scheduler = "karras",
            width = 832,
            height = 1216,
            batchSize = 2,
            denoise = 0.75f,
            uploadedImageName = "ref_01.png",
            customTemplateJson = template,
        )

        val built = ComfyWorkflowBuilder.build(request)
        val graph = built.promptGraph

        val promptText = graph["1"]!!.jsonObject["inputs"]!!.jsonObject["text"]!!.jsonPrimitive.content
        assertEquals(
            "style: moonlit \"atelier\"\nline2\\end | neg=lowres, blurry | seed=9007199254740999 | keep={{UNKNOWN_TOKEN}} | single={NOT_TOKEN} | lower={{lowercase}}",
            promptText,
        )

        val samplerInputs = graph["2"]!!.jsonObject["inputs"]!!.jsonObject
        assertFalse(samplerInputs["seed"]!!.jsonPrimitive.isString)
        assertEquals("9007199254740999", samplerInputs["seed"]!!.jsonPrimitive.content)
        assertEquals(24, samplerInputs["steps"]!!.jsonPrimitive.int)
        assertEquals("6.5", samplerInputs["cfg"]!!.jsonPrimitive.content)
        assertEquals("euler_ancestral", samplerInputs["sampler_name"]!!.jsonPrimitive.content)
        assertEquals("karras", samplerInputs["scheduler"]!!.jsonPrimitive.content)
        assertEquals("0.75", samplerInputs["denoise"]!!.jsonPrimitive.content)

        val latentInputs = graph["3"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals(832, latentInputs["width"]!!.jsonPrimitive.int)
        assertEquals(1216, latentInputs["height"]!!.jsonPrimitive.int)
        assertEquals(2, latentInputs["batch_size"]!!.jsonPrimitive.int)

        val imageInputs = graph["4"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals("ref_01.png", imageInputs["image"]!!.jsonPrimitive.content)
    }

    @Test
    fun `ComfyWorkflowBuilder validateCustomTemplate rejects ComfyUI UI format`() {
        val uiTemplate = """{"nodes":[{"id":1}],"links":[]}"""
        val result = ComfyWorkflowBuilder.validateCustomTemplate(uiTemplate)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is AppError.UiWorkflowFormatError)
    }

    @Test
    fun `all regex patterns across app src main java satisfy strict Android ART ICU rules`() {
        val sourceRoot = resolveMainSourceRoot()
        val sourceFiles = sourceRoot
            .walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .sortedBy { it.path }
            .toList()

        assertTrue("Expected Kotlin source files under ${sourceRoot.absolutePath}", sourceFiles.isNotEmpty())

        val baseDir = sourceRoot.parentFile?.parentFile?.parentFile ?: sourceRoot
        val extracted = mutableListOf<ExtractedRegex>()
        for (file in sourceFiles) {
            val relPath = file.relativeTo(baseDir).path
            extracted += extractRegexesFromSource(relPath, file.readText())
        }

        assertTrue(
            "Expected to scan at least 50 regexes in app/src/main/java, but only found ${extracted.size}",
            extracted.size >= 50,
        )

        val violations = mutableListOf<String>()
        for (entry in extracted) {
            val normalizedPattern = substituteKotlinInterpolations(entry.pattern)
            val errors = validateAndroidIcuRegex(normalizedPattern)
            for (err in errors) {
                violations += "${entry.filePath}:${entry.line} (${entry.kind}) pattern=`${entry.pattern}` -> $err"
            }
        }

        assertTrue(
            "Found ${violations.size} Android ART ICU regex compatibility violation(s) across ${extracted.size} scanned regexes:\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    @Test
    fun `validator self-test catches known Android ART ICU incompatibilities and accepts valid patterns`() {
        // The exact v1.2.2 production crash pattern on Xiaomi 14 Ultra / Android 17:
        val v122CrashErrors = validateAndroidIcuRegex("""\{\{[A-Z_]+}}""")
        assertTrue(
            "Validator MUST reject the broken v1.2.2 pattern \\{\\{[A-Z_]+}}",
            v122CrashErrors.isNotEmpty(),
        )

        // Unescaped lone '{' or '}' outside character classes
        assertTrue(validateAndroidIcuRegex("""foo{bar""").isNotEmpty())
        assertTrue(validateAndroidIcuRegex("""foo}bar""").isNotEmpty())
        assertTrue(validateAndroidIcuRegex("""{2}""").isNotEmpty())
        assertTrue(validateAndroidIcuRegex("""a{5,2}""").isNotEmpty())

        // Unescaped '[' or leading ']' inside character classes
        assertTrue(validateAndroidIcuRegex("""[a[b]""").isNotEmpty())
        assertTrue(validateAndroidIcuRegex("""[]a]""").isNotEmpty())
        assertTrue(validateAndroidIcuRegex("""[^]a]""").isNotEmpty())

        // Unescaped UnicodeSet operators inside character classes
        assertTrue(validateAndroidIcuRegex("""[a--b]""").isNotEmpty())
        assertTrue(validateAndroidIcuRegex("""[a&&b]""").isNotEmpty())

        // Unbounded variable-length lookbehinds rejected by ICU U_REGEX_LOOK_BEHIND_LIMIT
        assertTrue(validateAndroidIcuRegex("""(?<=a+)b""").isNotEmpty())
        assertTrue(validateAndroidIcuRegex("""(?<!foo*)bar""").isNotEmpty())
        assertTrue(validateAndroidIcuRegex("""(?<=a{2,})b""").isNotEmpty())

        // Java-only inline flags incompatible with ICU
        assertTrue(validateAndroidIcuRegex("""(?U)\w+""").isNotEmpty())
        assertTrue(validateAndroidIcuRegex("""(?d)^abc$""").isNotEmpty())

        // Valid Android ART ICU patterns must pass with zero violations
        val validPatterns = listOf(
            """\{\{[A-Z_]+\}\}""",
            """[ \t]{2,}""",
            """^[0-9a-fA-F]{64}$""",
            """(?<![a-z0-9])\Qsample\E(?![a-z0-9])""",
            """(?<=a{2,4})b""",
            """(?i)\b(Bearer|Basic)\s+[A-Za-z0-9._~+/=-]{6,}""",
            """[^a-z0-9\u4e00-\u9fff]""",
            """[a\[b\]]""",
        )
        for (pat in validPatterns) {
            val errs = validateAndroidIcuRegex(pat)
            assertTrue("Expected valid ICU pattern `$pat` to pass, got: $errs", errs.isEmpty())
        }
    }

    @Test
    fun `all companion and object classes declaring regexes initialize cleanly`() {
        // Direct singleton object access triggers <clinit>
        val singletons: List<Any> = listOf(
            ComfyWorkflowBuilder,
            ComfyWorkflowPatcher,
            DiscoveryContentFilterMatcher,
            DiscoveryUrlBuilder,
            LoraFuzzyMatcher,
            ModelDirMapper,
            NsfwContentDetector,
            UserErrorMapper,
            ImageSearchSyntaxParser,
            ImageGenreCategories,
            ComfyPromptGraphParser,
            DeduplicationEngine,
            MetaResourceExtractor,
            ParameterTextParser,
            WorkflowDependencyExtractor,
            CrashLogStore,
        )
        singletons.forEach { assertNotNull(it) }

        // Companion-object regex holders
        val companionHolders: List<Class<*>> = listOf(
            LocalImageStoreImpl::class.java,
            ComfyUiApiClient::class.java,
            DiscoveryRepositoryImpl::class.java,
            PromptRepositoryImpl::class.java,
            ModelDownloadUrlResolver::class.java,
            AppUpdateRepositoryImpl::class.java,
            LibraryViewModel::class.java,
            DiscoverViewModel::class.java,
            StudioViewModel::class.java,
        )
        val loader = javaClass.classLoader
        for (holder in companionHolders) {
            val loaded = Class.forName(holder.name, true, loader)
            assertNotNull(loaded)
        }
    }

    // -------------------------------------------------------------------------
    // Source-tree scanner & strict Android ART ICU regex validator
    // -------------------------------------------------------------------------

    private data class ExtractedRegex(
        val filePath: String,
        val line: Int,
        val kind: String,
        val pattern: String,
    )

    private enum class TokenKind {
        IDENT,
        RAW_STRING,
        STRING,
        CHAR,
        PUNCT,
    }

    private data class Token(
        val kind: TokenKind,
        val text: String,
        val line: Int,
    )

    private fun resolveMainSourceRoot(): File {
        val userDir = File(System.getProperty("user.dir") ?: ".").canonicalFile
        val candidates = buildList {
            add(File(userDir, "app/src/main/java"))
            add(File(userDir, "src/main/java"))
            userDir.parentFile?.let { add(File(it, "app/src/main/java")) }
        }
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Unable to locate app/src/main/java from user.dir=${userDir.absolutePath}")
    }

    private fun extractRegexesFromSource(filePath: String, source: String): List<ExtractedRegex> {
        val tokens = tokenizeKotlin(source)
        val results = mutableListOf<ExtractedRegex>()

        for (i in tokens.indices) {
            val tok = tokens[i]
            when {
                // Regex(...)
                tok.kind == TokenKind.IDENT &&
                    tok.text == "Regex" &&
                    i + 1 < tokens.size &&
                    tokens[i + 1].text == "(" -> {
                    val args = collectParenthesizedTokens(tokens, i + 2)
                    val firstPattern = extractFirstStringLiteral(args)
                        ?: error("Non-literal Regex(...) pattern at $filePath:${tok.line}; add explicit validation.")
                    results += ExtractedRegex(filePath, tok.line, "Regex", firstPattern)
                }

                // Pattern.compile(...)
                tok.kind == TokenKind.IDENT &&
                    tok.text == "compile" &&
                    i >= 2 &&
                    tokens[i - 2].kind == TokenKind.IDENT &&
                    tokens[i - 2].text == "Pattern" &&
                    tokens[i - 1].text == "." &&
                    i + 1 < tokens.size &&
                    tokens[i + 1].text == "(" -> {
                    val args = collectParenthesizedTokens(tokens, i + 2)
                    val firstPattern = extractFirstStringLiteral(args)
                        ?: error("Non-literal Pattern.compile(...) at $filePath:${tok.line}; add explicit validation.")
                    results += ExtractedRegex(filePath, tok.line, "Pattern.compile", firstPattern)
                }

                // "...".toRegex(...)
                tok.kind == TokenKind.IDENT &&
                    tok.text == "toRegex" &&
                    i >= 2 &&
                    tokens[i - 1].text == "." -> {
                    val receiver = tokens[i - 2]
                    val literal = when (receiver.kind) {
                        TokenKind.RAW_STRING -> receiver.text
                        TokenKind.STRING -> unescapeKotlinString(receiver.text)
                        else -> error("Non-literal .toRegex() receiver at $filePath:${tok.line}; add explicit validation.")
                    }
                    results += ExtractedRegex(filePath, tok.line, "toRegex", literal)
                }
            }
        }
        return results
    }

    private fun collectParenthesizedTokens(tokens: List<Token>, startIndex: Int): List<Token> {
        val out = mutableListOf<Token>()
        var depth = 1
        var idx = startIndex
        while (idx < tokens.size && depth > 0) {
            val t = tokens[idx]
            if (t.kind == TokenKind.PUNCT && t.text == "(") {
                depth++
            } else if (t.kind == TokenKind.PUNCT && t.text == ")") {
                depth--
                if (depth == 0) break
            }
            out += t
            idx++
        }
        return out
    }

    private fun extractFirstStringLiteral(argTokens: List<Token>): String? {
        var depth = 0
        for (t in argTokens) {
            if (t.kind == TokenKind.PUNCT) {
                when (t.text) {
                    "(" -> depth++
                    ")" -> depth--
                    "," -> if (depth == 0) break
                }
            } else if (depth == 0) {
                when (t.kind) {
                    TokenKind.RAW_STRING -> return t.text
                    TokenKind.STRING -> return unescapeKotlinString(t.text)
                    else -> Unit
                }
            }
        }
        return null
    }

    private fun tokenizeKotlin(src: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val n = src.length
        var i = 0
        var line = 1

        while (i < n) {
            val c = src[i]
            when {
                c == '\n' -> {
                    line++
                    i++
                }
                c.isWhitespace() -> i++
                src.startsWith("//", i) -> {
                    val nl = src.indexOf('\n', i + 2)
                    if (nl == -1) break
                    i = nl
                }
                src.startsWith("/*", i) -> {
                    var depth = 1
                    i += 2
                    while (i < n && depth > 0) {
                        when {
                            src.startsWith("/*", i) -> {
                                depth++
                                i += 2
                            }
                            src.startsWith("*/", i) -> {
                                depth--
                                i += 2
                            }
                            else -> {
                                if (src[i] == '\n') line++
                                i++
                            }
                        }
                    }
                }
                src.startsWith("\"\"\"", i) -> {
                    val startLine = line
                    i += 3
                    val contentStart = i
                    while (i < n) {
                        if (src.startsWith("\"\"\"", i)) {
                            var end = i
                            while (end + 3 < n && src[end + 3] == '"') {
                                end++
                            }
                            val content = src.substring(contentStart, end)
                            line += content.count { it == '\n' }
                            tokens += Token(TokenKind.RAW_STRING, content, startLine)
                            i = end + 3
                            break
                        }
                        i++
                    }
                }
                c == '"' -> {
                    val startLine = line
                    i++
                    val sb = StringBuilder()
                    while (i < n) {
                        val ch = src[i]
                        if (ch == '\\' && i + 1 < n) {
                            sb.append(ch).append(src[i + 1])
                            i += 2
                            continue
                        }
                        if (ch == '"') {
                            i++
                            break
                        }
                        if (ch == '\n') line++
                        sb.append(ch)
                        i++
                    }
                    tokens += Token(TokenKind.STRING, sb.toString(), startLine)
                }
                c == '\'' -> {
                    val startLine = line
                    i++
                    while (i < n) {
                        if (src[i] == '\\' && i + 1 < n) {
                            i += 2
                            continue
                        }
                        if (src[i] == '\'') {
                            i++
                            break
                        }
                        i++
                    }
                    tokens += Token(TokenKind.CHAR, "", startLine)
                }
                c.isLetter() || c == '_' -> {
                    val startLine = line
                    var j = i + 1
                    while (j < n && (src[j].isLetterOrDigit() || src[j] == '_')) {
                        j++
                    }
                    tokens += Token(TokenKind.IDENT, src.substring(i, j), startLine)
                    i = j
                }
                else -> {
                    tokens += Token(TokenKind.PUNCT, c.toString(), line)
                    i++
                }
            }
        }
        return tokens
    }

    private fun unescapeKotlinString(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        val n = raw.length
        while (i < n) {
            if (raw[i] == '\\' && i + 1 < n) {
                when (val nxt = raw[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'b' -> { sb.append('\b'); i += 2 }
                    '"' -> { sb.append('"'); i += 2 }
                    '\'' -> { sb.append('\''); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    '$' -> { sb.append('$'); i += 2 }
                    'u' -> {
                        if (i + 5 < n) {
                            val hex = raw.substring(i + 2, i + 6)
                            sb.append(hex.toInt(16).toChar())
                            i += 6
                        } else {
                            sb.append("\\u")
                            i += 2
                        }
                    }
                    else -> { sb.append('\\').append(nxt); i += 2 }
                }
            } else {
                sb.append(raw[i])
                i++
            }
        }
        return sb.toString()
    }

    /**
     * Replaces Kotlin `${...}` string-template interpolations with `\Qsample\E` so outer
     * regex syntax can be validated cleanly without misinterpreting Kotlin template braces.
     */
    private fun substituteKotlinInterpolations(pattern: String): String {
        if (!pattern.contains("\${")) return pattern
        val sb = StringBuilder(pattern.length)
        var i = 0
        val n = pattern.length
        while (i < n) {
            if (pattern[i] == '$' && i + 1 < n && pattern[i + 1] == '{') {
                var depth = 1
                var j = i + 2
                while (j < n && depth > 0) {
                    when (pattern[j]) {
                        '{' -> depth++
                        '}' -> depth--
                    }
                    j++
                }
                sb.append("""\Qsample\E""")
                i = j
            } else {
                sb.append(pattern[i])
                i++
            }
        }
        return sb.toString()
    }

    private fun validateAndroidIcuRegex(pattern: String): List<String> {
        val errors = mutableListOf<String>()

        try {
            Pattern.compile(pattern)
        } catch (e: Exception) {
            errors += "Pattern.compile failed: ${e.message}"
            return errors
        }

        val n = pattern.length
        var i = 0
        var inQuote = false
        var inCharClass = false
        var charClassFirstPos = -1

        while (i < n) {
            val ch = pattern[i]

            if (inQuote) {
                if (ch == '\\' && i + 1 < n && pattern[i + 1] == 'E') {
                    inQuote = false
                    i += 2
                } else {
                    i++
                }
                continue
            }

            if (inCharClass) {
                if (ch == '\\' && i + 1 < n) {
                    i += escapeAdvance(pattern, i)
                    continue
                }
                val isAtImmediateStart = (i == charClassFirstPos) ||
                    (i == charClassFirstPos + 1 && pattern[charClassFirstPos] == '^')
                if (ch == '[') {
                    errors += "Unescaped '[' inside character class at index $i (ICU treats it as nested UnicodeSet)"
                } else if (ch == ']') {
                    if (isAtImmediateStart) {
                        errors += "Unescaped ']' at start of character class at index $i (escape as '\\]' for Android ICU safety)"
                    } else {
                        inCharClass = false
                    }
                } else if (i + 1 < n) {
                    val pair = pattern.substring(i, i + 2)
                    if (pair == "--" || pair == "&&" || pair == "~~") {
                        errors += "Unescaped ICU UnicodeSet operator '$pair' inside character class at index $i"
                    }
                }
                i++
                continue
            }

            // Outside character class and outside \Q...\E
            if (ch == '\\' && i + 1 < n) {
                val nxt = pattern[i + 1]
                if (nxt == 'Q') {
                    inQuote = true
                    i += 2
                    continue
                }
                if ((nxt == 'p' || nxt == 'P' || nxt == 'N' || nxt == 'x') &&
                    i + 2 < n && pattern[i + 2] == '{'
                ) {
                    val closeBrace = pattern.indexOf('}', i + 3)
                    if (closeBrace != -1) {
                        i = closeBrace + 1
                        continue
                    }
                }
                i += escapeAdvance(pattern, i)
                continue
            }

            when (ch) {
                '[' -> {
                    inCharClass = true
                    charClassFirstPos = i + 1
                    i++
                }
                '{' -> {
                    val quantEnd = matchValidQuantifierEnd(pattern, i)
                    if (quantEnd == -1 || i == 0) {
                        errors += "Unescaped '{' at index $i is not a valid quantifier (rejected by Android ART ICU)"
                        i++
                    } else {
                        i = quantEnd
                    }
                }
                '}' -> {
                    errors += "Unescaped '}' at index $i outside character class (rejected by Android ART ICU U_REGEX_RULE_SYNTAX)"
                    i++
                }
                '(' -> {
                    if (i + 1 < n && pattern[i + 1] == '?') {
                        checkInlineFlagsCompatibility(pattern, i, errors)
                        if (pattern.startsWith("(?<=", i) || pattern.startsWith("(?<!", i)) {
                            val closeParen = findMatchingParen(pattern, i)
                            if (closeParen != -1) {
                                val body = pattern.substring(i + 4, closeParen)
                                checkLookbehindBounded(body, i, errors)
                            }
                        }
                    }
                    i++
                }
                else -> i++
            }
        }

        return errors
    }

    private fun escapeAdvance(pattern: String, backslashIdx: Int): Int {
        val nxt = pattern[backslashIdx + 1]
        return if (nxt == 'u' && backslashIdx + 5 < pattern.length) 6 else 2
    }

    /**
     * If `pattern` starting at `openBraceIdx` is a valid `{m}`, `{m,}`, or `{m,n}` quantifier
     * (with `m <= n`), returns the index immediately after `}`; otherwise returns -1.
     */
    private fun matchValidQuantifierEnd(pattern: String, openBraceIdx: Int): Int {
        val closeIdx = pattern.indexOf('}', openBraceIdx + 1)
        if (closeIdx == -1) return -1
        val inner = pattern.substring(openBraceIdx + 1, closeIdx)
        if (inner.isEmpty()) return -1

        val commaIdx = inner.indexOf(',')
        if (commaIdx == -1) {
            if (!inner.all { it in '0'..'9' }) return -1
            if (inner.toLongOrNull() == null) return -1
            return closeIdx + 1
        }

        val minPart = inner.substring(0, commaIdx)
        val maxPart = inner.substring(commaIdx + 1)
        if (minPart.isEmpty() || !minPart.all { it in '0'..'9' }) return -1
        val minVal = minPart.toLongOrNull() ?: return -1
        if (maxPart.isNotEmpty()) {
            if (!maxPart.all { it in '0'..'9' }) return -1
            val maxVal = maxPart.toLongOrNull() ?: return -1
            if (minVal > maxVal) return -1
        }
        return closeIdx + 1
    }

    private fun checkInlineFlagsCompatibility(pattern: String, parenIdx: Int, errors: MutableList<String>) {
        var j = parenIdx + 2
        val n = pattern.length
        if (j >= n) return
        // Inline flags look like (?imsxU-imsxU) or (?imsxU-imsxU:...)
        val start = j
        while (j < n && (pattern[j] in "idmsuxU-")) {
            j++
        }
        if (j > start && j < n && (pattern[j] == ')' || pattern[j] == ':')) {
            val flags = pattern.substring(start, j)
            if ('U' in flags || 'd' in flags) {
                errors += "Inline flag group '(?$flags${pattern[j]}' at index $parenIdx uses Java-only flag ('U'/'d') unsupported by Android ICU"
            }
        }
    }

    private fun findMatchingParen(pattern: String, openParenIdx: Int): Int {
        var depth = 0
        var inCharClass = false
        var inQuote = false
        var i = openParenIdx
        val n = pattern.length
        while (i < n) {
            val ch = pattern[i]
            if (inQuote) {
                if (ch == '\\' && i + 1 < n && pattern[i + 1] == 'E') {
                    inQuote = false
                    i += 2
                } else {
                    i++
                }
                continue
            }
            if (ch == '\\' && i + 1 < n) {
                if (!inCharClass && pattern[i + 1] == 'Q') {
                    inQuote = true
                    i += 2
                } else {
                    i += escapeAdvance(pattern, i)
                }
                continue
            }
            if (inCharClass) {
                if (ch == ']') inCharClass = false
                i++
                continue
            }
            when (ch) {
                '[' -> inCharClass = true
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun checkLookbehindBounded(body: String, groupStartIdx: Int, errors: MutableList<String>) {
        var inCharClass = false
        var inQuote = false
        var prevWasBoundedQuantifier = false
        var i = 0
        val n = body.length

        while (i < n) {
            val ch = body[i]
            if (inQuote) {
                if (ch == '\\' && i + 1 < n && body[i + 1] == 'E') {
                    inQuote = false
                    i += 2
                } else {
                    i++
                }
                prevWasBoundedQuantifier = false
                continue
            }
            if (ch == '\\' && i + 1 < n) {
                if (!inCharClass && body[i + 1] == 'Q') {
                    inQuote = true
                    i += 2
                } else {
                    i += escapeAdvance(body, i)
                }
                prevWasBoundedQuantifier = false
                continue
            }
            if (inCharClass) {
                if (ch == ']') inCharClass = false
                i++
                prevWasBoundedQuantifier = false
                continue
            }

            when (ch) {
                '[' -> {
                    inCharClass = true
                    prevWasBoundedQuantifier = false
                    i++
                }
                '*' -> {
                    errors += "Unbounded '*' quantifier inside lookbehind at index $groupStartIdx (rejected by Android ART ICU)"
                    prevWasBoundedQuantifier = false
                    i++
                }
                '+' -> {
                    if (!prevWasBoundedQuantifier) {
                        errors += "Unbounded '+' quantifier inside lookbehind at index $groupStartIdx (rejected by Android ART ICU)"
                    }
                    prevWasBoundedQuantifier = false
                    i++
                }
                '?' -> {
                    // '?' after '(' introduces group syntax, otherwise bounded 0..1 quantifier
                    prevWasBoundedQuantifier = i > 0 && body[i - 1] != '('
                    i++
                }
                '{' -> {
                    val quantEnd = matchValidQuantifierEnd(body, i)
                    if (quantEnd != -1) {
                        val inner = body.substring(i + 1, quantEnd - 1)
                        val comma = inner.indexOf(',')
                        if (comma != -1 && comma == inner.length - 1) {
                            errors += "Unbounded '{$inner}' quantifier inside lookbehind at index $groupStartIdx (rejected by Android ART ICU)"
                        }
                        prevWasBoundedQuantifier = true
                        i = quantEnd
                    } else {
                        prevWasBoundedQuantifier = false
                        i++
                    }
                }
                else -> {
                    prevWasBoundedQuantifier = false
                    i++
                }
            }
        }
    }
}
