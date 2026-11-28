package ai.openassistant.android.voice.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceChunkerTest {

    private fun chunk(vararg deltas: String, chunker: SentenceChunker = SentenceChunker()): List<String> =
        deltas.flatMap { chunker.append(it) } + chunker.flush()

    @Test
    fun emitsCompleteSentencesAsSoonAsTheyEnd() {
        val chunker = SentenceChunker()
        assertEquals(emptyList<String>(), chunker.append("Hello there"))
        assertEquals(emptyList<String>(), chunker.append(".")) // could still be "3.14" or "e.g."
        assertEquals(listOf("Hello there."), chunker.append(" How are"))
        assertEquals(listOf("How are you?"), chunker.append(" you? I"))
        assertEquals(listOf("I"), chunker.flush())
    }

    @Test
    fun streamingOrderIsPreserved() {
        val out = chunk("Hello there", ". How", " are you", "? I am", " fine.")
        assertEquals(listOf("Hello there.", "How are you?", "I am fine."), out)
    }

    @Test
    fun neverReleasesAnIncompleteFragmentBeforeFlush() {
        val chunker = SentenceChunker()
        assertTrue(chunker.append("The answer is").isEmpty())
        assertTrue(chunker.append(" probably").isEmpty())
        assertEquals(listOf("The answer is probably"), chunker.flush())
    }

    @Test
    fun decimalsAndAbbreviationsDoNotSplit() {
        assertEquals(
            listOf("Pi is about 3.14 and Dr. Smith agrees, e.g. in class.", "Next."),
            chunk("Pi is about 3", ".14 and Dr", ". Smith agrees, e.g", ". in class. Next."),
        )
    }

    @Test
    fun initialsAndNumberedListsDoNotSplit() {
        assertEquals(
            listOf("J. K. Rowling wrote it.", "1. Buy milk", "2. Call home"),
            chunk("J. K. Rowling wrote it. ", "1. Buy milk\n", "2. Call home"),
        )
    }

    @Test
    fun handlesClosingQuotesAndMultiplePunctuation() {
        assertEquals(
            listOf("He said \"stop.\"", "Really?!", "Yes."),
            chunk("He said \"stop.\" Really?! Yes."),
        )
    }

    @Test
    fun lineBreaksAreBoundaries() {
        assertEquals(listOf("First line", "Second line"), chunk("First line\nSecond", " line"))
    }

    @Test
    fun longRunOnTextIsSplitAtAClauseBoundary() {
        val chunker = SentenceChunker(softMaxChars = 60, hardMaxChars = 100)
        val clause = "this clause keeps going without any full stop at all, "
        val emitted = chunker.append(clause + clause)
        assertTrue("expected an early phrase chunk", emitted.isNotEmpty())
        assertTrue(emitted.first().endsWith(","))
    }

    @Test
    fun codeBlocksAreReplacedNotReadAloud() {
        val out = chunk("Here you go:\n```kot", "lin\nval x = 1. y\n``", "`\nThat sets x.")
        assertEquals(listOf("Here you go:", "I've put the code on screen.", "That sets x."), out)
    }

    @Test
    fun unterminatedCodeBlockIsDropped() {
        assertEquals(listOf("Sure.", "I've put the code on screen."), chunk("Sure. ```\nprint(1)\nprint(2)"))
    }

    @Test
    fun markdownIsStripped() {
        assertEquals(
            listOf("Important: read the docs.", "Item one"),
            chunk("## **Important**: read [the docs](https://example.com).\n- Item `one`"),
        )
        assertEquals("Visit a link now", SpeechText.sanitize("Visit https://example.com/x now"))
    }

    @Test
    fun punctuationOnlyChunksAreSkipped() {
        assertEquals(listOf("Done."), chunk("Done. \n\n--- \n"))
    }
}
