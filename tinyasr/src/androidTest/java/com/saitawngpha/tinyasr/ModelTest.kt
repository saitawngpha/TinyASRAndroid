package com.saitawngpha.tinyasr

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Runs a real model on a recording. Needs no model in the repository: put the files in the test app's external
 * files folder (scripts/run-model-test.sh does), else the tests are skipped:
 *   model.tzf, silero_vad.onnx, sample.wav (or pass the instrumentation args model / vad / audio as paths),
 *   and the args language (default "en") and, optionally, expected (the exact file-pass text).
 */
@RunWith(AndroidJUnit4::class)
class ModelTest {
    private val args = InstrumentationRegistry.getArguments()
    private val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
    private fun file(arg: String, name: String) = File(args.getString(arg) ?: File(dir, name).path)

    private val model = file("model", "model.tzf")
    private val vad = file("vad", "silero_vad.onnx")
    private val audio = file("audio", "sample.wav")
    private val language = args.getString("language") ?: "en"
    private val expected = args.getString("expected")

    private fun engine(): TinyAsrEngine {
        assumeTrue("no model at $model", model.exists() && vad.exists() && audio.exists())
        return TinyAsrEngine(model, vad)
    }

    @Test fun loadsAndListsLanguages() = runBlocking {
        engine().use { engine ->
            val languages = engine.languages()
            Log.i(TAG, "tinyasr ${TinyAsrEngine.libraryVersion}, languages $languages")
            assertTrue(languages.isNotEmpty())
        }
    }

    @Test fun badModelFailsWithAReason() = runBlocking {
        val bad = File(dir, "bad.tzf").apply { writeText("not a model") }
        TinyAsrEngine(bad, vad).use { engine ->
            val error = runCatching { engine.load() }.exceptionOrNull()
            assertTrue("$error", error is TinyAsrException.LoadFailed && error.message!!.isNotBlank())
        }
    }

    @Test fun transcribesTheFile() = runBlocking {
        engine().use { engine ->
            val pieces = mutableListOf<List<RecognizedWord>>()
            var lastProgress = 0.0
            val started = System.nanoTime()
            val words = AudioFileReader(audio).use { reader ->
                engine.transcribe(reader, language, onProgress = { lastProgress = it }, onWords = { pieces += it })
            }
            val seconds = (System.nanoTime() - started) / 1e9
            val text = words.joinedText()
            Log.i(TAG, "file pass (${"%.2f".format(seconds)} s): $text")
            assertTrue(text.isNotBlank())
            assertEquals(words, pieces.flatten())
            assertEquals(1.0, lastProgress, 0.0)
            expected?.let { assertEquals(it, text) }

            // The same audio from memory gives the same words.
            val samples = AudioFileReader(audio).use { reader ->
                FloatArrayBuilder().apply { while (true) add(reader.nextChunk() ?: break) }.build()
            }
            assertEquals(text, engine.transcribe(samples, language).joinedText())
        }
    }

    @Test fun liveSessionHearsTheFile() = runBlocking {
        engine().use { engine ->
            val chunks = AudioFileReader(audio).use { reader ->
                buildList { while (true) add(reader.nextChunk(seconds = 0.1) ?: break) }
            }
            engine.startLive(language)
            var transcript = LiveTranscript()
            var partials = 0
            for (chunk in chunks) {
                val events = engine.push(chunk)
                partials += events.count { it is RecognitionEvent.Partial }
                transcript = transcript.apply(events)
            }
            transcript = transcript.apply(engine.finishLive())
            Log.i(TAG, "live ($partials partials): ${transcript.text}")
            assertTrue(!engine.isLive())
            assertTrue(partials > 0)
            assertTrue(transcript.committed.isNotEmpty())
        }
    }

    @Test fun unknownLanguageIsRefused() = runBlocking {
        engine().use { engine ->
            val error = runCatching { engine.startLive("xx-Nope") }.exceptionOrNull()
            assertTrue("$error", error is TinyAsrException.UnsupportedLanguage)
        }
    }

    private companion object {
        const val TAG = "TinyAsrTest"
    }
}
