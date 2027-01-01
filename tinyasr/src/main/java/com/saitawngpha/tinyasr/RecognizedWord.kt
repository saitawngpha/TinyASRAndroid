package com.saitawngpha.tinyasr

import org.json.JSONArray
import org.json.JSONObject

/** A word as tinyasr returns it, with its times in seconds. */
data class RecognizedWord(
    val text: String,
    val start: Double,
    val end: Double,
    /** Written without a space before it (a unit inside a word, or a line break). */
    val join: Boolean = false,
) {
    internal companion object {
        fun from(json: JSONObject) = RecognizedWord(
            text = json.optString("text"),
            start = json.optDouble("start", 0.0),
            end = json.optDouble("end", 0.0),
            join = json.optBoolean("join", false),
        )

        fun list(array: JSONArray?): List<RecognizedWord> =
            if (array == null) emptyList() else List(array.length()) { from(array.getJSONObject(it)) }
    }
}

/** The words as text, with a space between words unless the next one joins. */
fun List<RecognizedWord>.joinedText(): String = buildString {
    for (word in this@joinedText) {
        if (isNotEmpty() && !word.join && !word.text.startsWith("\n") && !endsWith("\n")) append(' ')
        append(word.text)
    }
}
