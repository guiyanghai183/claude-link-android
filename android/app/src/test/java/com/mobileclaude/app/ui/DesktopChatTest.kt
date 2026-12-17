package com.mobileclaude.app.ui

import com.mobileclaude.app.network.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DesktopChatTest {
    private val prompt = DesktopMessage("user","继续")
    private val answer = DesktopMessage("assistant","你好")
    private val running = DesktopTurn("running","key",prompt.text,answer.text,"")

    @Test fun oldConnectionsRemainReadOnly() {
        assertFalse(DesktopIndex.read(JSONObject("""{"threads":[]}""")).codexChat)
        assertTrue(DesktopIndex.read(JSONObject("""{"threads":[],"codexChat":true}""")).codexChat)
    }
    @Test fun handlesStreamingAndPersistedMessages() {
        val expected = listOf(prompt,answer)
        assertEquals(expected,withLiveMessages(emptyList(),running))
        assertEquals(expected,withLiveMessages(listOf(prompt),running))
        assertEquals(expected,withLiveMessages(expected,running.copy(status="completed")))
        assertEquals(expected,withLiveMessages(expected,DesktopTurn.read(JSONObject("""{"status":"idle"}"""))))
    }
    @Test fun rejectsUnknownTurnStateAndBadIdentifier() {
        assertThrows(IllegalArgumentException::class.java) { DesktopTurn.read(JSONObject("""{"status":"bogus"}""")) }
        assertThrows(IllegalArgumentException::class.java) { DesktopTurn.read(JSONObject("""{"status":"running","requestId":"wrong"}""")) }
    }
}
