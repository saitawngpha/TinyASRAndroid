# TinyASR for Android

Offline speech recognition on Android: [dkaraush/tinyasr](https://github.com/dkaraush/tinyasr) (Rust, C API) built
with the NDK on GitHub Actions and wrapped in a Kotlin API. You never build Rust on your own machine.

- AAR `com.saitawngpha:tinyasr`: `libtinyasr_jni.so` for arm64-v8a (phones) and x86_64 (emulators), 16 KB page
  aligned, about 1 MB per ABI, minSdk 24.
- `TinyAsrEngine`: live sessions and file transcription, with coroutines. Every call runs on one engine thread that is
  pinned to the big cores, as tinyasr.h recommends for Android.
- `RecognitionEvent`, `RecognizedWord`, `joinedText()` and `LiveTranscript`.
- `AudioFileReader`: anything MediaCodec decodes (wav, m4a, mp3, ogg, flac, the audio of an mp4), from a `File` or a
  content `Uri`, converted to 16 kHz mono.
- `MicrophoneCapture.chunks()`: a `Flow` of 16 kHz mono chunks from `AudioRecord`.

## Use it

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google(); mavenCentral()
        maven("https://raw.githubusercontent.com/saitawngpha/TinyASRAndroid/maven")
    }
}
// app/build.gradle.kts
dependencies { implementation("com.saitawngpha:tinyasr:0.1.2") }
```

Or from [JitPack](https://jitpack.io/#saitawngpha/TinyASRAndroid) (from 0.1.2 on, or any commit). JitPack builds nothing: `jitpack.yml`
takes the AAR of the GitHub release and checks it against the release checksum.

```kotlin
maven("https://jitpack.io")
implementation("com.github.saitawngpha:TinyASRAndroid:0.1.2")
```

You can also download `tinyasr-<version>.aar` from the GitHub release and add it with `implementation(files("libs/tinyasr-0.1.0.aar"))`.
A plain AAR brings no dependencies with it, so also add `org.jetbrains.kotlinx:kotlinx-coroutines-android`.

```kotlin
val engine = TinyAsrEngine(modelFile = File(filesDir, "shn.tzf"), vadFile = File(filesDir, "silero_vad.onnx"))

// A file
val words = AudioFileReader(context, uri).use { engine.transcribe(it, language = "th") }
println(words.joinedText())

// Live (declare RECORD_AUDIO in your manifest and ask for it first)
engine.startLive(language = "th")
var transcript = LiveTranscript()
MicrophoneCapture.chunks().collect { chunk -> transcript = transcript.apply(engine.push(chunk.samples)) }
// when the user stops (cancel the collection):
transcript = transcript.apply(engine.finishLive())

engine.close()
```

The library ships no models. Put a `.tzf` model (uncompressed) and `silero_vad.onnx` on disk: either download them,
or copy them out of `assets` first, because tinyasr reads models from a file path. Each recognition uses exactly one language, picked from
`engine.languages()`.

## Release (GitHub Actions only)

1. Push this repository to GitHub (a **public** repository, so the `maven` branch can be read without a token).
2. Go to Actions → **Release** → Run workflow and enter a version (`0.1.0`). The workflow builds the tinyasr commit in
   `TINYASR_COMMIT`, runs the tests, tags the version, attaches the AAR and its SHA-256 to a GitHub release and adds the
   version to the Maven repository on the `maven` branch.
3. In the app, depend on `com.saitawngpha:tinyasr:<version>`.

**CI** builds and tests every push and pull request. The AAR is an artifact of each run.
To build a newer tinyasr, change `TINYASR_COMMIT` and push.
Keep it the same as TinyASRSwift's commit when the iOS and Android apps must give the same results.

## Local build (optional)

`scripts/build-rust.sh` needs rustup, the NDK (29.0.13113456) and the Android Rust targets. After that, run
`./gradlew :tinyasr:assembleRelease`. Gradle also runs the script on its own when `build/rust` is missing or built
from another commit.
`scripts/run-model-test.sh <model.tzf> <silero_vad.onnx> <audio> <language>` runs the instrumented `ModelTest` with
a real model on a connected device or emulator.

## Licence

Apache 2.0, like tinyasr (`LICENSE`).
