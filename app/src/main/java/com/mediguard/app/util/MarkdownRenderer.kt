package com.mediguard.app.util

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.util.Log
import android.view.View
import java.util.regex.Pattern

/**
 * High-performance, zero-dependency Markdown rendering engine for MediGuard AI messages.
 *
 * Converts standard Markdown into native Android Spanned strings with Material 3 styling:
 * - Headings (#, ##, ###) with custom proportional sizes and brand teal accents
 * - Bold (**text**, __text__), Italic (*text*, _text_), and Bold-Italic (***text***)
 * - Bullet lists (•, -, *) with clean leading margin indentation
 * - Numbered lists (1., 2.) with styled numeral prefixes
 * - Inline code (`code`) with monospace typeface and subtle background chip
 * - Clickable Markdown links ([title](url)) and auto-detected raw URLs
 * - Safe URL handler that permits only HTTPS/HTTP schemes
 * - Horizontal rules (---, ***) formatted as elegant visual dividers
 * - Clean Markdown table conversion for small-screen mobile readability
 * - Blockquote formatting for clinical warnings and callouts
 * - Synchronized in-memory LRU cache for smooth RecyclerView scrolling
 * - Platform-agnostic builder layer ensuring 100% JVM testability
 */
object MarkdownRenderer {

    private const val TAG = "MarkdownRenderer"

    // Theme Color Constants (Pure ARGB ints for zero-overhead JVM/Android compatibility)
    const val COLOR_HEADING_PRIMARY = 0xFF0F766E.toInt()   // Teal 700
    const val COLOR_HEADING_SECONDARY = 0xFF134E4A.toInt() // Teal 800
    const val COLOR_LINK = 0xFF2563EB.toInt()              // Accessible Link Blue
    const val COLOR_CODE_BG = 0xFFF1F5F9.toInt()           // Slate 100
    const val COLOR_DIVIDER = 0xFFCBD5E1.toInt()           // Slate 300
    const val COLOR_QUOTE_BORDER = 0xFF0D9488.toInt()      // Teal 600

    // Synchronized LRU cache (max 120 messages)
    private val cache = object : LinkedHashMap<String, CharSequence>(120, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CharSequence>?): Boolean {
            return size > 120
        }
    }

    // Detect if Android runtime Spanned implementation is available (true on device/emulator, false on raw JVM)
    val isAndroidSpannedSupported: Boolean by lazy {
        runCatching {
            val testSsb = SpannableStringBuilder()
            testSsb.append("test")
            testSsb.length == 4
        }.getOrDefault(false)
    }

    // Regex patterns for inline styling
    private val LINK_PATTERN = Pattern.compile("\\[((?:[^\\[\\]]|\\[[^\\[\\]]*\\])+)\\]\\((https?://[^\\s\\)]+)\\)")
    private val RAW_URL_PATTERN = Pattern.compile("(?<!\\()(https?://[a-zA-Z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)")
    private val BOLD_ITALIC_PATTERN = Pattern.compile("(\\*{3}|_{3})(.*?)\\1")
    private val BOLD_PATTERN = Pattern.compile("(\\*{2}|_{2})(.*?)\\1")
    private val ITALIC_PATTERN = Pattern.compile("(?<!\\*|_)(\\*{1}|_{1})(.*?)(?<!\\*|_)\\1")
    private val INLINE_CODE_PATTERN = Pattern.compile("`([^`]+)`")
    private val STRIKETHROUGH_PATTERN = Pattern.compile("~~(.*?)~~")

    /**
     * Strips the trailing Sources block and raw reference citations from chat assistant text.
     */
    fun stripSourcesBlock(raw: String): String {
        val pattern = Pattern.compile("(?i)(?:\\r?\\n){1,2}(?:\\*{1,2}|_{1,2})?\\s*sources?(?:\\s*&\\s*[a-zA-Z]+)?\\s*:?(?:\\*{1,2}|_{1,2})?[\\s\\S]*$")
        return pattern.matcher(raw).replaceFirst("").trimEnd()
    }

    /**
     * Renders Markdown text into an Android CharSequence with rich styling and clickable links.
     * @param hideSources If true, strips long sources sections and citation blocks for compact chat bubbles.
     */
    fun render(rawText: String?, hideSources: Boolean = false): CharSequence {
        if (rawText.isNullOrBlank()) {
            return ""
        }

        val cacheKey = if (hideSources) "hide_$rawText" else rawText
        synchronized(cache) {
            val cached = cache[cacheKey]
            if (cached != null) {
                return cached
            }
        }

        val textToParse = if (hideSources) stripSourcesBlock(rawText) else rawText
        val parsed = parseMarkdown(textToParse)

        synchronized(cache) {
            cache[cacheKey] = parsed
        }
        return parsed
    }

    /**
     * Overloaded render method accepting Context for API compatibility with call sites.
     */
    @Suppress("UNUSED_PARAMETER")
    fun render(context: Context?, rawText: String?): CharSequence = render(rawText, hideSources = false)

    /**
     * Overloaded render method accepting Context and hideSources.
     */
    @Suppress("UNUSED_PARAMETER")
    fun render(context: Context?, rawText: String?, hideSources: Boolean): CharSequence = render(rawText, hideSources)

    /**
     * Clears the Markdown cache.
     */
    fun clearCache() {
        synchronized(cache) {
            cache.clear()
        }
    }

    private fun parseMarkdown(raw: String): CharSequence {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val builder = createBuilder()

        var i = 0
        var isFirstBlock = true

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            // 1. Detect Markdown Table block
            if (isTableStart(lines, i)) {
                val tableLines = mutableListOf<String>()
                while (i < lines.size && isTableRow(lines[i])) {
                    tableLines.add(lines[i].trim())
                    i++
                }
                if (!isFirstBlock) builder.append("\n\n")
                renderTableBlock(builder, tableLines)
                isFirstBlock = false
                continue
            }

            // 2. Horizontal divider (---, ***, ___)
            if (trimmed.matches(Regex("^(?:---|\\*\\*\\*|___)\\s*$"))) {
                if (!isFirstBlock) builder.append("\n\n")
                val start = builder.length
                builder.append("─────────────────────────")
                if (isAndroidSpannedSupported) {
                    builder.setSpan(ForegroundColorSpan(COLOR_DIVIDER), start, builder.length)
                }
                isFirstBlock = false
                i++
                continue
            }

            // 3. Headings (#, ##, ###, ####)
            val headingMatch = Regex("^(#{1,4})\\s*(.+)$").find(trimmed)
            if (headingMatch != null) {
                if (!isFirstBlock) builder.append("\n\n")
                val level = headingMatch.groupValues[1].length
                val content = headingMatch.groupValues[2]

                val start = builder.length
                appendInlineFormatted(builder, content)
                val end = builder.length

                if (isAndroidSpannedSupported) {
                    val (sizeScale, color) = when (level) {
                        1 -> Pair(1.25f, COLOR_HEADING_PRIMARY)
                        2 -> Pair(1.18f, COLOR_HEADING_PRIMARY)
                        3 -> Pair(1.08f, COLOR_HEADING_SECONDARY)
                        else -> Pair(1.02f, COLOR_HEADING_SECONDARY)
                    }
                    builder.setSpan(RelativeSizeSpan(sizeScale), start, end)
                    builder.setSpan(StyleSpan(Typeface.BOLD), start, end)
                    builder.setSpan(ForegroundColorSpan(color), start, end)
                }

                isFirstBlock = false
                i++
                continue
            }

            // 4. Blockquotes (> ...)
            if (trimmed.startsWith(">")) {
                if (!isFirstBlock) builder.append("\n")
                val quoteContent = trimmed.removePrefix(">").trim()
                val start = builder.length
                appendInlineFormatted(builder, quoteContent)
                val end = builder.length

                if (isAndroidSpannedSupported) {
                    builder.setSpan(StyleSpan(Typeface.ITALIC), start, end)
                    builder.setSpan(LeadingMarginSpan.Standard(28, 28), start, end)
                    builder.setSpan(ForegroundColorSpan(COLOR_QUOTE_BORDER), start, end)
                }

                isFirstBlock = false
                i++
                continue
            }

            // 5. Bullet Lists (•, -, *)
            val bulletMatch = Regex("^([\\*\\-•])\\s+(.+)$").find(trimmed)
            if (bulletMatch != null) {
                if (!isFirstBlock) builder.append("\n")
                val content = bulletMatch.groupValues[2]

                val start = builder.length
                builder.append("• ")
                appendInlineFormatted(builder, content)
                val end = builder.length

                if (isAndroidSpannedSupported) {
                    builder.setSpan(LeadingMarginSpan.Standard(18, 36), start, end)
                }

                isFirstBlock = false
                i++
                continue
            }

            // 6. Numbered Lists (1., 2.)
            val numberMatch = Regex("^(\\d+)[\\.\\)]\\s+(.+)$").find(trimmed)
            if (numberMatch != null) {
                if (!isFirstBlock) builder.append("\n")
                val num = numberMatch.groupValues[1]
                val content = numberMatch.groupValues[2]

                val start = builder.length
                builder.append("$num. ")
                val numEnd = builder.length

                if (isAndroidSpannedSupported) {
                    builder.setSpan(StyleSpan(Typeface.BOLD), start, numEnd)
                }

                appendInlineFormatted(builder, content)
                val end = builder.length

                if (isAndroidSpannedSupported) {
                    builder.setSpan(LeadingMarginSpan.Standard(18, 36), start, end)
                }

                isFirstBlock = false
                i++
                continue
            }

            // 7. Empty line -> Paragraph break
            if (trimmed.isEmpty()) {
                if (!isFirstBlock && !builder.endsWith("\n\n")) {
                    builder.append("\n")
                }
                i++
                continue
            }

            // 8. Regular text paragraph
            if (!isFirstBlock) {
                if (builder.isNotEmpty() && !builder.endsWith("\n")) {
                    builder.append("\n")
                }
            }

            appendInlineFormatted(builder, trimmed)
            isFirstBlock = false
            i++
        }

        return builder.build()
    }

    /**
     * Parses inline styling: bold, italic, bold-italic, links, inline code, and strikethrough.
     */
    private fun appendInlineFormatted(builder: TextOutputBuilder, text: String) {
        if (text.isEmpty()) return

        if (!isAndroidSpannedSupported) {
            // JVM clean text path: Strip formatting markers and render readable text
            val clean = stripFormattingForJvm(text)
            builder.append(clean)
            return
        }

        // Android Spanned path
        val processed = SpannableStringBuilder()
        val linkMatcher = LINK_PATTERN.matcher(text)
        var lastEnd = 0

        while (linkMatcher.find()) {
            val prefix = text.substring(lastEnd, linkMatcher.start())
            processed.append(prefix)

            val label = linkMatcher.group(1) ?: "Link"
            val url = linkMatcher.group(2) ?: ""

            val linkStart = processed.length
            processed.append(label)
            val linkEnd = processed.length

            if (url.isNotBlank()) {
                runCatching {
                    processed.setSpan(
                        SafeUrlSpan(url, COLOR_LINK),
                        linkStart,
                        linkEnd,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
            lastEnd = linkMatcher.end()
        }
        processed.append(text.substring(lastEnd))

        // Auto-link remaining raw URLs
        val rawUrlMatcher = RAW_URL_PATTERN.matcher(processed.toString())
        val existingSpans = runCatching {
            processed.getSpans(0, processed.length, SafeUrlSpan::class.java)
        }.getOrNull() ?: emptyArray()

        while (rawUrlMatcher.find()) {
            val url = rawUrlMatcher.group(1) ?: ""
            val start = rawUrlMatcher.start(1)
            val end = rawUrlMatcher.end(1)

            val alreadySpanned = existingSpans.any { span ->
                val s = processed.getSpanStart(span)
                val e = processed.getSpanEnd(span)
                start < e && end > s
            }

            if (!alreadySpanned && url.isNotBlank()) {
                runCatching {
                    processed.setSpan(
                        SafeUrlSpan(url, COLOR_LINK),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
        }

        // Apply Bold-Italic, Bold, Italic, Inline Code, Strikethrough
        applyRegexSpans(processed)

        builder.append(processed)
    }

    /**
     * Converts inline formatting syntax to clean text for JVM execution where android.text is unavailable.
     */
    private fun stripFormattingForJvm(text: String): String {
        var res = text
        // Markdown links [label](url) -> label
        res = LINK_PATTERN.matcher(res).replaceAll("$1")
        // Bold-Italic ***text*** -> text
        res = BOLD_ITALIC_PATTERN.matcher(res).replaceAll("$2")
        // Bold **text** -> text
        res = BOLD_PATTERN.matcher(res).replaceAll("$2")
        // Italic *text* -> text
        res = ITALIC_PATTERN.matcher(res).replaceAll("$2")
        // Strikethrough ~~text~~ -> text
        res = STRIKETHROUGH_PATTERN.matcher(res).replaceAll("$1")
        // Inline code `code` -> code
        res = INLINE_CODE_PATTERN.matcher(res).replaceAll("$1")
        return res
    }

    private fun applyRegexSpans(sb: SpannableStringBuilder) {
        // 1. Bold-Italic (***text*** or ___text___)
        replacePatternAndApplySpan(sb, BOLD_ITALIC_PATTERN) {
            listOf(StyleSpan(Typeface.BOLD_ITALIC))
        }

        // 2. Bold (**text** or __text__)
        replacePatternAndApplySpan(sb, BOLD_PATTERN) {
            listOf(StyleSpan(Typeface.BOLD))
        }

        // 3. Italic (*text* or _text_)
        replacePatternAndApplySpan(sb, ITALIC_PATTERN) {
            listOf(StyleSpan(Typeface.ITALIC))
        }

        // 4. Strikethrough (~~text~~)
        replacePatternAndApplySpan(sb, STRIKETHROUGH_PATTERN) {
            listOf(StrikethroughSpan())
        }

        // 5. Inline Code (`code`)
        replacePatternAndApplySpan(sb, INLINE_CODE_PATTERN) {
            listOf(
                TypefaceSpan("monospace"),
                BackgroundColorSpan(COLOR_CODE_BG),
                RelativeSizeSpan(0.92f)
            )
        }
    }

    private fun replacePatternAndApplySpan(
        sb: SpannableStringBuilder,
        pattern: Pattern,
        spanProvider: () -> List<Any>
    ) {
        var matcher = pattern.matcher(sb)
        while (matcher.find()) {
            val matchStart = matcher.start()
            val matchEnd = matcher.end()
            val content = matcher.group(2) ?: matcher.group(1) ?: ""

            sb.replace(matchStart, matchEnd, content)
            val newEnd = matchStart + content.length

            runCatching {
                for (span in spanProvider()) {
                    sb.setSpan(span, matchStart, newEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }

            matcher = pattern.matcher(sb)
        }
    }

    // --------------------------------------------------------------------------
    // Table Parsing & Formatting
    // --------------------------------------------------------------------------

    private fun isTableStart(lines: List<String>, index: Int): Boolean {
        if (index + 1 >= lines.size) return false
        val first = lines[index].trim()
        val second = lines[index + 1].trim()
        return isTableRow(first) && isTableDividerRow(second)
    }

    private fun isTableRow(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.startsWith("|") && trimmed.endsWith("|") && trimmed.count { it == '|' } >= 2
    }

    private fun isTableDividerRow(line: String): Boolean {
        val trimmed = line.trim()
        if (!isTableRow(trimmed)) return false
        val inner = trimmed.substring(1, trimmed.length - 1)
        val cells = inner.split('|').map { it.trim() }
        return cells.all { it.matches(Regex("^:?-+:?$")) }
    }

    /**
     * Renders Markdown tables into a clean, mobile-optimized list view
     * to avoid horizontal clipping on 360dp-400dp mobile screens.
     */
    private fun renderTableBlock(builder: TextOutputBuilder, tableLines: List<String>) {
        if (tableLines.size < 2) return

        val headers = tableLines[0].trim().let { line ->
            line.substring(1, line.length - 1).split('|').map { it.trim() }
        }

        // Data rows (skip index 1 which is the |---| divider)
        for (rowIndex in 2 until tableLines.size) {
            val rowLine = tableLines[rowIndex].trim()
            if (!isTableRow(rowLine)) continue

            val cells = rowLine.substring(1, rowLine.length - 1).split('|').map { it.trim() }
            if (cells.isEmpty()) continue

            if (rowIndex > 2) builder.append("\n")

            val start = builder.length
            val primaryLabel = cells.getOrNull(0) ?: ""
            builder.append("• ")
            val bStart = builder.length
            appendInlineFormatted(builder, primaryLabel)
            val bEnd = builder.length

            if (isAndroidSpannedSupported) {
                builder.setSpan(StyleSpan(Typeface.BOLD), bStart, bEnd)
            }

            // Remaining columns formatted as key-value pairs
            val details = mutableListOf<String>()
            for (colIdx in 1 until cells.size) {
                val headerName = headers.getOrNull(colIdx) ?: ""
                val cellVal = cells[colIdx]
                if (cellVal.isNotBlank()) {
                    if (headerName.isNotBlank()) {
                        details.add("$headerName: $cellVal")
                    } else {
                        details.add(cellVal)
                    }
                }
            }

            if (details.isNotEmpty()) {
                builder.append(" — ")
                appendInlineFormatted(builder, details.joinToString(" | "))
            }

            val end = builder.length
            if (isAndroidSpannedSupported) {
                builder.setSpan(LeadingMarginSpan.Standard(18, 36), start, end)
            }
        }
    }

    // --------------------------------------------------------------------------
    // Builder Abstraction: Android Spanned vs JVM Clean Text
    // --------------------------------------------------------------------------

    private fun createBuilder(): TextOutputBuilder {
        return if (isAndroidSpannedSupported) {
            AndroidSpannedOutputBuilder()
        } else {
            PlainStringOutputBuilder()
        }
    }

    private interface TextOutputBuilder {
        val length: Int
        fun append(text: CharSequence): TextOutputBuilder
        fun endsWith(suffix: String): Boolean
        fun isNotEmpty(): Boolean
        fun setSpan(span: Any, start: Int, end: Int)
        fun build(): CharSequence
    }

    private class AndroidSpannedOutputBuilder : TextOutputBuilder {
        private val ssb = SpannableStringBuilder()
        override val length: Int get() = ssb.length

        override fun append(text: CharSequence): TextOutputBuilder {
            ssb.append(text)
            return this
        }

        override fun endsWith(suffix: String): Boolean = ssb.endsWith(suffix)
        override fun isNotEmpty(): Boolean = ssb.isNotEmpty()

        override fun setSpan(span: Any, start: Int, end: Int) {
            runCatching { ssb.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        }

        override fun build(): CharSequence = ssb
    }

    private class PlainStringOutputBuilder : TextOutputBuilder {
        private val sb = StringBuilder()
        override val length: Int get() = sb.length

        override fun append(text: CharSequence): TextOutputBuilder {
            sb.append(text)
            return this
        }

        override fun endsWith(suffix: String): Boolean = sb.endsWith(suffix)
        override fun isNotEmpty(): Boolean = sb.isNotEmpty()
        override fun setSpan(span: Any, start: Int, end: Int) { /* no-op in plain JVM mode */ }
        override fun build(): CharSequence = sb.toString()
    }

    // --------------------------------------------------------------------------
    // Clickable Link Span with Security Sanitization
    // --------------------------------------------------------------------------

    /**
     * Clickable span that safely opens verified HTTPS/HTTP URLs in the user's default browser.
     * Prevents intent redirection, local file access (file://, content://), and JavaScript execution.
     */
    class SafeUrlSpan(
        val url: String,
        private val linkColor: Int = COLOR_LINK
    ) : ClickableSpan() {

        override fun onClick(widget: View) {
            val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return
            val scheme = uri.scheme?.lowercase()

            // Strictly whitelist HTTPS (and standard HTTP where necessary)
            if (scheme != "https" && scheme != "http") {
                Log.w(TAG, "Blocked unsafe URL scheme attempt: $scheme")
                return
            }

            try {
                val context = widget.context
                val browserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
            } catch (e: Exception) {
                Log.w(TAG, "No activity available to handle URL: $url", e)
            }
        }

        override fun updateDrawState(ds: TextPaint) {
            super.updateDrawState(ds)
            ds.color = linkColor
            ds.isUnderlineText = true
        }
    }
}
