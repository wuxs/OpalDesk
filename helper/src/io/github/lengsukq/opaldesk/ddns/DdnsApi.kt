package io.github.lengsukq.opaldesk.ddns

import kotlinx.coroutines.CancellationException
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.DdnsProviderExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** The only network surface: hard-coded HTTPS provider endpoints; no redirects, raw errors or credential logging. */
internal typealias DdnsHttpRequest = DdnsProviderExtension.Request
internal fun interface DdnsTransport {
    fun execute(request: DdnsHttpRequest): String
}

internal class HttpsDdnsTransport(private val active: () -> Boolean) : DdnsTransport {
    override fun execute(request: DdnsHttpRequest): String {
        if (!active()) throw CancellationException()
        val url = URL(request.url)
        if (url.protocol != "https" || url.userInfo != null || url.ref != null ||
            url.port !in listOf(-1, 443) || url.host !in setOf("api.cloudflare.com", "alidns.aliyuncs.com",
                "dnspod.tencentcloudapi.com", "www.duckdns.org") || request.method !in setOf("GET", "POST", "PATCH"))
            throw DdnsFailure(DdnsError.API_REJECTED)
        val connection = url.openConnection() as HttpsURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.requestMethod = request.method
            request.headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
            request.body?.let {
                val data = it.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(data.size)
                if (!active()) throw CancellationException()
                connection.outputStream.use { stream -> stream.write(data) }
            }
            if (!active()) throw CancellationException()
            if (connection.responseCode !in 200..299) throw DdnsFailure(DdnsError.API_REJECTED)
            connection.inputStream.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    if (!active() || Thread.currentThread().isInterrupted) throw CancellationException()
                    val n = stream.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > 256 * 1024) throw DdnsFailure(DdnsError.API_REJECTED)
                    out.write(buffer, 0, n)
                }
                out.toString("UTF-8")
            }
        } catch (e: CancellationException) { throw e }
        catch (e: DdnsFailure) { throw e }
        catch (_: Exception) { throw DdnsFailure(DdnsError.NETWORK) }
        finally { connection.disconnect() }
    }
}


/** Host validates normalized values and delegates only the provider-specific protocol. */
internal class DdnsApi(private val transport: DdnsTransport, private val provider: DdnsProviderExtension) {
    suspend fun update(config: DdnsConfig, rawAddress: String) = runInterruptible(Dispatchers.IO) {
        val c = DdnsValidation.validate(config)
        val address = DdnsValidation.normalizeIpv6(rawAddress) ?: throw DdnsFailure(DdnsError.NO_ADDRESS)
        try {
            provider.update(DdnsProviderExtension.Config(c.provider.name, c.hostname, c.zone, c.recordId, c.accessId, c.secret),
                address, DdnsProviderExtension.Transport { request -> transport.execute(request) })
        } catch (e: CancellationException) { throw e }
        catch (e: InterruptedException) { throw e }
        catch (e: DdnsFailure) { throw e }
        catch (e: DdnsProviderExtension.Failure) {
            throw DdnsFailure(DdnsError.entries.firstOrNull { it.name == e.code } ?: DdnsError.API_REJECTED)
        } catch (_: Exception) { throw DdnsFailure(DdnsError.API_REJECTED) }
        catch (_: LinkageError) { throw DdnsFailure(DdnsError.PLUGIN_UNAVAILABLE) }
    }
}
