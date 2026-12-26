// SPDX-License-Identifier: Apache-2.0
// JNI wrapper of the TensorFlow Lite microfrontend (src/main/cpp/wakeword_jni.c). Adapted from
// Ava (github.com/brownard/Ava, microfeatures/.../MicroFrontend.kt), Copyright brownard,
// Apache License 2.0. Changes: raw values instead of floats, no callback class, explicit load.
package io.github.celestial0579.owuiclient.data.wakeword

/**
 * Turns 16 kHz mono PCM into microWakeWord features: one frame of [FEATURES] values per 10 ms
 * (30 ms window, 40 mel channels, noise reduction, PCAN gain control, log scale). Not thread
 * safe; use one instance per listening session and [close] it.
 */
class MicroFrontend : AutoCloseable {
    private var handle: Long = nativeCreate()
    private val frame = IntArray(FEATURES)
    private val consumed = IntArray(1)

    init {
        check(handle != 0L) { "microfrontend could not be created" }
    }

    /** Feeds [count] samples; [onFrame] gets the raw values of every finished frame. */
    fun process(samples: ShortArray, count: Int, onFrame: (IntArray) -> Unit) {
        check(handle != 0L) { "microfrontend is closed" }
        var offset = 0
        while (offset < count) {
            val produced = nativeProcess(handle, samples, offset, count - offset, frame, consumed)
            check(produced >= 0) { "microfrontend failed" }
            if (produced == FEATURES) onFrame(frame)
            val used = consumed[0]
            if (used <= 0) break
            offset += used
        }
    }

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private external fun nativeCreate(): Long

    private external fun nativeDestroy(handle: Long)

    /**
     * Processes up to [count] samples from [offset]. Writes the number of samples used into
     * consumed[0] and the frame into [features]; returns the number of values written (0 when
     * no frame is finished yet), or -1 on error.
     */
    private external fun nativeProcess(
        handle: Long,
        samples: ShortArray,
        offset: Int,
        count: Int,
        features: IntArray,
        consumed: IntArray,
    ): Int

    companion object {
        const val FEATURES = 40
        const val SAMPLE_RATE = 16_000
        private const val LIBRARY = "owuiwakeword"

        @Volatile
        private var loaded: Boolean? = null

        /** Loads the native library once; false if this device/ABI has none. */
        fun load(): Boolean = loaded ?: synchronized(this) {
            val known = loaded
            if (known != null) return@synchronized known
            val ok = try {
                System.loadLibrary(LIBRARY)
                true
            } catch (e: UnsatisfiedLinkError) {
                false
            }
            loaded = ok
            ok
        }
    }
}
