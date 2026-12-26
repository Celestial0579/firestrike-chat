// SPDX-License-Identifier: Apache-2.0
//
// JNI bridge to the TensorFlow Lite microfrontend for the on-device wake word.
// Adapted from Ava (https://github.com/brownard/Ava, microfeatures/src/main/cpp/MicroFrontend.cpp),
// Copyright brownard, licensed under the Apache License, Version 2.0.
// Changes: plain C, all config values set after FrontendFillConfigWithDefaults, state freed on
// destroy, raw uint16 values returned (scaled in Kotlin), Java arrays instead of a direct buffer.
//
// Feature settings are the ones microWakeWord v2 models are trained with (same as ESPHome's
// micro_wake_word component and Ava): 30 ms window, 10 ms step, 40 channels, 125-7500 Hz.
// Kotlin side: io.github.celestial0579.owuiclient.data.wakeword.MicroFrontend

#include <jni.h>
#include <stdint.h>
#include <stdlib.h>

#include "tensorflow/lite/experimental/microfrontend/lib/frontend.h"
#include "tensorflow/lite/experimental/microfrontend/lib/frontend_util.h"

#define SAMPLE_RATE 16000
#define FEATURES 40
#define MAX_CHUNK 4096

JNIEXPORT jlong JNICALL
Java_io_github_celestial0579_owuiclient_data_wakeword_MicroFrontend_nativeCreate(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    struct FrontendConfig config;
    FrontendFillConfigWithDefaults(&config);
    config.window.size_ms = 30;
    config.window.step_size_ms = 10;
    config.filterbank.num_channels = FEATURES;
    config.filterbank.lower_band_limit = 125.0f;
    config.filterbank.upper_band_limit = 7500.0f;
    config.noise_reduction.smoothing_bits = 10;
    config.noise_reduction.even_smoothing = 0.025f;
    config.noise_reduction.odd_smoothing = 0.06f;
    config.noise_reduction.min_signal_remaining = 0.05f;
    config.pcan_gain_control.enable_pcan = 1;
    config.pcan_gain_control.strength = 0.95f;
    config.pcan_gain_control.offset = 80.0f;
    config.pcan_gain_control.gain_bits = 21;
    config.log_scale.enable_log = 1;
    config.log_scale.scale_shift = 6;

    struct FrontendState *state = (struct FrontendState *) calloc(1, sizeof(struct FrontendState));
    if (state == NULL) return 0;
    if (!FrontendPopulateState(&config, state, SAMPLE_RATE)) {
        FrontendFreeStateContents(state);
        free(state);
        return 0;
    }
    return (jlong) (intptr_t) state;
}

JNIEXPORT void JNICALL
Java_io_github_celestial0579_owuiclient_data_wakeword_MicroFrontend_nativeDestroy(JNIEnv *env, jobject thiz,
                                                                                  jlong handle) {
    (void) env;
    (void) thiz;
    struct FrontendState *state = (struct FrontendState *) (intptr_t) handle;
    if (state == NULL) return;
    FrontendFreeStateContents(state);
    free(state);
}

JNIEXPORT jint JNICALL
Java_io_github_celestial0579_owuiclient_data_wakeword_MicroFrontend_nativeProcess(JNIEnv *env, jobject thiz,
                                                                                  jlong handle, jshortArray samples,
                                                                                  jint offset, jint count,
                                                                                  jintArray features,
                                                                                  jintArray consumed) {
    (void) thiz;
    struct FrontendState *state = (struct FrontendState *) (intptr_t) handle;
    jint used = 0;
    if (state == NULL || offset < 0 || count < 0) return -1;
    if (count > MAX_CHUNK) count = MAX_CHUNK;
    if (count == 0) {
        (*env)->SetIntArrayRegion(env, consumed, 0, 1, &used);
        return 0;
    }

    int16_t chunk[MAX_CHUNK];
    (*env)->GetShortArrayRegion(env, samples, offset, count, (jshort *) chunk);
    if ((*env)->ExceptionCheck(env)) return -1;

    size_t read = 0;
    struct FrontendOutput out = FrontendProcessSamples(state, chunk, (size_t) count, &read);
    used = (jint) read;
    (*env)->SetIntArrayRegion(env, consumed, 0, 1, &used);
    if ((*env)->ExceptionCheck(env)) return -1;
    if (out.size == 0 || out.values == NULL) return 0;

    jint values[FEATURES];
    jint n = out.size < FEATURES ? (jint) out.size : FEATURES;
    for (jint i = 0; i < n; i++) values[i] = (jint) out.values[i];
    (*env)->SetIntArrayRegion(env, features, 0, n, values);
    if ((*env)->ExceptionCheck(env)) return -1;
    return n;
}
