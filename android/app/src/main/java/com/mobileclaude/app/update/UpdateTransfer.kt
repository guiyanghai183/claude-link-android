package com.mobileclaude.app.update

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.mobileclaude.app.data.AppUpdate
import com.mobileclaude.app.data.UpdateState
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

internal data class UpdateTicket(val id: Long, val update: AppUpdate) {
    fun encode(): String = JSONObject().apply {
        put("id", id)
        put("versionCode", update.versionCode)
        put("versionName", update.versionName)
        put("apkUrl", update.apkUrl)
        put("sha256", update.sha256)
        put("releaseNotes", update.releaseNotes)
    }.toString()

    companion object {
        fun decode(value: String): UpdateTicket {
            val json = JSONObject(value)
            return UpdateTicket(json.getLong("id"), AppUpdate(json.getInt("versionCode"),
                json.getString("versionName"), json.getString("apkUrl"), json.getString("sha256"),
                json.optString("releaseNotes")))
        }
    }
}

internal data class TransferStatus(val bytes: Long, val total: Long?, val complete: Boolean = false,
                                   val waiting: Boolean = false, val error: String? = null)

internal interface DownloadQueue {
    fun enqueue(update: AppUpdate): Long
    fun query(id: Long): TransferStatus
    fun open(id: Long): InputStream
    fun remove(id: Long)
}

internal class AndroidDownloads(private val context: Context) : DownloadQueue {
    private val manager get() = checkNotNull(context.getSystemService(DownloadManager::class.java)) {
        "请启用系统下载管理器"
    }

    override fun enqueue(update: AppUpdate): Long {
        // The OS owns this request, even while the screen is off or our process has exited.
        // Only the separate verified copy in filesDir is exposed through FileProvider.
        val request = DownloadManager.Request(Uri.parse(update.apkUrl))
            .setTitle("Claude Link ${update.versionName}")
            .setDescription("下载应用更新")
            .setMimeType("application/octet-stream")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, "updates", "${UUID.randomUUID()}.bin")
        return manager.enqueue(request)
    }

    override fun query(id: Long): TransferStatus {
        val cursor = manager.query(DownloadManager.Query().setFilterById(id))
            ?: throw IOException("暂时无法读取系统下载进度")
        cursor.use {
            if (!it.moveToFirst()) return TransferStatus(0, null, error = "更新下载已取消，请重新检查更新")
            fun number(key: String) = it.getLong(it.getColumnIndexOrThrow(key))
            val status = number(DownloadManager.COLUMN_STATUS).toInt()
            val error = if (status == DownloadManager.STATUS_FAILED) {
                when (val reason = number(DownloadManager.COLUMN_REASON).toInt()) {
                    DownloadManager.ERROR_INSUFFICIENT_SPACE -> "存储空间不足，请清理后重新下载"
                    else -> "系统下载失败（$reason），请检查网络并重新下载"
                }
            } else null
            return TransferStatus(number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR).coerceAtLeast(0),
                number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES).takeIf { size -> size > 0 },
                complete = status == DownloadManager.STATUS_SUCCESSFUL,
                waiting = status == DownloadManager.STATUS_PAUSED || status == DownloadManager.STATUS_PENDING,
                error = error)
        }
    }

    override fun open(id: Long): InputStream = ParcelFileDescriptor.AutoCloseInputStream(manager.openDownloadedFile(id))
    override fun remove(id: Long) { manager.remove(id) }
}

internal class UpdateTransfer(
    private val queue: DownloadQueue,
    private val directory: File,
    private val read: () -> String?,
    private val write: (String?) -> Unit,
) {
    private fun target(ticket: UpdateTicket) = File(directory, "update-${ticket.update.versionCode}.apk")

    fun restore(installedVersion: Int): UpdateTicket? {
        val encoded = read() ?: return null
        val ticket = runCatching { UpdateTicket.decode(encoded) }.getOrNull()
        if (ticket == null || ticket.id <= 0 || !ticket.update.sha256.matches(Regex("[a-f0-9]{64}"))) {
            write(null)
            return null
        }
        if (ticket.update.versionCode <= installedVersion) {
            discard(ticket)
            return null
        }
        return ticket
    }

    fun start(update: AppUpdate): UpdateTicket {
        val old = restore(0)
        if (old?.update == update) return old
        if (old != null) discard(old)
        val ticket = UpdateTicket(queue.enqueue(update), update)
        try {
            write(ticket.encode())
        } catch (e: Exception) {
            queue.remove(ticket.id)
            throw e
        }
        return ticket
    }

    fun discard(ticket: UpdateTicket) {
        runCatching { queue.remove(ticket.id) }
        target(ticket).delete()
        write(null)
    }

    fun poll(ticket: UpdateTicket): UpdateState {
        val update = ticket.update
        val file = target(ticket)
        val packageReady = UpdateState.Ready(update, file.absolutePath)
        if (file.isFile) {
            if (file.inputStream().use { verify(it, update) }) return packageReady
            file.delete()
        }
        val state = queue.query(ticket.id)
        val error = when {
            state.bytes > MAX_APK_BYTES || (state.total ?: 0) > MAX_APK_BYTES -> "更新包超过大小限制"
            else -> state.error
        }
        if (error != null) {
            discard(ticket)
            return UpdateState.Error(error)
        }
        if (!state.complete) return UpdateState.Downloading(update, state.bytes, state.total, state.waiting)

        directory.mkdirs()
        val part = File(directory, "update.part")
        try {
            if (!queue.open(ticket.id).use { verify(it, update, part) }) {
                discard(ticket)
                return UpdateState.Error("更新包 SHA-256 校验失败或大小无效，已停止安装")
            }
            if (!part.renameTo(file)) throw IOException("无法保存已校验的更新包")
            runCatching { queue.remove(ticket.id) }
            return packageReady
        } finally {
            part.delete()
        }
    }

    private fun verify(input: InputStream, update: AppUpdate, destination: File? = null): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        (destination?.outputStream()).use { out ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                size += count
                if (size > MAX_APK_BYTES) return false
                digest.update(buffer, 0, count)
                out?.write(buffer, 0, count)
            }
        }
        return size > 0 && digest.digest().joinToString("") { "%02x".format(it) } == update.sha256
    }

    companion object {
        private const val MAX_APK_BYTES = 250L * 1024 * 1024
    }
}
