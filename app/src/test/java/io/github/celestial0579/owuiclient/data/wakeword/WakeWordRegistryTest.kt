// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.wakeword

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordRegistryTest {

    private val valid = """
        {
          "type": "micro",
          "wake_word": "Hey Example",
          "author": "Someone",
          "model": "hey_example.tflite",
          "trained_languages": ["en"],
          "version": 2,
          "micro": {
            "probability_cutoff": 0.9,
            "feature_step_size": 10,
            "sliding_window_size": 4,
            "tensor_arena_size": 22000,
            "minimum_esphome_version": "2024.7.0"
          }
        }
    """.trimIndent()

    private val files = setOf("hey_example.json", "hey_example.tflite")

    @Test
    fun shippedManifestParses() {
        val dir = File("src/main/assets/" + WakeWordRegistry.ASSET_DIR)
        assertTrue("missing $dir (working dir ${File(".").absolutePath})", dir.isDirectory)
        val names = dir.list()!!.toList()
        val models = WakeWordRegistry.fromFiles(names) { File(dir, it).readText() }
        val model = requireNotNull(models.find { it.id == WakeWordRegistry.DEFAULT_ID }) { "default model not usable: $names" }
        assertEquals("hey_jarvis.tflite", model.modelFile)
        assertEquals("wakeword/hey_jarvis.tflite", model.modelAsset)
        assertEquals(0.97f, model.probabilityCutoff, 0f)
        assertEquals(5, model.slidingWindowSize)
        assertTrue(model.phrase.isNotBlank())
    }

    @Test
    fun parsesValidManifest() {
        val m = WakeWordRegistry.parse("hey_example", valid, files)!!
        assertEquals(WakeWordModel("hey_example", "Hey Example", "hey_example.tflite", 0.9f, 4), m)
    }

    @Test
    fun missingModelFileIsRejected() {
        assertNull(WakeWordRegistry.parse("hey_example", valid, setOf("hey_example.json")))
    }

    @Test
    fun unsupportedManifestsAreRejected() {
        assertNull(WakeWordRegistry.parse("hey_example", valid.replace("\"micro\",", "\"other\","), files))
        assertNull(WakeWordRegistry.parse("hey_example", valid.replace("\"version\": 2", "\"version\": 1"), files))
        assertNull(WakeWordRegistry.parse("hey_example", valid.replace("\"feature_step_size\": 10", "\"feature_step_size\": 20"), files))
        assertNull(WakeWordRegistry.parse("hey_example", valid.replace("0.9,", "1.5,"), files))
        assertNull(WakeWordRegistry.parse("hey_example", valid.replace("\"sliding_window_size\": 4", "\"sliding_window_size\": 0"), files))
        assertNull(WakeWordRegistry.parse("hey_example", valid.replace("\"Hey Example\"", "\"  \""), files))
    }

    @Test
    fun unsafeNamesAreRejected() {
        assertNull(WakeWordRegistry.parse("../x", valid, files))
        assertNull(WakeWordRegistry.parse("Hey Example", valid, files))
        val escaping = valid.replace("\"hey_example.tflite\"", "\"../hey_example.tflite\"")
        assertNull(WakeWordRegistry.parse("hey_example", escaping, files + "../hey_example.tflite"))
    }

    @Test
    fun brokenJsonIsRejected() {
        assertNull(WakeWordRegistry.parse("hey_example", "{", files))
        assertNull(WakeWordRegistry.parse("hey_example", "{\"type\": \"micro\"}", files))
        assertNull(WakeWordRegistry.parse("hey_example", "[]", files))
    }

    @Test
    fun secondModelIsPickedUpFromTheFolder() {
        val second = valid.replace("Hey Example", "Another Phrase").replace("hey_example.tflite", "another.tflite")
        val texts = mapOf("hey_example.json" to valid, "another.json" to second, "notes.txt" to "x")
        val names = listOf("hey_example.json", "hey_example.tflite", "another.json", "another.tflite", "notes.txt")
        val models = WakeWordRegistry.fromFiles(names) { texts[it] }
        assertEquals(listOf("another", "hey_example"), models.map { it.id })
        assertEquals(listOf("Another Phrase", "Hey Example"), models.map { it.phrase })
    }

    @Test
    fun unreadableManifestIsSkipped() {
        val models = WakeWordRegistry.fromFiles(files.toList()) { null }
        assertTrue(models.isEmpty())
    }

    @Test
    fun selectFallsBackToDefaultThenFirst() {
        val a = WakeWordModel("alpha", "Alpha", "alpha.tflite", 0.9f, 3)
        val d = WakeWordModel(WakeWordRegistry.DEFAULT_ID, "Default", "d.tflite", 0.9f, 3)
        assertEquals(a, WakeWordRegistry.select(listOf(a, d), "alpha"))
        assertEquals(d, WakeWordRegistry.select(listOf(a, d), "gone"))
        assertEquals(d, WakeWordRegistry.select(listOf(a, d), null))
        assertEquals(a, WakeWordRegistry.select(listOf(a), null))
        assertNull(WakeWordRegistry.select(emptyList(), null))
    }
}
