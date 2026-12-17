package com.mobileclaude.app.update

import com.mobileclaude.app.data.AppUpdate
import com.mobileclaude.app.data.UpdateState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class UpdateTransferTest {
    @get:Rule val files = TemporaryFolder()
    private val bytes = "signed fixture".toByteArray()
    private val update = AppUpdate(47, "0.4.4", "https://github.com/example/app/releases/download/v1/test.apk",
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }, "更新")
    private var saved: String? = null
    private var launches = 0
    private var removed = false
    private var content = bytes
    private var state = TransferStatus(5, 10)
    private val queue = object : DownloadQueue {
        override fun enqueue(update: AppUpdate): Long { launches++; return 70 }
        override fun query(id: Long): TransferStatus {
            assertEquals(70L, id)
            assertFalse(removed)
            return state
        }
        override fun open(id: Long) = content.inputStream()
        override fun remove(id: Long) { removed = true }
    }
    private fun newSession() = UpdateTransfer(queue, files.root, { saved }, { saved = it })

    @Test fun restoresAfterBackgroundCompletionAndReusesVerifiedFile() {
        val app = newSession()
        val ticket = app.start(update)
        assertEquals(50, (app.poll(ticket) as UpdateState.Downloading).percent)
        state = TransferStatus(5, 10, waiting = true)
        assertTrue((app.poll(ticket) as UpdateState.Downloading).waiting)
        // The OS finishes the request while the UI observer and process are gone.
        state = TransferStatus(14, null, complete = true)
        val reopened = newSession()
        assertEquals(ticket, reopened.restore(46))
        assertEquals(ticket, reopened.start(update))
        val ready = reopened.poll(ticket) as UpdateState.Ready
        assertArrayEquals(bytes, File(ready.apkPath).readBytes())
        assertTrue(removed)
        assertEquals(ready, newSession().poll(ticket))
        assertEquals(1, launches)
        assertNull(newSession().restore(47))
        assertFalse(File(ready.apkPath).exists())
    }

    @Test fun failedIntegrityCheckNeverProducesInstallableCopy() {
        content = "bad data".toByteArray()
        state = TransferStatus(8, null, complete = true)
        val app = newSession()
        assertTrue(app.poll(app.start(update)) is UpdateState.Error)
        assertTrue(files.root.listFiles()!!.isEmpty())
        assertTrue(removed)
        assertNull(saved)
    }

    @Test fun oversizeOrCancelledTaskIsCleared() {
        val app = newSession()
        state = TransferStatus(4, 300L * 1024 * 1024)
        assertTrue(app.poll(app.start(update)) is UpdateState.Error)
        assertNull(saved)
        assertTrue(removed)
        removed = false
        state = TransferStatus(0, null, error = "已取消")
        assertEquals(UpdateState.Error("已取消"), app.poll(app.start(update)))
        assertNull(saved)
    }

    @Test fun explicitCancelAndCorruptRecordDoNotRestore() {
        val app = newSession()
        app.discard(app.start(update))
        assertTrue(removed)
        assertNull(newSession().restore(46))
        saved = "{"
        assertNull(newSession().restore(46))
        assertNull(saved)
    }
}
