# TinyASRAndroid: agent notes

Android library (AAR `com.saitawngpha:tinyasr`) around dkaraush/tinyasr (Rust, Apache-2.0), the Android twin of
TinyASRSwift. The user builds it on GitHub Actions only.

- Pin: `TINYASR_COMMIT` (c2e03f2, the same commit as TinyASRSwift). `scripts/build-rust.sh` sparse-clones the commit into `build/tinyasr` and
  runs cargo `--features c-api` for aarch64/x86_64-linux-android (staticlib). Its output goes to
  `build/rust/<abi>/libtinyasr.a` and `build/rust/include`. Gradle's `buildRust` task runs the script before CMake unless
  `build/rust/.commit` already matches the pin. `-PskipRust` never runs it.
- This Mac has no rustup. For a local build, use font-editor's rust-dist (1.99.0) plus a sysroot:
  `NO_RUSTUP=1 RUSTFLAGS="--sysroot <dir>"`. The sysroot needs a symlink to the host rustlib and the extracted
  `rust-std-1.99.0-{aarch64,x86_64}-linux-android` tarballs (static.rust-lang.org). This worked on 2027-01-01.
- The user's shell has a stale `ANDROID_NDK_HOME` (25.1, not installed). The scripts fall back to the pinned NDK, and
  `local.properties` (gitignored) holds sdk.dir. Gradle needs JAVA_HOME = Android Studio's JBR.
- JNI: `tinyasr/src/main/cpp/tinyasr_jni.c` maps 1:1 onto `NativeTinyAsr.kt` (21 functions). Text crosses as UTF-8
  byte arrays, never through JNI strings, because JNI uses modified UTF-8.
- `TinyAsrEngine` runs every call on one thread and pins it to the big cores on first use (threads = big cores, at most 4).
- `scripts/check-aar.sh` checks that both ABIs are present, 16 KB aligned and export all 21 JNI functions. CI and
  Release run it.
- Workflows: `ci.yml` (push/PR: Rust, unit tests, AAR artifact), `release.yml` (workflow_dispatch version: tag, GitHub
  release with the AAR, Maven repo pushed to the `maven` branch). The `maven` branch only works while the repo is public.
- JitPack: `jitpack.yml` runs `scripts/jitpack-install.sh`, which builds nothing. It downloads the release AAR, checks
  the `.sha256`, rewrites the maven-branch POM to `com.github.saitawngpha:TinyASRAndroid` and runs `mvn install:install-file`.
  This works only for tags the Release workflow made after jitpack.yml existed (0.1.1 and later; tag 0.1.0 has no jitpack.yml).
- Tests: `src/test` holds JVM tests (JSON parsing, transcript, resampler). `ModelTest` (androidTest) is skipped when no
  model is on the device. `scripts/run-model-test.sh` pushes a model into the test app's external files folder.
- 2027-01-01, Pixel_7_Pro_API_35 emulator (arm64, no i8mm): all 5 ModelTests passed with NoveTaiASR's shn.tzf and
  ShanSample.wav, language `th`. The 15 s clip took 0.63 s. After shan_thai conversion the text equals the iOS reference
  except one phrase near the end ("ၼႂ်းသေဝဵင်းၵႂၢမ်းမႄး" vs "ၼႂ်းဝဵင်းၵွၵ်းၼႆႉ"). The chunked and whole-buffer runs agree.
- Repo: github.com/saitawngpha/TinyASRAndroid (main). First CI run green 2027-01-01. Pushing .github/workflows needs a token with the `workflow` scope.
