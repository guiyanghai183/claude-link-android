package com.mobileclaude.app.network

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

private val uuidPattern = Regex("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")
private val hexPattern = Regex("[0-9a-f]{64}")

internal class DesktopPair private constructor(val host: String, val port: Int, val pin: String, val secret: String) {
    companion object {
        private const val STORED = "paired-key/"
        fun restore(value: String): DesktopPair =
            parse(value.removePrefix(STORED)).apply { persistent = value.startsWith(STORED) }

        private const val PREFIX = "claudelink://desktop/v1/"
        fun parse(value: String): DesktopPair {
            require(value.startsWith(PREFIX) && value.length < 220)
            val parts = value.removePrefix(PREFIX).split("/")
            require(parts.size == 4)
            val octets = parts[0].split(".").map {
                val number = it.toInt()
                require(number in 0..255 && number.toString() == it)
                number
            }
            require(octets.size == 4 && (octets[0] == 10 ||
                (octets[0] == 100 && octets[1] in 64..127) ||
                (octets[0] == 172 && octets[1] in 16..31) ||
                (octets[0] == 192 && octets[1] == 168)))
            val port = parts[1].toInt()
            require(port in 1024..65535 && hexPattern.matches(parts[2]) && hexPattern.matches(parts[3]))
            return DesktopPair(parts[0],port,parts[2],parts[3])
        }
    }

    // Resolve the route on each request, including refreshes after a VPN reconnect.
    private var open: (URL) -> HttpsURLConnection = { it.openConnection(Proxy.NO_PROXY) as HttpsURLConnection }

    fun routedBy(opener: (URL) -> HttpsURLConnection) = apply { open = opener }

    var persistent = false
        private set

    fun redeem(): DesktopPair {
        val result = request("/pair")
        val token = result.getString("access")
        require(hexPattern.matches(token))
        // The first handshake pins the entire QR certificate. Later ones can
        // follow renewed certificates signed with the original desktop key.
        val durable = result.optBoolean("persistent",false)
        val trustedPin = if (durable) result.getString("keyPin") else pin
        require(hexPattern.matches(trustedPin))
        return DesktopPair(host,port,trustedPin,token).routedBy(open).also { it.persistent = durable }
    }

    fun atAddress(newHost: String,newPort: String): DesktopPair {
        require(persistent)
        return restore(STORED + PREFIX + listOf(newHost.trim(),newPort.trim(),pin,secret).joinToString("/"))
            .routedBy(open)
    }

    fun encode() = ((if (persistent) STORED else "") + PREFIX +
        listOf(host, port, pin, secret).joinToString("/")).toByteArray()

    private val context by lazy {
        val expected = pin.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<X509Certificate>, auth: String) {
                throw CertificateException()
            }
            override fun checkServerTrusted(chain: Array<X509Certificate>, auth: String) {
                val leaf = chain.firstOrNull() ?: throw CertificateException()
                val received = MessageDigest.getInstance("SHA-256").digest(if (persistent) leaf.publicKey.encoded else leaf.encoded)
                if (!MessageDigest.isEqual(expected,received)) throw CertificateException("电脑证书不匹配")
                leaf.checkValidity()
            }
        }
        SSLContext.getInstance("TLS").apply { init(null,arrayOf(trust),null) }
    }

    private fun request(path: String, body: JSONObject? = null): JSONObject {
        val conn = open(URL("https://$host:$port$path"))
        try {
            conn.sslSocketFactory = context.socketFactory
            conn.requestMethod = "POST"
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10000
            conn.readTimeout = 25000
            conn.setRequestProperty("Authorization","Bearer $secret")
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(bytes) }
            }
            when (conn.responseCode) {
                200 -> Unit
                401 -> throw DesktopRejected("配对已解除或二维码已失效，请在电脑上重新配对")
                403 -> throw DesktopRejected("电脑没有开放续聊权限，请在电脑上检查共享设置")
                404 -> throw DesktopRejected("对话已不可用，请刷新列表")
                400 -> throw DesktopRejected("消息无效或太长")
                409 -> {
                    val message = runCatching {
                        conn.errorStream.bufferedReader().use { JSONObject(it.readText()).getString("error") }
                    }.getOrNull()
                    throw DesktopRejected(message ?: "当前无法提交，请刷新对话")
                }
                else -> throw IOException("电脑暂时无法读取这条记录")
            }
            val out = ByteArrayOutputStream()
            conn.inputStream.use { stream ->
                val buffer = ByteArray(16384)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (out.size()+count > 6*1024*1024) throw IOException("记录过大")
                    out.write(buffer,0,count)
                }
            }
            return JSONObject(out.toString("UTF-8"))
        } finally { conn.disconnect() }
    }

    fun turn(thread: DesktopThread, action: String, key: String? = null, text: String? = null): DesktopTurn {
        require(thread.kind == "codex" && uuidPattern.matches(thread.id))
        require(action in setOf("status", "stop", "send"))
        val body = if (action == "status") null else JSONObject().apply {
            require(key != null && uuidPattern.matches(key))
            put("requestId", key)
            if (action == "send") {
                require(!text.isNullOrBlank() && text.length <= 16000)
                put("text", text)
            }
        }
        return DesktopTurn.read(request("/codex/" + thread.id + "/" + action, body))
    }

    fun index() = DesktopIndex.read(request("/threads"))
    fun messages(thread: DesktopThread, offset: Int): DesktopPage {
        require(thread.kind in setOf("codex", "chatgpt") && uuidPattern.matches(thread.id) && offset in 0..2999)
        return DesktopPage.read(request("/" + thread.kind + "/" + thread.id + "/" + offset))
    }
}

internal data class DesktopThread(val kind: String,val id: String,val title: String,val updated: String,val readable: Boolean) {
    fun cloudUrl(): String {
        require(kind == "chatgpt" && uuidPattern.matches(id))
        return "https://chatgpt.com/c/$id"
    }
}

internal data class DesktopIndex(val threads: List<DesktopThread>,val notes: String,val codexChat: Boolean) {
    companion object {
        fun read(json: JSONObject): DesktopIndex {
            val arr = json.getJSONArray("threads")
            val rows = buildList {
                for (index in 0 until minOf(arr.length(),4000)) {
                    val row = arr.getJSONObject(index)
                    val kind = row.getString("kind")
                    val id = row.getString("id")
                    if (uuidPattern.matches(id) && kind in setOf("chatgpt","codex"))
                        add(DesktopThread(kind,id,row.getString("title").take(140),row.optString("updatedAt"),row.optBoolean("readable",kind == "codex")))
                }
            }
            val notes = json.optJSONArray("notes")
            return DesktopIndex(rows.distinctBy { it.kind + it.id },
                (0 until (notes?.length() ?: 0)).joinToString("\n") { notes!!.getString(it) }, json.optBoolean("codexChat",false))
        }
    }
}

internal data class DesktopMessage(val role: String, val text: String)
internal data class DesktopPage(val messages: List<DesktopMessage>, val next: Int?) {
    companion object {
        fun read(json: JSONObject): DesktopPage {
            val rows = json.getJSONArray("messages")
            return DesktopPage((0 until rows.length()).mapNotNull {
                val row = rows.getJSONObject(it)
                val role = row.getString("role")
                if (role == "assistant" || role == "user") DesktopMessage(role,row.getString("text")) else null
            }, json.optInt("next",-1).takeIf { it in 1..2999 })
        }
    }
}

internal class DesktopRejected(message: String) : IOException(message)

internal data class DesktopTurn(val status: String, val key: String, val prompt: String,
                                val text: String, val detail: String) {
    val active get() = status == "running"

    companion object {
        fun read(json: JSONObject): DesktopTurn {
            val status = json.getString("status")
            require(status in setOf("idle","running","completed","stopped","failed"))
            val id = json.optString("requestId","")
            require(status == "idle" || uuidPattern.matches(id))
            return DesktopTurn(status,id,json.optString("prompt",""),json.optString("text",""),
                json.optString("detail",""))
        }
    }
}
