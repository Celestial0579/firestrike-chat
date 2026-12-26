// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageFeedbackTest {

    private fun obj(json: String): JsonObject = OwuiJson.parseToJsonElement(json) as JsonObject

    @Test
    fun newRatingClearsReasonAndDetails() {
        val old = obj("""{"rating":1,"reason":"too_verbose","comment":"c","details":{"rating":8}}""")
        val changed = MessageFeedback.withRating(old, -1)
        assertEquals(-1, (changed["rating"] as JsonPrimitive).int)
        assertEquals(JsonNull, changed["reason"])
        assertEquals(JsonNull, changed["details"])
        // The comment stays, like in the web app.
        assertEquals("c", changed.str("comment"))
        // Same rating again: nothing is cleared.
        val same = MessageFeedback.withRating(old, 1)
        assertEquals("too_verbose", same.str("reason"))
    }

    @Test
    fun detailsOfTheCommentForm() {
        val a = MessageFeedback.withDetails(obj("""{"rating":1,"tags":["x"]}"""), "thorough_explanation", "Nice", 9)
        assertEquals(1, (a["rating"] as JsonPrimitive).int)
        assertEquals("thorough_explanation", a.str("reason"))
        assertEquals("Nice", a.str("comment"))
        assertEquals(9, (a.obj("details")!!["rating"] as JsonPrimitive).int)
        assertEquals(1, (a["tags"] as JsonArray).size)
        val b = MessageFeedback.withDetails(obj("""{"rating":-1}"""), null, "", null)
        assertEquals(JsonNull, b["reason"])
        assertEquals(JsonNull, b.obj("details")!!["rating"])
        assertEquals(0, (b["tags"] as JsonArray).size)
    }

    @Test
    fun readsTheStoredAnnotation() {
        val raw = obj("""{"annotation":{"rating":-1,"reason":"not_helpful","comment":"meh","details":{"rating":3}}}""")
        assertEquals(-1, MessageFeedback.rating(raw))
        assertEquals("not_helpful", MessageFeedback.reason(raw))
        assertEquals("meh", MessageFeedback.comment(raw))
        assertEquals(3, MessageFeedback.detailRating(raw))
        assertNull(MessageFeedback.rating(obj("{}")))
        assertNull(MessageFeedback.rating(obj("""{"annotation":{"rating":5}}""")))
    }

    @Test
    fun feedbackFormLikeTheWebApp() {
        val user = ChatMessage("u1", null, emptyList(), "user", "Hi", timestamp = 1)
        val a1 = ChatMessage("a1", "u1", emptyList(), "assistant", "One", model = "m1", timestamp = 2)
        val a2 = ChatMessage("a2", "u1", emptyList(), "assistant", "Two", model = "m2", timestamp = 3)
        val tree = ChatTree().add(user).add(a1).add(a2)
        val annotation = MessageFeedback.withRating(null, 1)
        val snapshot = obj("""{"id":"c1","title":"T","chat":{"history":{}}}""")
        val form = MessageFeedback.form(tree, "a2", annotation, "c1", snapshot, baseModelId = "base")
        assertEquals("rating", form.type)
        val data = form.data!!
        assertEquals(1, (data["rating"] as JsonPrimitive).int)
        assertEquals("m2", data.str("model_id"))
        assertEquals(listOf("m1"), (data["sibling_model_ids"] as JsonArray).map { (it as JsonPrimitive).content })
        val meta = form.meta!!
        assertEquals("m2", meta.str("model_id"))
        assertEquals("a2", meta.str("message_id"))
        assertEquals(2, (meta["message_index"] as JsonPrimitive).int)
        assertEquals("c1", meta.str("chat_id"))
        assertEquals("base", meta.obj("base_models")!!.str("m2"))
        assertEquals(snapshot, form.snapshot!!.obj("chat"))

        // Without siblings there is no sibling_model_ids, without snapshot no snapshot.
        val single = ChatTree().add(user).add(a1)
        val form2 = MessageFeedback.form(single, "a1", annotation, "c1", null, null)
        assertNull(form2.data!!["sibling_model_ids"])
        assertNull(form2.snapshot)
        assertEquals(JsonNull, form2.meta!!.obj("base_models")!!["m1"])
    }
}
