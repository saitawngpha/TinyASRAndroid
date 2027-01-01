package com.saitawngpha.tinyasr

sealed class TinyAsrException(message: String) : Exception(message) {
    /** The model or VAD file is missing, damaged or for another library version; the message is tinyasr's. */
    class LoadFailed(reason: String) : TinyAsrException(reason)

    /** The language isn't one of the model's (see [TinyAsrEngine.languages]). */
    class UnsupportedLanguage(reason: String) : TinyAsrException(reason)

    /** The audio file can't be read or decoded. */
    class UnreadableAudio(reason: String) : TinyAsrException(reason)

    /** The microphone can't be started (no permission, or in use). */
    class MicrophoneUnavailable(reason: String) : TinyAsrException(reason)
}
