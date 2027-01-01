package com.saitawngpha.tinyasr

import org.json.JSONArray
import org.json.JSONException

/** One event of a live session (see tinyasr.h). */
sealed interface RecognitionEvent {
    /** Final words, appended. */
    data class Commit(val words: List<RecognizedWord>) : RecognitionEvent

    /** Replaces every committed word of the session (at finish, when paragraphing is on). */
    data class Replace(val words: List<RecognizedWord>) : RecognitionEvent

    /** Words that may still change; replaces the previous partial. */
    data class Partial(val open: List<RecognizedWord>, val tail: List<RecognizedWord>) : RecognitionEvent

    /** The end-of-turn head at a pause: above 0.5 the sentence ends. */
    data class EndOfTurn(val at: Double, val probability: Double) : RecognitionEvent

    companion object {
        /** Parses the JSON array a push or finish returns. Unknown event types are skipped. */
        fun parse(json: String): List<RecognitionEvent> {
            val array = try {
                JSONArray(json)
            } catch (_: JSONException) {
                return emptyList()
            }
            return (0 until array.length()).mapNotNull { i ->
                val raw = array.optJSONObject(i) ?: return@mapNotNull null
                when (raw.optString("type")) {
                    "commit" -> Commit(RecognizedWord.list(raw.optJSONArray("words")))
                    "replace" -> Replace(RecognizedWord.list(raw.optJSONArray("words")))
                    "partial" -> Partial(
                        RecognizedWord.list(raw.optJSONArray("open")),
                        RecognizedWord.list(raw.optJSONArray("tail")),
                    )
                    "eou" -> EndOfTurn(raw.optDouble("at", 0.0), raw.optDouble("p", 0.0))
                    else -> null
                }
            }
        }

        /** Parses the JSON array of words a file recognition returns. */
        fun parseWords(json: String): List<RecognizedWord> = try {
            RecognizedWord.list(JSONArray(json))
        } catch (_: JSONException) {
            emptyList()
        }
    }
}
