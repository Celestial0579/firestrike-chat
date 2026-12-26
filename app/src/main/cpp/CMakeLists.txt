# SPDX-License-Identifier: Apache-2.0
# Native part of the on-device wake word: the TensorFlow Lite microfrontend (feature extraction)
# with KISS FFT in 16-bit fixed point, plus a small JNI bridge. Third-party sources, pins and
# licenses: third_party/WAKEWORD-SOURCES.md (repository root).
# Layout follows Ava's microfeatures module (github.com/brownard/Ava, Apache-2.0).
cmake_minimum_required(VERSION 3.22.1)
project(owuiwakeword C CXX)

set(MF ${CMAKE_CURRENT_SOURCE_DIR}/microfrontend)
set(MF_LIB ${MF}/tensorflow/lite/experimental/microfrontend/lib)

add_library(owuiwakeword SHARED
        wakeword_jni.c
        ${MF_LIB}/fft.cc
        ${MF_LIB}/fft_util.cc
        ${MF_LIB}/filterbank.c
        ${MF_LIB}/filterbank_util.c
        ${MF_LIB}/frontend.c
        ${MF_LIB}/frontend_util.c
        ${MF_LIB}/log_lut.c
        ${MF_LIB}/log_scale.c
        ${MF_LIB}/log_scale_util.c
        ${MF_LIB}/noise_reduction.c
        ${MF_LIB}/noise_reduction_util.c
        ${MF_LIB}/pcan_gain_control.c
        ${MF_LIB}/pcan_gain_control_util.c
        ${MF_LIB}/window.c
        ${MF_LIB}/window_util.c
        ${MF}/kissfft/kiss_fft.c
        ${MF}/kissfft/kiss_fftr.c
)

target_include_directories(owuiwakeword PRIVATE ${MF} ${MF}/kissfft)

# KISS FFT in 16-bit fixed point for every file, as TensorFlow builds it (kiss_fftr_16);
# fft.cc and fft_util.cc define the same value themselves.
target_compile_definitions(owuiwakeword PRIVATE FIXED_POINT=16)

# Only the JNI functions are exported; unused code is dropped to keep the APK small.
target_compile_options(owuiwakeword PRIVATE -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_options(owuiwakeword PRIVATE -Wl,--gc-sections)
target_link_libraries(owuiwakeword PRIVATE m)
