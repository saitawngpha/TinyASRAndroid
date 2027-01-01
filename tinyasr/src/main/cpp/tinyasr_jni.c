// JNI bridge for com.saitawngpha.tinyasr.NativeTinyAsr: a thin 1:1 layer over tinyasr.h.
// Handles are C pointers as jlong. Text crosses as UTF-8 byte arrays (NUL-terminated on the way in), because JNI's
// own strings are "modified UTF-8" and would mangle characters outside the BMP.
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <string.h>

#include "tinyasr.h"

#define FN(name) Java_com_saitawngpha_tinyasr_NativeTinyAsr_##name
#define PTR(T, h) ((T *)(intptr_t)(h))
#define ERR_LEN 512

// Copies a NUL-terminated byte array from Kotlin; NULL for null. Free with release_bytes.
static const char *get_bytes(JNIEnv *env, jbyteArray a) {
    return a ? (const char *)(*env)->GetByteArrayElements(env, a, NULL) : NULL;
}
static void release_bytes(JNIEnv *env, jbyteArray a, const char *p) {
    if (a && p) (*env)->ReleaseByteArrayElements(env, a, (jbyte *)p, JNI_ABORT);
}
static jbyteArray to_bytes(JNIEnv *env, const char *s) {
    if (s == NULL) return NULL;
    jsize n = (jsize)strlen(s);
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *)s);
    return out;
}
// Hands tinyasr's error text back through the Kotlin-side buffer.
static void put_error(JNIEnv *env, jbyteArray err, const char *msg) {
    if (err == NULL) return;
    jsize cap = (*env)->GetArrayLength(env, err);
    jsize n = (jsize)strnlen(msg, (size_t)cap);
    (*env)->SetByteArrayRegion(env, err, 0, n, (const jbyte *)msg);
}

JNIEXPORT jint JNICALL FN(version)(JNIEnv *env, jclass cls) { return (jint)tinyasr_version(); }

// tinyasr.h: pin the calling thread to the big cores, then give that many threads. Returns 0 when unknown.
JNIEXPORT jint JNICALL FN(pinToBigCores)(JNIEnv *env, jclass cls) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++)
        if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    if (big > 0 && sched_setaffinity(0, sizeof set, &set) != 0) return 0;
    return big;
}

JNIEXPORT jlong JNICALL FN(loadFile)(JNIEnv *env, jclass cls, jbyteArray model, jbyteArray vad, jbyteArray err) {
    const char *m = get_bytes(env, model), *v = get_bytes(env, vad);
    char e[ERR_LEN] = {0};
    tinyasr_models *models = tinyasr_load_file(m, v, e, sizeof e);
    release_bytes(env, model, m);
    release_bytes(env, vad, v);
    if (models == NULL) put_error(env, err, e);
    return (jlong)(intptr_t)models;
}

JNIEXPORT jboolean JNICALL FN(setParaFile)(JNIEnv *env, jclass cls, jlong h, jbyteArray para, jbyteArray err) {
    const char *p = get_bytes(env, para);
    char e[ERR_LEN] = {0};
    int ok = tinyasr_set_para_file(PTR(tinyasr_models, h), p, e, sizeof e);
    release_bytes(env, para, p);
    if (!ok) put_error(env, err, e);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL FN(free)(JNIEnv *env, jclass cls, jlong h) { tinyasr_free(PTR(tinyasr_models, h)); }

JNIEXPORT void JNICALL FN(setThreads)(JNIEnv *env, jclass cls, jlong h, jint threads) {
    tinyasr_set_threads(PTR(tinyasr_models, h), (uint32_t)(threads < 1 ? 1 : threads));
}

JNIEXPORT jint JNICALL FN(chunkMs)(JNIEnv *env, jclass cls, jlong h) {
    return (jint)tinyasr_chunk_ms(PTR(tinyasr_models, h));
}

JNIEXPORT jint JNICALL FN(langCount)(JNIEnv *env, jclass cls, jlong h) {
    return (jint)tinyasr_lang_count(PTR(tinyasr_models, h));
}

JNIEXPORT jbyteArray JNICALL FN(lang)(JNIEnv *env, jclass cls, jlong h, jint i) {
    return to_bytes(env, tinyasr_lang(PTR(tinyasr_models, h), (uint32_t)i));
}

// MARK: live sessions

JNIEXPORT jlong JNICALL FN(sessionNew)(JNIEnv *env, jclass cls, jlong h, jbyteArray lang, jint beam, jboolean lowCpu,
                                       jbyteArray err) {
    const char *l = get_bytes(env, lang);
    char e[ERR_LEN] = {0};
    tinyasr_session *s =
        tinyasr_session_new(PTR(tinyasr_models, h), l, NULL, (uint32_t)beam, lowCpu ? 1 : 0, e, sizeof e);
    release_bytes(env, lang, l);
    if (s == NULL) put_error(env, err, e);
    return (jlong)(intptr_t)s;
}

JNIEXPORT jbyteArray JNICALL FN(sessionPush)(JNIEnv *env, jclass cls, jlong s, jfloatArray pcm, jint offset,
                                             jint count) {
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (samples == NULL) return NULL;
    const char *json = tinyasr_session_push(PTR(tinyasr_session, s), samples + offset, (size_t)count);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    return to_bytes(env, json);
}

JNIEXPORT jbyteArray JNICALL FN(sessionFinish)(JNIEnv *env, jclass cls, jlong s) {
    return to_bytes(env, tinyasr_session_finish(PTR(tinyasr_session, s)));
}

JNIEXPORT void JNICALL FN(sessionSetContext)(JNIEnv *env, jclass cls, jlong s, jbyteArray title, jbyteArray description,
                                             jbyteArray caption, jfloat score) {
    const char *t = get_bytes(env, title), *d = get_bytes(env, description), *c = get_bytes(env, caption);
    tinyasr_session_set_context(PTR(tinyasr_session, s), t, d, c, score);
    release_bytes(env, title, t);
    release_bytes(env, description, d);
    release_bytes(env, caption, c);
}

JNIEXPORT void JNICALL FN(sessionFree)(JNIEnv *env, jclass cls, jlong s) { tinyasr_session_free(PTR(tinyasr_session, s)); }

// MARK: files

JNIEXPORT jlong JNICALL FN(fileNew)(JNIEnv *env, jclass cls, jlong h, jbyteArray lang, jint beam, jbyteArray err) {
    const char *l = get_bytes(env, lang);
    char e[ERR_LEN] = {0};
    tinyasr_file *f = tinyasr_file_new(PTR(tinyasr_models, h), l, (uint32_t)beam, e, sizeof e);
    release_bytes(env, lang, l);
    if (f == NULL) put_error(env, err, e);
    return (jlong)(intptr_t)f;
}

JNIEXPORT void JNICALL FN(fileSetContext)(JNIEnv *env, jclass cls, jlong f, jbyteArray title, jbyteArray description,
                                          jbyteArray caption, jfloat score) {
    const char *t = get_bytes(env, title), *d = get_bytes(env, description), *c = get_bytes(env, caption);
    tinyasr_file_set_context(PTR(tinyasr_file, f), t, d, c, score);
    release_bytes(env, title, t);
    release_bytes(env, description, d);
    release_bytes(env, caption, c);
}

JNIEXPORT void JNICALL FN(filePush)(JNIEnv *env, jclass cls, jlong f, jfloatArray pcm, jint offset, jint count) {
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (samples == NULL) return;
    tinyasr_file_push(PTR(tinyasr_file, f), samples + offset, (size_t)count);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
}

JNIEXPORT void JNICALL FN(fileFinish)(JNIEnv *env, jclass cls, jlong f) { tinyasr_file_finish(PTR(tinyasr_file, f)); }

JNIEXPORT jbyteArray JNICALL FN(fileNext)(JNIEnv *env, jclass cls, jlong f) {
    return to_bytes(env, tinyasr_file_next(PTR(tinyasr_file, f)));
}

JNIEXPORT jfloat JNICALL FN(fileProgress)(JNIEnv *env, jclass cls, jlong f) {
    return tinyasr_file_progress(PTR(tinyasr_file, f));
}

JNIEXPORT void JNICALL FN(fileFree)(JNIEnv *env, jclass cls, jlong f) { tinyasr_file_free(PTR(tinyasr_file, f)); }
