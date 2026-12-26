// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every English string has a German translation with the same format arguments, and vice versa. */
class StringResourceParityTest {
    private val stringRegex = Regex("<string name=\"([a-z0-9_]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
    private val formatRegex = Regex("%\\d+\\$[sd]")

    private fun load(path: String): Map<String, String> {
        val file = File(path)
        assertTrue("missing $path (working dir ${File(".").absolutePath})", file.isFile)
        return stringRegex.findAll(file.readText()).associate { it.groupValues[1] to it.groupValues[2] }
    }

    @Test
    fun germanMatchesEnglish() {
        val en = load("src/main/res/values/strings.xml")
        val de = load("src/main/res/values-de/strings.xml")
        assertTrue(en.isNotEmpty())
        assertEquals(en.keys.sorted(), de.keys.sorted())
        for ((key, value) in en) {
            assertEquals(
                "format arguments of $key",
                formatRegex.findAll(value).map { it.value }.toList().sorted(),
                formatRegex.findAll(de.getValue(key)).map { it.value }.toList().sorted(),
            )
        }
    }
}
