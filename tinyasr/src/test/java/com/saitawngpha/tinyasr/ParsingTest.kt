package com.saitawngpha.tinyasr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsingTest {
    @Test fun parsesEveryEventType() {
        val json = """[
            {"type":"commit","words":[{"text":"Hello,","start":0.52,"end":0.9}]},
            {"type":"partial","open":[{"text":"wor","start":1.0,"end":1.2}],"tail":[{"text":"ld","start":1.2,"end":1.3,"join":true}]},
            {"type":"eou","at":3.1,"p":0.93},
            {"type":"replace","words":[]},
            {"type":"language","code":"en"}
        ]"""
        val events = RecognitionEvent.parse(json)
        assertEquals(4, events.size)
        assertEquals(RecognitionEvent.Commit(listOf(RecognizedWord("Hello,", 0.52, 0.9))), events[0])
        val partial = events[1] as RecognitionEvent.Partial
        assertTrue(partial.tail.single().join)
        assertEquals(RecognitionEvent.EndOfTurn(3.1, 0.93), events[2])
        assertEquals(RecognitionEvent.Replace(emptyList()), events[3])
    }

    @Test fun badJsonGivesNothing() {
        assertEquals(emptyList<RecognitionEvent>(), RecognitionEvent.parse("not json"))
        assertEquals(emptyList<RecognizedWord>(), RecognitionEvent.parseWords("{"))
    }

    @Test fun parsesFileWords() {
        val words = RecognitionEvent.parseWords("""[{"text":"မႂ်","start":0,"end":0.4},{"text":"ႇသုင်","start":0.4,"end":0.8,"join":true}]""")
        assertEquals("မႂ်ႇသုင်", words.joinedText())
    }

    @Test fun joinsWithSpacesAndLineBreaks() {
        val words = listOf(
            RecognizedWord("Hello", 0.0, 0.5),
            RecognizedWord("world.", 0.5, 1.0),
            RecognizedWord("\n\n", 1.0, 1.0, join = true),
            RecognizedWord("Next", 1.0, 1.5),
        )
        assertEquals("Hello world.\n\nNext", words.joinedText())
    }

    @Test fun liveTranscriptAppliesEvents() {
        var t = LiveTranscript()
        t = t.apply(listOf(RecognitionEvent.Partial(listOf(RecognizedWord("he", 0.0, 0.2)), emptyList())))
        assertEquals("he", t.text)
        t = t.apply(listOf(RecognitionEvent.Commit(listOf(RecognizedWord("hello", 0.0, 0.4)))))
        assertEquals(listOf("hello"), t.committed.map { it.text })
        assertTrue(t.pending.isEmpty())
        t = t.apply(listOf(RecognitionEvent.Partial(emptyList(), listOf(RecognizedWord("there", 0.5, 0.9)))))
        assertEquals("hello there", t.text)
        assertEquals(0.9, t.duration, 1e-9)
        t = t.apply(listOf(RecognitionEvent.Replace(listOf(RecognizedWord("Hello there.", 0.0, 0.9)))))
        assertEquals("Hello there.", t.text)
    }

    @Test fun cStringIsNulTerminatedUtf8() {
        val bytes = "ၵႂၢမ်း".cString()
        assertEquals(0.toByte(), bytes.last())
        assertEquals("ၵႂၢမ်း", bytes.decodeCString())
    }
}
