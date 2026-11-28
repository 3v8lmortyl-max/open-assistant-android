package ai.openassistant.android.voice.tts

/**
 * Turns a stream of model text deltas into speakable chunks.
 *
 * A chunk is released only when it ends on a real boundary: sentence punctuation followed
 * by whitespace (so "3.14" or "e.g." mid-sentence never split), a line break, or — for
 * run-on text — a clause boundary once the buffer gets long. A trailing "." with nothing
 * after it is held until the next delta (or [flush]) because it may still be a decimal
 * point or an abbreviation. Fenced code blocks are not read aloud; they are replaced by a
 * short spoken placeholder.
 *
 * Not thread-safe: use one instance per response.
 */
class SentenceChunker(
    private val softMaxChars: Int = 200,
    private val hardMaxChars: Int = 320,
    private val codePlaceholder: String = "I've put the code on screen.",
) {
    private val buffer = StringBuilder()
    private var inCodeBlock = false

    init {
        require(softMaxChars in 1..hardMaxChars) { "softMaxChars must be in 1..hardMaxChars" }
    }

    /** Adds [delta] and returns any chunks that are now complete. */
    fun append(delta: String): List<String> {
        buffer.append(delta)
        return drain(final = false)
    }

    /** Returns whatever remains (the end of the response is always a boundary) and resets. */
    fun flush(): List<String> {
        val chunks = drain(final = true)
        buffer.setLength(0)
        inCodeBlock = false
        return chunks
    }

    private fun drain(final: Boolean): List<String> {
        val out = mutableListOf<String>()
        while (true) {
            if (inCodeBlock) {
                val end = buffer.indexOf(FENCE)
                if (end < 0) {
                    // Discard code, but keep a possible partial closing fence.
                    val keep = if (final) 0 else minOf(FENCE.length - 1, buffer.length)
                    buffer.delete(0, buffer.length - keep)
                    break
                }
                buffer.delete(0, end + FENCE.length)
                inCodeBlock = false
                continue
            }

            val fence = buffer.indexOf(FENCE)
            val limit = if (fence >= 0) fence else buffer.length
            val boundary = findSentenceEnd(limit, final || fence >= 0)
            if (boundary > 0) {
                emit(buffer.substring(0, boundary), out)
                buffer.delete(0, boundary)
                continue
            }
            if (fence >= 0) {
                emit(buffer.substring(0, fence), out)
                emit(codePlaceholder, out)
                buffer.delete(0, fence + FENCE.length)
                inCodeBlock = true
                continue
            }
            if (buffer.length >= softMaxChars) {
                val cut = findPhraseCut(hard = buffer.length >= hardMaxChars)
                if (cut > 0) {
                    emit(buffer.substring(0, cut), out)
                    buffer.delete(0, cut)
                    continue
                }
            }
            if (final) {
                emit(buffer.toString(), out)
                buffer.setLength(0)
            }
            break
        }
        return out
    }

    /**
     * Returns the exclusive end index of the first complete sentence in buffer[0, limit),
     * or -1 if none is complete yet. [limitIsBoundary] means the text at [limit] is known to
     * start something new (end of stream or a code fence), so no lookahead is needed there.
     */
    private fun findSentenceEnd(limit: Int, limitIsBoundary: Boolean): Int {
        var i = 0
        while (i < limit) {
            val c = buffer[i]
            when {
                c == '\n' -> return i + 1
                c in FULL_WIDTH_TERMINATORS -> return i + 1
                c in TERMINATORS -> {
                    var j = i + 1
                    while (j < limit && (buffer[j] in TERMINATORS || buffer[j] in CLOSERS)) j++
                    if (j == limit) return if (limitIsBoundary) j else -1
                    if (buffer[j].isWhitespace()) {
                        if (c == '.' && j == i + 1 && isNonTerminalPeriod(i)) {
                            i = j
                            continue
                        }
                        return j
                    }
                    i = j
                    continue
                }
            }
            i++
        }
        return -1
    }

    private fun isNonTerminalPeriod(dotIndex: Int): Boolean {
        var start = dotIndex
        while (start > 0 && !buffer[start - 1].isWhitespace()) start--
        val word = buffer.substring(start, dotIndex).trimStart('(', '"', '\'', '“', '‘')
        if (word.isEmpty()) return false
        if (word.lowercase() in ABBREVIATIONS) return true
        if (word.length == 1 && word[0].isUpperCase()) return true // initials: "J. K. Rowling"
        if (word.length <= 2 && word.all { it.isDigit() }) {
            // List enumerator ("1. First") only when it starts the line.
            var k = start - 1
            while (k >= 0 && buffer[k] != '\n' && buffer[k].isWhitespace()) k--
            return k < 0 || buffer[k] == '\n'
        }
        return false
    }

    private fun findPhraseCut(hard: Boolean): Int {
        val minPhrase = MIN_PHRASE_CHARS.coerceAtMost(buffer.length - 1)
        for (i in buffer.length - 2 downTo minPhrase) {
            if (buffer[i] in CLAUSE_MARKS && buffer[i + 1].isWhitespace()) return i + 2
        }
        if (hard) {
            for (i in buffer.length - 1 downTo minPhrase) {
                if (buffer[i].isWhitespace()) return i + 1
            }
            return buffer.length
        }
        return -1
    }

    private fun emit(raw: String, out: MutableList<String>) {
        val text = SpeechText.sanitize(raw)
        if (text.any { it.isLetterOrDigit() }) out += text
    }

    private companion object {
        const val FENCE = "```"
        const val MIN_PHRASE_CHARS = 40
        const val TERMINATORS = ".!?…"
        const val FULL_WIDTH_TERMINATORS = "。！？"
        const val CLOSERS = "\"'”’)]"
        const val CLAUSE_MARKS = ",;:—–"
        val ABBREVIATIONS = setOf(
            "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc", "e.g", "i.e",
            "approx", "no", "fig", "inc", "ltd", "co", "mt", "ft", "u.s", "a.m", "p.m",
        )
    }
}

/** Strips formatting that should not be read aloud. */
object SpeechText {
    private val link = Regex("""\[([^\]]+)]\([^)]*\)""")
    private val url = Regex("""https?://\S+""")
    private val heading = Regex("""(?m)^\s*#{1,6}\s+""")
    private val bullet = Regex("""(?m)^\s*[-*•]\s+""")
    private val emphasis = Regex("""\*{1,3}|_{2,}|~~|`+""")
    private val whitespace = Regex("""\s+""")

    fun sanitize(raw: String): String = raw
        .replace(link, "$1")
        .replace(url, "a link")
        .replace(heading, "")
        .replace(bullet, "")
        .replace(emphasis, "")
        .replace('|', ' ')
        .replace(whitespace, " ")
        .trim()
}
