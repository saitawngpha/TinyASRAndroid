#!/bin/bash
# Runs the instrumented ModelTest on the connected device or emulator with a real model:
#   scripts/run-model-test.sh <model.tzf> <silero_vad.onnx> <audio> [language] [expected text]
# Copies the files into the test app's external files folder, then runs connectedDebugAndroidTest.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MODEL="$1"; VAD="$2"; AUDIO="$3"; LANGUAGE="${4:-en}"; EXPECTED="${5:-}"
ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
DIR=/sdcard/Android/data/com.saitawngpha.tinyasr.test/files
"$ADB" shell mkdir -p "$DIR"
"$ADB" push "$MODEL" "$DIR/model.tzf" > /dev/null
"$ADB" push "$VAD" "$DIR/silero_vad.onnx" > /dev/null
"$ADB" push "$AUDIO" "$DIR/sample.wav" > /dev/null
ARGS=(-Pandroid.testInstrumentationRunnerArguments.language="$LANGUAGE")
[ -z "$EXPECTED" ] || ARGS+=(-Pandroid.testInstrumentationRunnerArguments.expected="$EXPECTED")
cd "$ROOT"
./gradlew "${ARGS[@]}" :tinyasr:connectedDebugAndroidTest
