// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import org.junit.Assert.assertEquals
import org.junit.Test

/** Default tools of a model (`info.meta.toolIds`) are preselected like in the web UI and can be deselected. */
class ModelToolDefaultsTest {

    private fun model(json: String): ModelDto = OwuiJson.decodeFromString(ModelDto.serializer(), json)

    @Test
    fun parsesToolIdsFromServerModel() {
        val m = model(
            """{"id":"helper","name":"Helper","info":{"meta":{"description":"d","toolIds":
            ["weather","calendar","mail","web","notes","home","files"],"capabilities":{"web_search":true}}}}""",
        )
        assertEquals(listOf("weather", "calendar", "mail", "web", "notes", "home", "files"), modelToolIds(m))
    }

    @Test
    fun modelWithoutToolIdsHasNone() {
        assertEquals(emptyList<String>(), modelToolIds(model("""{"id":"plain","info":{"meta":{}}}""")))
        assertEquals(emptyList<String>(), modelToolIds(model("""{"id":"raw"}""")))
        assertEquals(emptyList<String>(), modelToolIds(null))
    }

    @Test
    fun firstModelPreselectsItsDefaults() {
        assertEquals(listOf("weather", "mail"), mergeToolDefaults(emptyList(), emptyList(), listOf("weather", "mail")))
    }

    @Test
    fun modelChangeKeepsUserChoicesAndSwapsDefaults() {
        // Old model: weather + mail. The user removed mail and added notes. New model: weather + home.
        val current = listOf("weather", "notes")
        val result = mergeToolDefaults(current, oldDefaults = listOf("weather", "mail"), newDefaults = listOf("weather", "home"))
        assertEquals(listOf("notes", "weather", "home"), result)
    }

    @Test
    fun defaultTheUserRemovedStaysRemovedWhenTheNewModelHasItToo() {
        val result = mergeToolDefaults(emptyList(), oldDefaults = listOf("mail"), newDefaults = listOf("mail"))
        assertEquals(emptyList<String>(), result)
    }

    @Test
    fun switchingToAModelWithoutDefaultsDropsTheOldOnes() {
        val result = mergeToolDefaults(listOf("weather", "notes"), oldDefaults = listOf("weather"), newDefaults = emptyList())
        assertEquals(listOf("notes"), result)
    }
}
