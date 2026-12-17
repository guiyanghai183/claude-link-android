package com.mobileclaude.app.network

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DesktopApiTest {
    private val id = "3c7b6cf6-af2f-4bc5-8588-bc2c6a7711e5"
    private val sample = "claudelink://desktop/v1/192.168.1.10/31234/" + "a".repeat(64) + "/" + "b".repeat(64)
    @Test fun acceptsPrivateIpv4Only() {
        val target = DesktopPair.parse(sample)
        assertEquals(31234,target.port)
        assertEquals(sample,target.encode().decodeToString())
        for (host in listOf("0.0.0.0", "127.0.0.1", "169.254.169.254", "10.1.1.999", "192.168.1.10@host",
            "172.32.10.10", "example.net", "192.168.01.10", "8.8.8.8"))
            assertThrows(IllegalArgumentException::class.java) { DesktopPair.parse(sample.replace(target.host,host)) }
    }
    @Test fun acceptsVpnTargetsAndChecksSharedAddressBoundaries() {
        for (host in listOf("10.1.2.3","172.31.1.1","100.64.0.1","100.127.255.254")) {
            val pair = DesktopPair.parse(sample.replace("192.168.1.10",host).replace("31234","18766"))
            assertEquals(host, pair.host)
            assertEquals(18766, pair.port)
        }
        for (host in listOf("100.63.255.255","100.128.0.0"))
            assertThrows(IllegalArgumentException::class.java) { DesktopPair.parse(sample.replace("192.168.1.10",host)) }
    }
    @Test fun rejectsOtherCodesAndInvalidSecrets() {
        for (value in listOf(sample.dropLast(1),sample + "/extra",sample.replace("desktop","handoff"),
                sample.replace("31234","0"),sample.replace("31234","65536"))) {
            assertThrows(IllegalArgumentException::class.java) { DesktopPair.parse(value) }
        }
    }
    @Test fun storedIdentityCanMoveButQrCannotReplaceTheTrustedKey() {
        val old = DesktopPair.restore(sample)
        assertFalse(old.persistent)
        val saved = "paired-key/" + sample
        val current = DesktopPair.restore(saved)
        assertTrue(current.persistent)
        assertEquals(saved,current.encode().decodeToString())
        val moved = current.atAddress("10.10.1.1","18766")
        assertEquals("10.10.1.1",moved.host)
        assertEquals(current.pin,moved.pin)
        assertEquals(current.secret,moved.secret)
        assertTrue(moved.persistent)
        assertThrows(IllegalArgumentException::class.java) { DesktopPair.parse(saved) }
        assertThrows(IllegalArgumentException::class.java) { current.atAddress("8.8.8.8","18766") }
        assertThrows(IllegalArgumentException::class.java) { old.atAddress("10.10.1.1","18766") }
    }
    @Test fun restrictsLinksToChatGPT() {
        val data = DesktopIndex.read(JSONObject("""{"threads":[
            {"kind":"chatgpt","title":"ok","id":"$id"},
            {"kind":"chatgpt","title":"duplicate","id":"$id"},
            {"kind":"chatgpt","title":"bad","id":"https://example.org"},
            {"kind":"other","title":"unknown","id":"$id"}]}"""))
        val item = data.threads.single()
        assertEquals("https://chatgpt.com/c/$id",item.cloudUrl())
        assertThrows(IllegalArgumentException::class.java) { item.copy(kind="codex").cloudUrl() }
    }
    @Test fun messagesAllowVisibleRolesOnly() {
        val page = DesktopPage.read(JSONObject("""{"messages":[
            {"role":"tool","text":"internal"},{"role":"user","text":"hi"},{"role":"assistant","text":"hello"}
        ],"next":null}"""))
        assertNull(page.next)
        assertEquals(listOf("hi","hello"),page.messages.map { it.text })
    }
}
