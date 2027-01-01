package com.saitawngpha.tinyasr

/** What a live session has heard so far: committed words, then the words that may still change. Immutable. */
data class LiveTranscript(
    val committed: List<RecognizedWord> = emptyList(),
    val pending: List<RecognizedWord> = emptyList(),
) {
    val isEmpty: Boolean get() = committed.isEmpty() && pending.isEmpty()

    /** Seconds of audio the words cover. */
    val duration: Double get() = (pending.lastOrNull() ?: committed.lastOrNull())?.end ?: 0.0

    /** Committed then pending words, as text. */
    val text: String get() = (committed + pending).joinedText()

    fun apply(events: List<RecognitionEvent>): LiveTranscript {
        var committed = committed
        var pending = pending
        for (event in events) {
            when (event) {
                is RecognitionEvent.Commit -> { committed = committed + event.words; pending = emptyList() }
                is RecognitionEvent.Replace -> { committed = event.words; pending = emptyList() }
                is RecognitionEvent.Partial -> pending = event.open + event.tail
                is RecognitionEvent.EndOfTurn -> Unit
            }
        }
        return LiveTranscript(committed, pending)
    }
}
