#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include <mgba/core/core.h>
#include <mgba/gba/core.h>
#include <mgba/internal/gba/input.h>
#include <mgba-util/audio-buffer.h>
#include <mgba-util/image.h>
#include <mgba-util/vfs.h>

#define GBA_WIDTH 240
#define GBA_HEIGHT 160
#define GBA_MAX_ROM_SIZE (32u * 1024u * 1024u)
#define GBA_MAX_SAVE_SIZE (1024u * 1024u)

static struct mCore *gba_core;
static struct VFile *gba_rom_file;
static uint8_t *gba_rom_bytes;
static mColor *gba_video_buffer;
static uint32_t gba_keys;

static void gba_close(void)
{
    if (gba_core) {
        gba_core->deinit(gba_core); /* mGBA deinit releases the core allocation. */
        gba_core = NULL;
    }
    /* Once loadROM succeeds, mGBA owns and closes the VFile during core teardown. */
    gba_rom_file = NULL;
    free(gba_rom_bytes);
    gba_rom_bytes = NULL;
    free(gba_video_buffer);
    gba_video_buffer = NULL;
    gba_keys = 0;
}

JNIEXPORT jboolean JNICALL
Java_com_retrogames_GbaNative_nativeLoadGame(JNIEnv *env, jobject thiz, jbyteArray rom)
{
    (void) thiz;
    if (!rom) return JNI_FALSE;
    jsize length = (*env)->GetArrayLength(env, rom);
    if (length < 0xC0 || (uint32_t) length > GBA_MAX_ROM_SIZE) return JNI_FALSE;

    jbyte *source = (*env)->GetByteArrayElements(env, rom, NULL);
    if (!source) return JNI_FALSE;

    uint8_t *copy = (uint8_t *) malloc((size_t) length);
    if (!copy) {
        (*env)->ReleaseByteArrayElements(env, rom, source, JNI_ABORT);
        return JNI_FALSE;
    }
    memcpy(copy, source, (size_t) length);
    (*env)->ReleaseByteArrayElements(env, rom, source, JNI_ABORT);

    gba_close();
    gba_rom_bytes = copy;
    gba_rom_file = VFileFromConstMemory(gba_rom_bytes, (size_t) length);
    gba_core = mCoreCreate(mPLATFORM_GBA);
    if (!gba_rom_file || !gba_core || !gba_core->init(gba_core)) {
        gba_close();
        return JNI_FALSE;
    }

    if (!gba_core->loadROM(gba_core, gba_rom_file)) {
        gba_close();
        return JNI_FALSE;
    }

    gba_video_buffer = (mColor *) calloc((size_t) GBA_WIDTH * GBA_HEIGHT, sizeof(mColor));
    if (!gba_video_buffer) {
        gba_close();
        return JNI_FALSE;
    }
    gba_core->setVideoBuffer(gba_core, gba_video_buffer, GBA_WIDTH);
    if (gba_core->setAudioBufferSize) gba_core->setAudioBufferSize(gba_core, 2048);
    gba_core->reset(gba_core);
    gba_keys = 0;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_retrogames_GbaNative_nativeRunFrame(JNIEnv *env, jobject thiz)
{
    (void) env; (void) thiz;
    if (gba_core) {
        gba_core->setKeys(gba_core, gba_keys);
        gba_core->runFrame(gba_core);
    }
}

JNIEXPORT jboolean JNICALL
Java_com_retrogames_GbaNative_nativeCopyFrame(JNIEnv *env, jobject thiz, jintArray target)
{
    (void) thiz;
    if (!gba_core || !gba_video_buffer || !target) return JNI_FALSE;
    const jsize required = GBA_WIDTH * GBA_HEIGHT;
    if ((*env)->GetArrayLength(env, target) < required) return JNI_FALSE;

    jint converted[GBA_WIDTH * GBA_HEIGHT];
    for (int i = 0; i < required; ++i) {
        converted[i] = (jint) mColorConvert((uint32_t) gba_video_buffer[i],
                                             mCOLOR_NATIVE, mCOLOR_ARGB8);
    }
    (*env)->SetIntArrayRegion(env, target, 0, required, converted);
    return JNI_TRUE;
}

JNIEXPORT jint JNICALL
Java_com_retrogames_GbaNative_nativeReadAudio(JNIEnv *env, jobject thiz, jshortArray target)
{
    (void) thiz;
    if (!gba_core || !gba_core->getAudioBuffer || !target) return 0;
    jsize length = (*env)->GetArrayLength(env, target);
    if (length < 2) return 0;

    struct mAudioBuffer *buffer = gba_core->getAudioBuffer(gba_core);
    if (!buffer) return 0;
    size_t frames = (size_t) length / 2u;
    unsigned available = mAudioBufferAvailable(buffer);
    if (frames > available) frames = available;
    if (frames == 0) return 0;

    jshort *samples = (*env)->GetShortArrayElements(env, target, NULL);
    if (!samples) return 0;
    int produced = mAudioBufferRead(buffer, (int16_t *) samples, frames);
    (*env)->ReleaseShortArrayElements(env, target, samples, 0);
    return produced > 0 ? (jint) produced * 2 : 0;
}

JNIEXPORT jint JNICALL
Java_com_retrogames_GbaNative_nativeGetAudioSampleRate(JNIEnv *env, jobject thiz)
{
    (void) env; (void) thiz;
    return gba_core && gba_core->audioSampleRate ? (jint) gba_core->audioSampleRate(gba_core) : 32768;
}

JNIEXPORT jint JNICALL
Java_com_retrogames_GbaNative_nativeGetFrameWidth(JNIEnv *env, jobject thiz)
{
    (void) env; (void) thiz;
    return gba_core ? GBA_WIDTH : 0;
}

JNIEXPORT jint JNICALL
Java_com_retrogames_GbaNative_nativeGetFrameHeight(JNIEnv *env, jobject thiz)
{
    (void) env; (void) thiz;
    return gba_core ? GBA_HEIGHT : 0;
}

JNIEXPORT void JNICALL
Java_com_retrogames_GbaNative_nativeSetButton(JNIEnv *env, jobject thiz, jint button, jboolean pressed)
{
    (void) env; (void) thiz;
    if (!gba_core || button < 0 || button >= GBA_KEY_MAX) return;
    const uint32_t mask = 1u << (uint32_t) button;
    if (pressed == JNI_TRUE) gba_keys |= mask;
    else gba_keys &= ~mask;
    gba_core->setKeys(gba_core, gba_keys);
}

JNIEXPORT jbyteArray JNICALL
Java_com_retrogames_GbaNative_nativeGetBatterySave(JNIEnv *env, jobject thiz)
{
    (void) thiz;
    if (!gba_core || !gba_core->savedataClone) return NULL;
    void *save = NULL;
    size_t size = gba_core->savedataClone(gba_core, &save);
    if (!save || size == 0 || size > GBA_MAX_SAVE_SIZE) {
        free(save);
        return (*env)->NewByteArray(env, 0);
    }
    jbyteArray output = (*env)->NewByteArray(env, (jsize) size);
    if (output) (*env)->SetByteArrayRegion(env, output, 0, (jsize) size, (const jbyte *) save);
    free(save);
    return output;
}

JNIEXPORT jboolean JNICALL
Java_com_retrogames_GbaNative_nativeLoadBatterySave(JNIEnv *env, jobject thiz, jbyteArray data)
{
    (void) thiz;
    if (!gba_core || !data || !gba_core->savedataRestore) return JNI_FALSE;
    jsize size = (*env)->GetArrayLength(env, data);
    if (size <= 0 || (uint32_t) size > GBA_MAX_SAVE_SIZE) return JNI_FALSE;
    jbyte *bytes = (*env)->GetByteArrayElements(env, data, NULL);
    if (!bytes) return JNI_FALSE;
    bool restored = gba_core->savedataRestore(gba_core, bytes, (size_t) size, true);
    (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    return restored ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_retrogames_GbaNative_nativeClose(JNIEnv *env, jobject thiz)
{
    (void) env; (void) thiz;
    gba_close();
}
