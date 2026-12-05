#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>

#include "gb.h"
#include "joypad.h"
#include "model.h"

static GB_gameboy_t *gameboy = NULL;

JNIEXPORT jboolean JNICALL
Java_com_retrogames_SameBoyNative_nativeLoadGame(JNIEnv *env, jobject thiz, jbyteArray rom)
{
    (void) thiz;
    if (!rom) return JNI_FALSE;
    const jsize length = (*env)->GetArrayLength(env, rom);
    if (length <= 0) return JNI_FALSE;
    jbyte *bytes = (*env)->GetByteArrayElements(env, rom, NULL);
    if (!bytes) return JNI_FALSE;

    if (gameboy) {
        GB_free(gameboy);
        GB_dealloc(gameboy);
        gameboy = NULL;
    }

    gameboy = GB_alloc();
    if (!gameboy || !GB_init(gameboy, GB_MODEL_CGB_E)) {
        if (gameboy) GB_dealloc(gameboy);
        gameboy = NULL;
        (*env)->ReleaseByteArrayElements(env, rom, bytes, JNI_ABORT);
        return JNI_FALSE;
    }

    GB_load_rom_from_buffer(gameboy, (const uint8_t *) bytes, (size_t) length);
    (*env)->ReleaseByteArrayElements(env, rom, bytes, JNI_ABORT);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_retrogames_SameBoyNative_nativeRunFrame(JNIEnv *env, jobject thiz)
{
    (void) env; (void) thiz;
    if (gameboy) GB_run_frame(gameboy);
}

JNIEXPORT jintArray JNICALL
Java_com_retrogames_SameBoyNative_nativeGetFrame(JNIEnv *env, jobject thiz)
{
    (void) thiz;
    if (!gameboy) return NULL;
    const uint32_t *pixels = GB_get_pixels_output(gameboy);
    if (!pixels) return NULL;
    const jsize count = 160 * 144;
    jintArray result = (*env)->NewIntArray(env, count);
    if (!result) return NULL;
    (*env)->SetIntArrayRegion(env, result, 0, count, (const jint *) pixels);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_retrogames_SameBoyNative_nativeGetFrameWidth(JNIEnv *env, jobject thiz)
{
    (void) env; (void) thiz;
    return gameboy ? 160 : 0;
}

JNIEXPORT jint JNICALL
Java_com_retrogames_SameBoyNative_nativeGetFrameHeight(JNIEnv *env, jobject thiz)
{
    (void) env; (void) thiz;
    return gameboy ? 144 : 0;
}

JNIEXPORT void JNICALL
Java_com_retrogames_SameBoyNative_nativeSetButton(JNIEnv *env, jobject thiz, jint button, jboolean pressed)
{
    (void) env; (void) thiz;
    if (gameboy && button >= 0 && button < GB_KEY_MAX) {
        GB_set_key_state(gameboy, (GB_key_t) button, pressed == JNI_TRUE);
    }
}

JNIEXPORT jbyteArray JNICALL
Java_com_retrogames_SameBoyNative_nativeGetBatterySave(JNIEnv *env, jobject thiz)
{
    (void) thiz;
    if (!gameboy) return NULL;
    const int size = GB_save_battery_size(gameboy);
    if (size <= 0) return (*env)->NewByteArray(env, 0);

    uint8_t *buffer = (uint8_t *) malloc((size_t) size);
    if (!buffer) return NULL;
    const int result = GB_save_battery_to_buffer(gameboy, buffer, (size_t) size);
    if (result != 0) {
        free(buffer);
        return NULL;
    }

    jbyteArray output = (*env)->NewByteArray(env, size);
    if (output) {
        (*env)->SetByteArrayRegion(env, output, 0, size, (const jbyte *) buffer);
    }
    free(buffer);
    return output;
}

JNIEXPORT jboolean JNICALL
Java_com_retrogames_SameBoyNative_nativeLoadBatterySave(JNIEnv *env, jobject thiz, jbyteArray data)
{
    (void) thiz;
    if (!gameboy || !data) return JNI_FALSE;
    const jsize length = (*env)->GetArrayLength(env, data);
    if (length <= 0) return JNI_FALSE;
    jbyte *bytes = (*env)->GetByteArrayElements(env, data, NULL);
    if (!bytes) return JNI_FALSE;
    GB_load_battery_from_buffer(gameboy, (const uint8_t *) bytes, (size_t) length);
    (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_retrogames_SameBoyNative_nativeClose(JNIEnv *env, jobject thiz)
{
    (void) env; (void) thiz;
    if (gameboy) {
        GB_free(gameboy);
        GB_dealloc(gameboy);
        gameboy = NULL;
    }
}
