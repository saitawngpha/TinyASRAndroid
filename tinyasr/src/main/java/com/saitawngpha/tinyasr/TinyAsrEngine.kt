package com.saitawngpha.tinyasr

import android.os.Process
import java.io.Closeable
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * A tinyasr model and the recognition that uses it. Every library call runs on the engine's own thread, because
 * tinyasr's session and file objects are not thread-safe and its worker threads inherit that thread's CPU affinity
 * (the engine pins it to the big cores, as tinyasr.h recommends on Android). One live session at a time; file
 * transcriptions run in between. [close] frees the model.
 *
 * @param modelFile the recognizer, a `.tzf` file (uncompressed), on disk (copy it out of assets first).
 * @param vadFile `silero_vad.onnx` (v5 or v6, uncompressed).
 * @param threads threads per step; null uses the big cores (at most 4).
 */
class TinyAsrEngine(
    val modelFile: File,
    val vadFile: File,
    private val threads: Int? = null,
) : Closeable {
    companion object {
        /** Version of the C library (its API and the model files it reads). */
        val libraryVersion: Int get() = NativeTinyAsr.version()

        private const val MAX_DEFAULT_THREADS = 4
    }

    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND)
            task.run()
        }, "tinyasr").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()

    // C handles, only touched on the engine thread.
    private var models = 0L
    private var session = 0L
    private var bigCores = -1
    @Volatile private var closed = false

    // Blocks never suspend, so calls can't interleave on the engine thread.
    private suspend fun <T> onEngine(block: suspend () -> T): T {
        check(!closed) { "TinyAsrEngine is closed" }
        return withContext(dispatcher) { block() }
    }

    /** Loads the model (about a second for a 40 MB model); later calls return at once. Other calls load it too. */
    suspend fun load() = onEngine { loadNow() }

    private fun loadNow() {
        if (models != 0L) return
        if (bigCores < 0) bigCores = NativeTinyAsr.pinToBigCores()
        val err = NativeTinyAsr.errorBuffer()
        val loaded = NativeTinyAsr.loadFile(modelFile.path.cString(), vadFile.path.cString(), err)
        if (loaded == 0L) throw TinyAsrException.LoadFailed(err.decodeCString())
        val count = threads ?: if (bigCores > 0) minOf(bigCores, MAX_DEFAULT_THREADS) else 2
        NativeTinyAsr.setThreads(loaded, maxOf(count, 1))
        models = loaded
    }

    /** Frees the model's memory (~120 MB). The next call loads it again. */
    suspend fun unload() = onEngine { unloadNow() }

    private fun unloadNow() {
        cancelLiveNow()
        NativeTinyAsr.free(models)
        models = 0L
    }

    /**
     * Optional paragraph / line-break model (`.tpar`, uncompressed): recognitions then insert "\n" / "\n\n" words.
     * Call with no live session running; null turns it off.
     */
    suspend fun setParagraphModel(file: File?) = onEngine {
        loadNow()
        cancelLiveNow()
        val err = NativeTinyAsr.errorBuffer()
        if (!NativeTinyAsr.setParaFile(models, file?.path?.cString(), err)) {
            throw TinyAsrException.LoadFailed(err.decodeCString())
        }
    }

    /** The model's language codes, in its order. A recognition takes exactly one of them. */
    suspend fun languages(): List<String> = onEngine {
        loadNow()
        (0 until NativeTinyAsr.langCount(models)).mapNotNull { NativeTinyAsr.lang(models, it)?.decodeToString() }
    }

    // region Live

    /**
     * Starts a live session, ending any earlier one. Feed it 16 kHz mono audio with [push].
     * @param beam beam width of the full-context passes (0: tinyasr's default of 4; 1: greedy, fastest).
     * @param lowCpu tinyasr's low-CPU mode for live sessions.
     */
    suspend fun startLive(language: String, beam: Int = 0, lowCpu: Boolean = false) = onEngine {
        loadNow()
        cancelLiveNow()
        val err = NativeTinyAsr.errorBuffer()
        val created = NativeTinyAsr.sessionNew(models, language.cString(), beam, lowCpu, err)
        if (created == 0L) throw TinyAsrException.UnsupportedLanguage(err.decodeCString())
        session = created
    }

    /**
     * Biases the live session towards words of a chat title, description or caption (any may be null).
     * score <= 0 uses tinyasr's default (1.5). All null clears it.
     */
    suspend fun setLiveContext(title: String?, description: String? = null, caption: String? = null, score: Float = 0f) =
        onEngine {
            NativeTinyAsr.sessionSetContext(session, title?.cString(), description?.cString(), caption?.cString(), score)
        }

    /** Feeds 16 kHz mono samples in [-1, 1]. Returns what changed. */
    suspend fun push(samples: FloatArray, offset: Int = 0, count: Int = samples.size - offset): List<RecognitionEvent> =
        onEngine {
            require(offset >= 0 && count >= 0 && offset + count <= samples.size) { "offset/count outside the array" }
            if (session == 0L || count == 0) return@onEngine emptyList()
            NativeTinyAsr.sessionPush(session, samples, offset, count)
                ?.let { RecognitionEvent.parse(it.decodeToString()) }.orEmpty()
        }

    /** Ends the session: the last words, after a full-context pass over the open sentence. */
    suspend fun finishLive(): List<RecognitionEvent> = onEngine {
        if (session == 0L) return@onEngine emptyList()
        val events = NativeTinyAsr.sessionFinish(session)?.let { RecognitionEvent.parse(it.decodeToString()) }.orEmpty()
        cancelLiveNow()
        events
    }

    suspend fun cancelLive() = onEngine { cancelLiveNow() }

    private fun cancelLiveNow() {
        NativeTinyAsr.sessionFree(session)
        session = 0L
    }

    suspend fun isLive(): Boolean = onEngine { session != 0L }

    // endregion

    // region Files

    /**
     * Transcribes a recording with the full-context pass, piece by piece, in bounded memory.
     * Cancelling the coroutine stops it between pieces.
     * @param onProgress 0..1 of the file read so far (called on the engine thread).
     * @param onWords each finished piece's words, in order (called on the engine thread).
     * @return all the words.
     */
    suspend fun transcribe(
        file: AudioFileReader,
        language: String,
        beam: Int = 0,
        onProgress: (Double) -> Unit = {},
        onWords: (List<RecognizedWord>) -> Unit = {},
    ): List<RecognizedWord> = onEngine {
        loadNow()
        val recognition = newFile(language, beam)
        val all = ArrayList<RecognizedWord>()
        fun drain() {
            while (true) {
                val json = NativeTinyAsr.fileNext(recognition) ?: break
                val words = RecognitionEvent.parseWords(json.decodeToString())
                if (words.isNotEmpty()) { all += words; onWords(words) }
            }
        }
        try {
            while (true) {
                val samples = file.nextChunk() ?: break
                coroutineContext.ensureActive()
                NativeTinyAsr.filePush(recognition, samples, 0, samples.size)
                drain()
                onProgress(file.progress)
            }
            coroutineContext.ensureActive()
            NativeTinyAsr.fileFinish(recognition)
            drain()
            onProgress(1.0)
            all
        } finally {
            NativeTinyAsr.fileFree(recognition)
        }
    }

    /** Transcribes samples already in memory (16 kHz mono). */
    suspend fun transcribe(samples: FloatArray, language: String, beam: Int = 0): List<RecognizedWord> = onEngine {
        loadNow()
        val recognition = newFile(language, beam)
        try {
            NativeTinyAsr.filePush(recognition, samples, 0, samples.size)
            NativeTinyAsr.fileFinish(recognition)
            buildList {
                while (true) addAll(RecognitionEvent.parseWords((NativeTinyAsr.fileNext(recognition) ?: break).decodeToString()))
            }
        } finally {
            NativeTinyAsr.fileFree(recognition)
        }
    }

    private fun newFile(language: String, beam: Int): Long {
        val err = NativeTinyAsr.errorBuffer()
        val recognition = NativeTinyAsr.fileNew(models, language.cString(), beam, err)
        if (recognition == 0L) throw TinyAsrException.UnsupportedLanguage(err.decodeCString())
        return recognition
    }

    // endregion

    /** Frees the model and the engine thread. Safe to call more than once. */
    override fun close() {
        if (closed) return
        closed = true
        executor.execute {
            NativeTinyAsr.sessionFree(session)
            NativeTinyAsr.free(models)
            session = 0L
            models = 0L
        }
        executor.shutdown()
        executor.awaitTermination(2, TimeUnit.SECONDS)
    }
}
