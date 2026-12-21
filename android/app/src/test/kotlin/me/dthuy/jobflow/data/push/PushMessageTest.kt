package me.dthuy.jobflow.data.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushMessageTest {
    @Test
    fun `reads feed_ready`() {
        assertEquals(PushMessage.FeedReady, PushMessage.parse(mapOf("type" to "feed_ready")))
    }

    @Test
    fun `reads new_matches with its count, which FCM sends as text`() {
        assertEquals(PushMessage.NewMatches(7), PushMessage.parse(mapOf("type" to "new_matches", "count" to "7")))
    }

    @Test
    fun `ignores a type this build does not know, so a newer server cannot break it`() {
        assertNull(PushMessage.parse(mapOf("type" to "evaluation_done", "count" to "1")))
        assertNull(PushMessage.parse(emptyMap()))
    }

    @Test
    fun `ignores new_matches without a positive count`() {
        assertNull(PushMessage.parse(mapOf("type" to "new_matches")))
        assertNull(PushMessage.parse(mapOf("type" to "new_matches", "count" to "0")))
        assertNull(PushMessage.parse(mapOf("type" to "new_matches", "count" to "many")))
    }
}
