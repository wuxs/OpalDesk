package io.github.lengsukq.opaldesk.plugins

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Fixed official release channel; downloaded bytes have no authority until daemon verification. */
internal object OfficialPluginDownloads {
    const val MOONLIGHT_URL =
        "https://github.com/lengsukq/OpalDesk/releases/download/plugins-moonlight/opaldesk-moonlight.oplugin"
    const val IPV6_URL =
        "https://github.com/lengsukq/OpalDesk/releases/download/plugins-ipv6/opaldesk-ipv6.oplugin"
    private val allowedHosts = setOf("github.com", "release-assets.githubusercontent.com",
        "objects.githubusercontent.com", "github-releases.githubusercontent.com")

    internal fun allowed(uri: URI): Boolean =
        uri.scheme == "https" && uri.host in allowedHosts && uri.userInfo == null &&
            (uri.port == -1 || uri.port == 443) && uri.fragment == null

    suspend fun download(ctx: Context, id: String, progress: (Int?) -> Unit): File =
        downloadFile(ctx, id, false, progress)

    suspend fun manifest(ctx: Context, id: String): ByteArray {
        val file = downloadFile(ctx, id, true) {}
        try { return file.readBytes() } finally { file.delete() }
    }

    private suspend fun downloadFile(ctx: Context, id: String, metadata: Boolean, progress: (Int?) -> Unit): File {
        val descriptor = OfficialPluginCatalog.find(id) ?: throw IOException("Unknown official plugin")
        val asset = descriptor.releaseUrl
        val packageLimit = descriptor.maxDownloadBytes
        val url = if (metadata) asset + ".manifest" else asset
        val maxBytes = if (metadata) 2048L else packageLimit
        val file = File.createTempFile("$id-", ".oplugin", ctx.cacheDir)
        try {
            var uri = URI(url)
            repeat(5) {
                currentCoroutineContext().ensureActive()
                if (!allowed(uri)) throw IOException("Untrusted plugin redirect")
                val conn = uri.toURL().openConnection() as HttpsURLConnection
                try {
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 15_000
                    conn.readTimeout = 15_000
                    val status = conn.responseCode
                    if (status in listOf(301, 302, 303, 307, 308)) {
                        val target = conn.getHeaderField("Location") ?: throw IOException("Missing redirect")
                        uri = uri.resolve(target)
                        return@repeat
                    }
                    if (status != 200) throw IOException(if (status == 404) "not_published" else "HTTP $status")
                    val size = conn.contentLengthLong
                    if (size > maxBytes || size == 0L) throw IOException("Invalid plugin size")
                    var count = 0L
                    conn.inputStream.use { input ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                count += n
                                if (count > maxBytes) throw IOException("Plugin too large")
                                output.write(buffer, 0, n)
                                progress(if (size > 0) ((count * 100 / size).toInt()).coerceIn(0, 100) else null)
                            }
                        }
                    }
                    if (count == 0L || (size > 0 && count != size)) throw IOException("Incomplete plugin")
                    return file
                } finally { conn.disconnect() }
            }
            throw IOException("Too many plugin redirects")
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
    }
}
