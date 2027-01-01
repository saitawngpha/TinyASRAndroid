cmake_minimum_required(VERSION 3.22)
project(tinyasr_jni C)

# scripts/build-rust.sh puts the Rust static library per ABI and the C headers here.
set(TINYASR_RUST_DIR "${CMAKE_CURRENT_LIST_DIR}/../../../../build/rust" CACHE PATH "Output of scripts/build-rust.sh")
set(TINYASR_LIB "${TINYASR_RUST_DIR}/${ANDROID_ABI}/libtinyasr.a")
if(NOT EXISTS "${TINYASR_LIB}")
    message(FATAL_ERROR "${TINYASR_LIB} is missing: run scripts/build-rust.sh (Gradle's buildRust task does)")
endif()

add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES
    IMPORTED_LOCATION "${TINYASR_LIB}"
    INTERFACE_INCLUDE_DIRECTORIES "${TINYASR_RUST_DIR}/include")

add_library(tinyasr_jni SHARED tinyasr_jni.c)
target_compile_options(tinyasr_jni PRIVATE -O2 -Wall -Wextra -Wno-unused-parameter)
# Only the JNI functions are exported; the rest of the Rust library is stripped by the linker.
target_link_options(tinyasr_jni PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
target_link_libraries(tinyasr_jni PRIVATE tinyasr log dl m)
