// SPDX-License-Identifier: Apache-2.0
// Streaming microWakeWord v2 inference with LiteRT. Adapted from Ava
// (github.com/brownard/Ava: MicroWakeWordModel.kt, MicroWakeWordDetector.kt, TensorBuffer.kt),
// Copyright brownard, Apache License 2.0. Changes: single model, values clamped when quantized,
// int8 and uint8 outputs, warm-up after start, one LiteRT thread.
package io.github.celestial0579.owuiclient.data.wakeword

import android.content.res.AssetManager
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

/**
 * Runs one wake word model on microphone audio. The model is a streaming model: it keeps its
 * own state between calls and expects [stride] new feature frames (40 values each) per
 * inference. Not thread safe; create one per listening session (fresh model state) and close it.
 */
class WakeWordEngine private constructor(
    private val interpreter: Interpreter,
    private val frontend: MicroFrontend,
    model: WakeWordModel,
) : AutoCloseable {
    private val inputType: DataType
    private val inputQuant: QuantParams
    private val outputType: DataType
    private val outputQuant: QuantParams
    private val input: ByteBuffer
    private val valuesPerInference: Int
    private val output = Array(1) { ByteArray(1) }
    private val floatOutput = Array(1) { FloatArray(1) }
    private var filled = 0
    private val detector: SlidingWindowDetector

    /** Feature frames per inference (3 for the v2 models: one inference every 30 ms). */
    val stride: Int

    init {
        interpreter.allocateTensors()
        val inTensor = interpreter.getInputTensor(0)
        val shape = inTensor.shape()
        valuesPerInference = shape.fold(1) { acc, n -> acc * n }
        require(valuesPerInference > 0 && valuesPerInference % MicroFrontend.FEATURES == 0) {
            "unexpected input shape " + shape.joinToString("x")
        }
        stride = valuesPerInference / MicroFrontend.FEATURES
        inputType = inTensor.dataType()
        inputQuant = QuantParams(inTensor.quantizationParams().scale, inTensor.quantizationParams().zeroPoint)
        require(inputType == DataType.INT8 || inputType == DataType.UINT8 || inputType == DataType.FLOAT32) {
            "unsupported input type $inputType"
        }
        input = ByteBuffer.allocateDirect(valuesPerInference * inputType.byteSize()).order(ByteOrder.nativeOrder())

        val outTensor = interpreter.getOutputTensor(0)
        outputType = outTensor.dataType()
        outputQuant = QuantParams(outTensor.quantizationParams().scale, outTensor.quantizationParams().zeroPoint)
        require(outputType == DataType.UINT8 || outputType == DataType.INT8 || outputType == DataType.FLOAT32) {
            "unsupported output type $outputType"
        }
        require(inputType == DataType.FLOAT32 || inputQuant.scale > 0f) { "input tensor is not quantized" }
        require(outputType == DataType.FLOAT32 || outputQuant.scale > 0f) { "output tensor is not quantized" }

        // About one second of audio before the first decision, as ESPHome does.
        val warmup = WARMUP_FRAMES / stride
        detector = SlidingWindowDetector(model.probabilityCutoff, model.slidingWindowSize, warmup)
    }

    /** Feeds [count] PCM samples (16 kHz mono); true when the wake word was heard. */
    fun process(samples: ShortArray, count: Int): Boolean {
        var heard = false
        frontend.process(samples, count) { frame ->
            if (addFrame(frame)) heard = true
        }
        return heard
    }

    private fun addFrame(frame: IntArray): Boolean {
        for (raw in frame) {
            val value = Quantization.featureValue(raw)
            when (inputType) {
                DataType.INT8 -> input.put(Quantization.quantizeInt8(value, inputQuant))
                DataType.UINT8 -> input.put(Quantization.quantizeUint8(value, inputQuant))
                else -> input.putFloat(value)
            }
        }
        filled++
        if (filled < stride) return false
        filled = 0
        input.rewind()
        val probability = when (outputType) {
            DataType.FLOAT32 -> {
                interpreter.run(input, floatOutput)
                floatOutput[0][0]
            }
            DataType.INT8 -> {
                interpreter.run(input, output)
                Quantization.dequantizeInt8(output[0][0], outputQuant)
            }
            else -> {
                interpreter.run(input, output)
                Quantization.dequantizeUint8(output[0][0], outputQuant)
            }
        }
        input.clear()
        return detector.feed(probability)
    }

    override fun close() {
        interpreter.close()
        frontend.close()
    }

    companion object {
        private const val WARMUP_FRAMES = 100

        /**
         * Loads [model] from the app assets. Throws [IOException] for a missing model file and
         * [IllegalStateException] when the native frontend is not available on this device.
         */
        fun open(assets: AssetManager, model: WakeWordModel): WakeWordEngine {
            check(MicroFrontend.load()) { "native frontend not available" }
            val bytes = assets.open(model.modelAsset).use { it.readBytes() }
            val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            buffer.put(bytes)
            buffer.rewind()
            val options = Interpreter.Options().setNumThreads(1)
            val interpreter = try {
                Interpreter(buffer, options)
            } catch (e: IllegalArgumentException) {
                throw IOException("model could not be loaded", e)
            }
            val frontend = try {
                MicroFrontend()
            } catch (e: IllegalStateException) {
                interpreter.close()
                throw e
            }
            return try {
                WakeWordEngine(interpreter, frontend, model)
            } catch (e: IllegalArgumentException) {
                interpreter.close()
                frontend.close()
                throw IOException("model does not fit", e)
            }
        }
    }
}
