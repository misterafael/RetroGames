#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "libretro.h"

/*
 * JNI bridge for the pinned SameBoy libretro core.
 * The Kotlin layer will own lifecycle and rendering. This bridge intentionally
 * exposes only the Game Boy controls and does not access storage paths directly.
 */

static bool core_initialized = false;
static bool game_loaded = false;
static bool frame_ready = false;
static unsigned frame_width = 160;
static unsigned frame_height = 144;
static uint32_t *frame_pixels = NULL;
static size_t frame_capacity = 0;
static bool input_pressed[RETRO_DEVICE_ID_JOYPAD_R + 1];

static bool environment_callback(unsigned command, void *data) {
    switch (command) {
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
            return data && (*(enum retro_pixel_format *) data == RETRO_PIXEL_FORMAT_XRGB8888);
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            if (data) {
                *(bool *) data = true;
                return true;
            }
            return false;
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
        case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
            if (data) {
                *(const char **) data = NULL;
                return true;
            }
            return false;
        default:
            return false;
    }
}

static void video_callback(const void *data, unsigned width, unsigned height, size_t pitch) {
    if (!data || width == 0 || height == 0 || pitch < width * sizeof(uint32_t)) {
        frame_ready = false;
        return;
    }
    const size_t required = (size_t) width * height;
    if (required > frame_capacity) {
        uint32_t *resized = (uint32_t *) realloc(frame_pixels, required * sizeof(uint32_t));
        if (!resized) {
            frame_ready = false;
            return;
        }
        frame_pixels = resized;
        frame_capacity = required;
    }
    for (unsigned y = 0; y < height; ++y) {
        memcpy(frame_pixels + (size_t) y * width,
               (const uint8_t *) data + (size_t) y * pitch,
               (size_t) width * sizeof(uint32_t));
    }
    frame_width = width;
    frame_height = height;
    frame_ready = true;
}

static void audio_sample_callback(int16_t left, int16_t right) {
    (void) left;
    (void) right;
}

static size_t audio_batch_callback(const int16_t *data, size_t frames) {
    (void) data;
    return frames;
}

static void input_poll_callback(void) {}

static int16_t input_state_callback(unsigned port, unsigned device,
                                    unsigned index, unsigned id) {
    (void) index;
    if (port != 0 || device != RETRO_DEVICE_JOYPAD || id >=
        sizeof(input_pressed) / sizeof(input_pressed[0])) {
        return 0;
    }
    return input_pressed[id] ? 1 : 0;
}

static void initialize_core(void) {
    if (core_initialized) return;
    retro_set_environment(environment_callback);
    retro_set_video_refresh(video_callback);
    retro_set_audio_sample(audio_sample_callback);
    retro_set_audio_sample_batch(audio_batch_callback);
    retro_set_input_poll(input_poll_callback);
    retro_set_input_state(input_state_callback);
    retro_init();
    core_initialized = true;
}

JNIEXPORT jboolean JNICALL
Java_com_retrogames_SameBoyNative_nativeLoadGame(JNIEnv *env, jobject thiz, jbyteArray rom) {
    (void) thiz;
    if (!rom) return JNI_FALSE;
    initialize_core();
    if (game_loaded) {
        retro_unload_game();
        game_loaded = false;
    }
    jsize length = (*env)->GetArrayLength(env, rom);
    if (length <= 0) return JNI_FALSE;
    jbyte *bytes = (*env)->GetByteArrayElements(env, rom, NULL);
    if (!bytes) return JNI_FALSE;

    struct retro_game_info info;
    memset(&info, 0, sizeof(info));
    info.data = bytes;
    info.size = (size_t) length;
    bool loaded = retro_load_game(&info);
    (*env)->ReleaseByteArrayElements(env, rom, bytes, JNI_ABORT);
    game_loaded = loaded;
    frame_ready = false;
    return loaded ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_retrogames_SameBoyNative_nativeRunFrame(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    if (game_loaded) retro_run();
}

JNIEXPORT jintArray JNICALL
Java_com_retrogames_SameBoyNative_nativeGetFrame(JNIEnv *env, jobject thiz) {
    (void) thiz;
    if (!frame_ready || !frame_pixels) return NULL;
    const size_t count = (size_t) frame_width * frame_height;
    if (count > (size_t) INT32_MAX) return NULL;
    jintArray result = (*env)->NewIntArray(env, (jsize) count);
    if (!result) return NULL;
    (*env)->SetIntArrayRegion(env, result, 0, (jsize) count, (const jint *) frame_pixels);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_retrogames_SameBoyNative_nativeGetFrameWidth(JNIEnv *env, jobject thiz) {
    (void) env; (void) thiz;
    return (jint) frame_width;
}

JNIEXPORT jint JNICALL
Java_com_retrogames_SameBoyNative_nativeGetFrameHeight(JNIEnv *env, jobject thiz) {
    (void) env; (void) thiz;
    return (jint) frame_height;
}

JNIEXPORT void JNICALL
Java_com_retrogames_SameBoyNative_nativeSetButton(JNIEnv *env, jobject thiz, jint button, jboolean pressed) {
    (void) env; (void) thiz;
    if (button >= 0 && button < (jint) (sizeof(input_pressed) / sizeof(input_pressed[0]))) {
        input_pressed[button] = pressed == JNI_TRUE;
    }
}

JNIEXPORT void JNICALL
Java_com_retrogames_SameBoyNative_nativeClose(JNIEnv *env, jobject thiz) {
    (void) env; (void) thiz;
    if (game_loaded) {
        retro_unload_game();
        game_loaded = false;
    }
    if (core_initialized) {
        retro_deinit();
        core_initialized = false;
    }
    free(frame_pixels);
    frame_pixels = NULL;
    frame_capacity = 0;
    frame_ready = false;
    memset(input_pressed, 0, sizeof(input_pressed));
}
