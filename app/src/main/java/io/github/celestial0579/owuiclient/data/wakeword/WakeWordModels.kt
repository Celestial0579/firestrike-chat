// SPDX-License-Identifier: Apache-2.0
// Manifest format of the ESPHome microWakeWord model collection (models/v2/<id>.json); field
// names follow that format. Loading approach adapted from Ava (github.com/brownard/Ava,
// AssetWakeWordProvider.kt and models/WakeWord.kt), Copyright brownard, Apache License 2.0.
package io.github.celestial0579.owuiclient.data.wakeword

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One `<id>.json` manifest next to its `.tflite` model in `assets/wakeword/`. */
@Serializable
data class WakeWordManifest(
    val type: String,
    @SerialName("wake_word") val wakeWord: String,
    val model: String,
    val version: Int = 0,
    val micro: MicroSettings,
)

@Serializable
data class MicroSettings(
    @SerialName("probability_cutoff") val probabilityCutoff: Float,
    @SerialName("sliding_window_size") val slidingWindowSize: Int,
    @SerialName("feature_step_size") val featureStepSize: Int = WakeWordRegistry.FEATURE_STEP_MS,
)

/** A usable wake word model. [id] is the manifest file name without ".json". */
data class WakeWordModel(
    val id: String,
    val phrase: String,
    /** File name of the model inside [WakeWordRegistry.ASSET_DIR]. */
    val modelFile: String,
    val probabilityCutoff: Float,
    val slidingWindowSize: Int,
) {
    val modelAsset: String get() = WakeWordRegistry.ASSET_DIR + "/" + modelFile
}

/**
 * Finds the wake word models shipped in `assets/wakeword/`. A new phrase (for example an own
 * "Hey Firestrike" model) is added by dropping `<id>.json` and its `.tflite` file into that
 * folder; nothing else has to change.
 */
object WakeWordRegistry {
    const val ASSET_DIR = "wakeword"
    const val DEFAULT_ID = "hey_jarvis"

    /** The native feature frontend produces one 40-value frame every 10 ms. */
    const val FEATURE_STEP_MS = 10

    private const val SUPPORTED_TYPE = "micro"
    private const val MIN_VERSION = 2
    private const val MAX_WINDOW = 100
    private val ID = Regex("[a-z0-9_]{1,64}")
    private val MODEL_FILE = Regex("[A-Za-z0-9_.-]{1,96}\\.tflite")

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Parses the manifest [text] of [id]. Returns null for anything this app cannot run: other
     * model types, v1 models, another feature step, a missing model file or odd values.
     */
    fun parse(id: String, text: String, files: Set<String>): WakeWordModel? {
        if (!ID.matches(id)) return null
        val manifest = try {
            json.decodeFromString(WakeWordManifest.serializer(), text)
        } catch (e: IllegalArgumentException) {
            // SerializationException is an IllegalArgumentException
            return null
        }
        val micro = manifest.micro
        val phrase = manifest.wakeWord.trim()
        val ok = manifest.type == SUPPORTED_TYPE &&
            manifest.version >= MIN_VERSION &&
            phrase.isNotEmpty() &&
            MODEL_FILE.matches(manifest.model) &&
            manifest.model in files &&
            micro.featureStepSize == FEATURE_STEP_MS &&
            micro.probabilityCutoff > 0f && micro.probabilityCutoff < 1f &&
            micro.slidingWindowSize in 1..MAX_WINDOW
        if (!ok) return null
        return WakeWordModel(
            id = id,
            phrase = phrase,
            modelFile = manifest.model,
            probabilityCutoff = micro.probabilityCutoff,
            slidingWindowSize = micro.slidingWindowSize,
        )
    }

    /** All usable models among [files] (names in the asset folder), sorted by phrase. */
    fun fromFiles(files: List<String>, read: (String) -> String?): List<WakeWordModel> {
        val names = files.toSet()
        return files.asSequence()
            .filter { it.endsWith(".json") }
            .mapNotNull { name ->
                val text = read(name) ?: return@mapNotNull null
                parse(name.removeSuffix(".json"), text, names)
            }
            .sortedBy { it.phrase.lowercase() }
            .toList()
    }

    /** The model with [id], else the default model, else the first one. */
    fun select(models: List<WakeWordModel>, id: String?): WakeWordModel? =
        models.find { it.id == id } ?: models.find { it.id == DEFAULT_ID } ?: models.firstOrNull()
}
