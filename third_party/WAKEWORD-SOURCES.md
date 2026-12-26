# Wake word: third-party sources

Everything the on-device wake word ships that was not written for this project. Files are
copied unchanged (byte-identical to the pinned upstream commit) unless noted. Downloaded
2026-12-23.

## 1. LiteRT runtime (Gradle dependency)

| | |
|---|---|
| Artifact | `com.google.ai.edge.litert:litert:1.4.2` (pulls `com.google.ai.edge.litert:litert-api:1.4.2`) |
| Source | Google Maven, https://dl.google.com/android/maven2/com/google/ai/edge/litert/litert/1.4.2/ |
| License | Apache-2.0 (POM: "The Apache Software License, Version 2.0") |
| Pin | version in `gradle/libs.versions.toml`; downloaded by the Gradle build, not stored here |

## 2. Wake word model "hey_jarvis" (microWakeWord v2)

| | |
|---|---|
| Repository | https://github.com/esphome/micro-wake-word-models |
| Commit | `40ff33f57f8fc6ad71a75ef085abbf742495b225` (main, 2026-12-23) |
| License | Apache-2.0 for the whole repository including the `.tflite` weights and `.json` manifests (repository `NOTICE`: Copyright 2024-2026 Open Home Foundation) |
| Trademark | The Apache license grants no trademark rights; the phrase only names what the model detects. It must never appear in store texts or store graphics. |

| File in this repository | Upstream path | Size | sha256 |
|---|---|---|---|
| `app/src/main/assets/wakeword/hey_jarvis.tflite` | `models/v2/hey_jarvis.tflite` | 52272 | `21a7976add39ee24ec96c63d96b7aaa18e24d1d9824b963e451da8feb4b78b77` |
| `app/src/main/assets/wakeword/hey_jarvis.json` | `models/v2/hey_jarvis.json` | 388 | `b153867d818675d8abcc9dace474afe7f83551ae0d5a9b1d71a98681320185af` |

Download URLs: `https://raw.githubusercontent.com/esphome/micro-wake-word-models/40ff33f57f8fc6ad71a75ef085abbf742495b225/models/v2/hey_jarvis.tflite` and `.../hey_jarvis.json`
(the same files as `https://github.com/esphome/micro-wake-word-models/raw/main/models/v2/...` at that commit).

Model tensors (read from the file): input `int8 [1, 3, 40]`, scale 0.10196078, zero point -128;
output `uint8 [1, 1]`, scale 1/256, zero point 0. Manifest: probability_cutoff 0.97,
sliding_window_size 5, feature_step_size 10.

A further phrase is added by dropping `<id>.json` and its `.tflite` into `app/src/main/assets/wakeword/`
(see `WakeWordRegistry`); record its source here.

## 3. TensorFlow Lite microfrontend (feature extraction, C)

| | |
|---|---|
| Repository | https://github.com/tensorflow/tensorflow |
| Tag / commit | `v2.22.1`, commit `fde59a78b2b7d95140bcbec4d704db5e07739a1a` |
| Upstream path | `tensorflow/lite/experimental/microfrontend/lib/` |
| License | Apache-2.0 (header in every file; repository `LICENSE` copied to `app/src/main/cpp/microfrontend/LICENSE`) |
| Copied to | `app/src/main/cpp/microfrontend/tensorflow/lite/experimental/microfrontend/lib/` (same relative path, so the files' own includes work) |

Only the files needed to build the frontend were taken (no `*_io`, tests, `frontend_main`,
`frontend_memmap_*`, BUILD, README):

| File | sha256 |
|---|---|
| `bits.h` | `e1b749fc16c2e82e08235d7004931782f4538210bf29985381e65ac1b0885ad8` |
| `fft.cc` | `3b10f188c426a60932543c7192419048d56129123d0c0a89794346deb45a75aa` |
| `fft.h` | `5d730a623766027dc2326a5131c65be6ec8c6c900f34a2d05d726a9475eab509` |
| `fft_util.cc` | `a821659d769c547017ae9871c50c0566246455017cf27a5d925c41dd93cb812c` |
| `fft_util.h` | `bd613d33db3795a43ab27e2155f6a47611ecc83c6ec6ff2ae1bec338a49ec928` |
| `filterbank.c` | `ee5274e05be0ac58d9e185b9b074d3682c09aa88695130498441a99d53626e19` |
| `filterbank.h` | `46159287a955c8ead10d73bb5e94c18679f9a805454f09f3f6979b0678fe333e` |
| `filterbank_util.c` | `d511136f84e3650904cf82c7227bd9ddecb629e2f8a027a446b598c0e9113543` |
| `filterbank_util.h` | `63bafdec450bfc89278fd0c93a6015d109d38f04ec35743ab222c471fa6e3302` |
| `frontend.c` | `0598d172c3b75c81c55ca64652f5d179dba35939840af64af1b87b6200b64300` |
| `frontend.h` | `46ac313857158ea99148f648d4f3c45fca0e78b58757882b5b524803337a8fed` |
| `frontend_util.c` | `06f926fdb4276f93c2f9b6ba2a00a2273a5f4f9039b8007cf289ce6438b207bc` |
| `frontend_util.h` | `a46432fb2dfd0af985a3d20ede2f6c9e3c0501500fd155491006c867c49cdce1` |
| `log_lut.c` | `057c040484526b8a6f84e95bb040d90da3f48d93e846ab8aa1c8e9f46c812e08` |
| `log_lut.h` | `38bc096e21af8494866080d66438454da2382ee910edbd4a36b77eb9e824a3c0` |
| `log_scale.c` | `ffcc82bdb44df8e219c186f4137be1d90b9697ad98575fe48b4fc321958874dd` |
| `log_scale.h` | `2c90d6bc5fd5620f4b30e9ceb61fef689bac358819b56b2b2aec3f8120363150` |
| `log_scale_util.c` | `650875cbdfbbc89ae2627bfac7d29939d3d204822b1ddf2a8f6eaaf707cd2390` |
| `log_scale_util.h` | `c3d096b028a3cb1230c6895cc51212114c79a825ed91996c7b934293f81a241a` |
| `noise_reduction.c` | `73b688d001dea7e9d543cf9d51549ea8c2a163f3b6145e6158adf208c5eea8ac` |
| `noise_reduction.h` | `f5f9b8c303f9c28357bf5ba17867b483ee0a2bf9c1732dc740834a7ca6ce66aa` |
| `noise_reduction_util.c` | `116afa4b0fb79cc83aea1a2eaf023c1f76ca6b64c172aec2014f8495f499672e` |
| `noise_reduction_util.h` | `e02d09d5873e5a5826da1d73b6a972af49dddc23b54db7245e52a4ba07a4a445` |
| `pcan_gain_control.c` | `b0119d03931f312c10fce099cfef7e01874d5aad085069c1129de2c679e2cf60` |
| `pcan_gain_control.h` | `820ab1e4c8712661c0af4c5a579552b9cafb3ad6ea622329028a6f9430fbe575` |
| `pcan_gain_control_util.c` | `4481862cc4d2dd2c8267791334ea9589ece77657d29231e3417d7c88574361bb` |
| `pcan_gain_control_util.h` | `9715d7b9c03ae534f28fa4598da26621b99c17a049a28099ed7ea68a987876e5` |
| `window.c` | `9facbb75884f4bdd0f90d8d876e547d7213bb99344fa6ccb682e45290c36dbfa` |
| `window.h` | `e4ca258111c2b0ffbd9e702cb9586de095c5c86cca5709a13c1b85dc79026075` |
| `window_util.c` | `e81e2b7b7c284525f6ae80621f68e6a377c19bdb51fc4e2523f3884f0788bc13` |
| `window_util.h` | `d069df14ec078dcc45f61c4198fc050f0fe37439b1fd3c328400468a58e625a4` |
| `LICENSE` (repository root `LICENSE`, as `app/src/main/cpp/microfrontend/LICENSE`) | `71c6915d04265772a0339bed47276942c678b45cc01534210ebe6984fd1aec65` |

Download URL pattern: `https://raw.githubusercontent.com/tensorflow/tensorflow/fde59a78b2b7d95140bcbec4d704db5e07739a1a/tensorflow/lite/experimental/microfrontend/lib/<file>`.

## 4. KISS FFT (used by the microfrontend)

| | |
|---|---|
| Repository | https://github.com/mborgerding/kissfft |
| Tag / commit | `131.1.0`, commit `8f47a67f595a6641c566087bf5277034be64f24d` (the version TensorFlow v2.22.1 pins in `third_party/kissfft/workspace.bzl`) |
| License | BSD-3-Clause, Copyright (c) 2003-2010 Mark Borgerding (`COPYING` and `LICENSES/BSD-3-Clause` copied along) |
| Copied to | `app/src/main/cpp/microfrontend/kissfft/` |
| Build | compiled with `FIXED_POINT=16`, as TensorFlow's `kiss_fftr_16` target |

| File | sha256 |
|---|---|
| `kiss_fft.c` | `3e8af99313c7e94f952ac12db46d3d5c5dd4a9bf93e0c32d43efa5fe39724051` |
| `kiss_fft.h` | `9d6c7ddf520932c0aad669c86c064a24e571e594681be9f1491c14c9c9c75693` |
| `kiss_fftr.c` | `128b651120725e8d55f6b9edf5d44b06dc022b260894eac078c6ff8aa7159561` |
| `kiss_fftr.h` | `a0f72c1bddc3126d7a51ad80e965b58f6af77e4419aa882a0b11951e783632a8` |
| `_kiss_fft_guts.h` | `dd1731891d0fff0e297198847de39216c5c8b9677ea4fe53160d1f6c74218d40` |
| `kiss_fft_log.h` | `48b089fccb815b535dcbee88bbcabac702b5f29408563d2cc1d8a311be089afc` |
| `COPYING` | `a2840585f8411be8e6826a31ef15ae65c950bd74a2437a73b013398a934ad0c6` |
| `LICENSES/BSD-3-Clause` | `4d6bcab46f27d6d0c878e8305d4bdcfe040d52bf6656b9771f04c9fb9902c0ed` |

Download URL pattern: `https://raw.githubusercontent.com/mborgerding/kissfft/8f47a67f595a6641c566087bf5277034be64f24d/<file>`.

## 5. Adapted code: Ava

| | |
|---|---|
| Repository | https://github.com/brownard/Ava (read at commit `2c76f5106597b309ab97d4d586c24c5d872c85ae`, nothing downloaded) |
| License | Apache-2.0 |
| Adapted in | `app/src/main/cpp/wakeword_jni.c`, `app/src/main/cpp/CMakeLists.txt`, `data/wakeword/MicroFrontend.kt`, `WakeWordEngine.kt`, `WakeWordMath.kt`, `WakeWordModels.kt` (each file names the original and its changes) |
| Taken over | microfrontend configuration for microWakeWord v2, feature scale 0.0390625, input/output quantization, stride handling, sliding-window average against `probability_cutoff` |

## 6. Native build tools (build image only, not shipped)

Android NDK `27.0.12077973` and CMake `3.22.1` from the Android SDK repository (`sdkmanager`,
Android Software Development Kit License), installed in `tools/docker-build/Dockerfile` and
listed in `tools/docker-build/versions.lock`.
