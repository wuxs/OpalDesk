package io.github.lengsukq.opaldesk.automation

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Loopback-only access with explicit, ephemeral session grants. Never hosted by the privileged daemon. */
internal class LocalMcpServer(private val protocol: LocalMcpProtocol, private val requestedPort: Int = 8766) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val secret = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
    private val server = ServerSocket()
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val workers = ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, ArrayBlockingQueue(2)) { r ->
        Thread(r, "OpalMcpWorker").apply { isDaemon = true }
    }
    internal data class AuditEntry(val timestampMs: Long, val event: String)
    private val audit = ArrayDeque<AuditEntry>()
    val port: Int get() = server.localPort
    val bearerToken: String get() = secret

    fun start() {
        check(!closed.get())
        server.reuseAddress = true
        server.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), requestedPort), 4)
        Thread({
            while (!closed.get()) {
                val socket = try { server.accept() } catch (_: IOException) { break }
                sockets.add(socket)
                if (closed.get()) {
                    sockets.remove(socket)
                    socket.close()
                    break
                }
                try {
                    workers.execute {
                        try { socket.use { serve(it) } }
                        catch (_: Exception) { /* Do not log request bodies or tokens. */ }
                        finally { sockets.remove(socket) }
                    }
                } catch (_: java.util.concurrent.RejectedExecutionException) {
                    sockets.remove(socket)
                    socket.close()
                }
            }
        }, "OpalMcpAccept").apply { isDaemon = true; start() }
    }

    private fun record(event: String) = synchronized(audit) {
        if (audit.size >= 100) audit.removeFirst()
        audit.addLast(AuditEntry(System.currentTimeMillis(), event))
        protocol.auditEvent(event)
    }

    fun auditSnapshot(): List<AuditEntry> = synchronized(audit) { audit.toList() }

    private fun serve(socket: Socket) {
        socket.soTimeout = 3000
        val input = BufferedInputStream(socket.getInputStream())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        var bytes = 0
        fun line(): String {
            val out = ByteArrayOutputStream()
            while (true) {
                if (++bytes > 8192 || System.nanoTime() > deadline) throw IOException("Header limit")
                val b = input.read()
                if (b < 0) throw IOException("EOF")
                if (b == 13) {
                    if (input.read() != 10) throw IOException("Malformed line")
                    return out.toString("US-ASCII")
                }
                if (b !in 32..126 && b != 9) throw IOException("Malformed header")
                out.write(b)
            }
        }
        fun respond(code: String, body: String = "", extra: String = "") {
            val data = body.toByteArray(Charsets.UTF_8)
            socket.getOutputStream().apply {
                write(("HTTP/1.1 " + code + "\r\nConnection: close\r\nCache-Control: no-store\r\n" +
                    "Content-Type: application/json\r\nContent-Length: " + data.size + "\r\n" + extra + "\r\n")
                    .toByteArray(Charsets.US_ASCII))
                write(data)
                flush()
            }
        }
        val request = line().split(" ")
        if (request.size != 3 || request[2] != "HTTP/1.1") return respond("400 Bad Request")
        val headers = HashMap<String, String>()
        while (true) {
            val header = line()
            if (header.isEmpty()) break
            val colon = header.indexOf(':')
            if (colon <= 0) return respond("400 Bad Request")
            val key = header.substring(0, colon).lowercase(Locale.ROOT)
            if (!key.matches(Regex("[a-z0-9-]+")) || headers.containsKey(key)) return respond("400 Bad Request")
            headers[key] = header.substring(colon + 1).trim()
        }
        val originAllowed = headers["host"] in setOf("127.0.0.1:$port", "localhost:$port") && !headers.containsKey("origin")
        val authorized = MessageDigest.isEqual(headers["authorization"].orEmpty().toByteArray(Charsets.UTF_8),
            "Bearer $secret".toByteArray(Charsets.UTF_8))
        if (request[1] != "/mcp") return respond("404 Not Found")
        if (request[0] != "POST") return respond("405 Method Not Allowed", extra = "Allow: POST\r\n")
        if (headers.containsKey("transfer-encoding") || headers.containsKey("content-encoding")) return respond("400 Bad Request")
        val version = headers["mcp-protocol-version"]
        if (version != null && version !in LocalMcpProtocol.supportedVersions) return respond("400 Bad Request")
        if (headers["content-type"]?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) != "application/json") return respond("415 Unsupported Media Type")
        val length = headers["content-length"]?.toIntOrNull() ?: return respond("411 Length Required")
        if (length !in 1..32768) return respond("413 Payload Too Large")
        val body = ByteArray(length)
        var offset = 0
        while (offset < length) {
            if (System.nanoTime() > deadline || closed.get()) return
            val count = input.read(body, offset, length - offset)
            if (count < 0) return
            offset += count
        }
        // Consume only a bounded, time-limited body before rejecting a well-framed
        // request. Closing with unread TCP data can reset the error response.
        if (!originAllowed) {
            record("rejected_origin_or_host")
            return respond("403 Forbidden")
        }
        if (!authorized) {
            record("rejected_auth")
            return respond("401 Unauthorized", extra = "WWW-Authenticate: Bearer\r\n")
        }
        val json = try { JSONObject(String(body, Charsets.UTF_8)) } catch (_: Exception) {
            return respond("400 Bad Request")
        }
        if (closed.get()) return
        val method = json.optString("method")
        record(if (method in setOf("initialize", "ping", "tools/list", "tools/call", "notifications/initialized")) method else "unknown_method")
        val result = runBlocking { protocol.handle(json) }
        if (closed.get()) return
        if (result == null) respond("202 Accepted") else respond("200 OK", result.toString())
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        protocol.revoke()
        runCatching { server.close() }
        sockets.forEach { runCatching { it.close() } }
        workers.shutdownNow()
    }
}
