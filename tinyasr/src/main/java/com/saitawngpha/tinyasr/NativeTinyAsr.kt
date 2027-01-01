package com.saitawngpha.tinyasr

/**
 * The C API of tinyasr.h, one to one (src/main/cpp/tinyasr_jni.c). Handles are C pointers; 0 is NULL, which every
 * function accepts. Text goes in as NUL-terminated UTF-8 ([cString]) and comes out as UTF-8 bytes.
 * Not thread-safe per object: [TinyAsrEngine] makes every call on its own thread.
 */
internal object NativeTinyAsr {
    init {
        System.loadLibrary("tinyasr_jni")
    }

    const val ERROR_LENGTH = 512

    @JvmStatic external fun version(): Int
    @JvmStatic external fun pinToBigCores(): Int

    @JvmStatic external fun loadFile(model: ByteArray, vad: ByteArray, err: ByteArray): Long
    @JvmStatic external fun setParaFile(models: Long, para: ByteArray?, err: ByteArray): Boolean
    @JvmStatic external fun free(models: Long)
    @JvmStatic external fun setThreads(models: Long, threads: Int)
    @JvmStatic external fun chunkMs(models: Long): Int
    @JvmStatic external fun langCount(models: Long): Int
    @JvmStatic external fun lang(models: Long, index: Int): ByteArray?

    @JvmStatic external fun sessionNew(models: Long, lang: ByteArray, beam: Int, lowCpu: Boolean, err: ByteArray): Long
    @JvmStatic external fun sessionPush(session: Long, pcm: FloatArray, offset: Int, count: Int): ByteArray?
    @JvmStatic external fun sessionFinish(session: Long): ByteArray?
    @JvmStatic external fun sessionSetContext(
        session: Long, title: ByteArray?, description: ByteArray?, caption: ByteArray?, score: Float,
    )
    @JvmStatic external fun sessionFree(session: Long)

    @JvmStatic external fun fileNew(models: Long, lang: ByteArray, beam: Int, err: ByteArray): Long
    @JvmStatic external fun fileSetContext(
        file: Long, title: ByteArray?, description: ByteArray?, caption: ByteArray?, score: Float,
    )
    @JvmStatic external fun filePush(file: Long, pcm: FloatArray, offset: Int, count: Int)
    @JvmStatic external fun fileFinish(file: Long)
    @JvmStatic external fun fileNext(file: Long): ByteArray?
    @JvmStatic external fun fileProgress(file: Long): Float
    @JvmStatic external fun fileFree(file: Long)

    fun errorBuffer() = ByteArray(ERROR_LENGTH)
}

/** NUL-terminated UTF-8, for the C side. */
internal fun String.cString(): ByteArray = encodeToByteArray().let { it.copyOf(it.size + 1) }

/** Text up to the first NUL. */
internal fun ByteArray.decodeCString(): String {
    val end = indexOf(0).let { if (it < 0) size else it }
    return decodeToString(0, end)
}
