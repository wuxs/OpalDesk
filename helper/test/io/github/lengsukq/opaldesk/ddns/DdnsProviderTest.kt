package io.github.lengsukq.opaldesk.ddns

import kotlinx.coroutines.runBlocking
import io.github.lengsukq.opaldesk.extensions.ipv6.DdnsProviderImpl
import io.github.lengsukq.opaldesk.extensions.ipv6.DdnsSignatures
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.URLDecoder
import java.time.Instant

class DdnsProviderTest {
    private val ip = "240e:1234::abcd"
    private val addr = DdnsValidation.normalizeIpv6(ip)!!
    private val cloudId = "b".repeat(32)
    private val host = "phone.example.com"
    private val key = "test-secret"

    private fun config(provider: DdnsProvider): DdnsConfig = when (provider) {
        DdnsProvider.CLOUDFLARE -> DdnsConfig(provider, host, "a".repeat(32), cloudId, "", key, true)
        DdnsProvider.ALIYUN -> DdnsConfig(provider, host, "", "123456", "test-id", key, true)
        DdnsProvider.DNSPOD -> DdnsConfig(provider, host, "example.com", "123", "test-id", key, true)
        DdnsProvider.DUCKDNS -> DdnsConfig(provider, "myphone.duckdns.org", "", "", "", key, true)
    }
    private class FakeTransport(vararg responses: String) : DdnsTransport {
        val requests = mutableListOf<DdnsHttpRequest>()
        private val queue = ArrayDeque(responses.toList())
        override fun execute(request: DdnsHttpRequest): String {
            requests += request
            return queue.removeFirst()
        }
    }

    private fun parseForm(body: String): Map<String, String> =
        body.split('&').associate { part ->
            val (k, v) = part.split('=', limit = 2)
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }

    private fun rejected(kind: DdnsError, block: suspend () -> Unit) = runBlocking {
        try { block(); fail("Expected $kind") }
        catch (e: DdnsFailure) { assertEquals(kind, e.kind) }
    }

    @Test fun independentSigningVectors() {
        val form = DdnsSignatures.aliForm("DescribeDomainRecordInfo", mapOf("RecordId" to "123456"),
            "test-id", key, Instant.parse("2026-12-05T12:00:00Z"), "test-nonce")
        assertEquals("4lBSQqVGbXRRTVHnP1fDJUWL9ng=", parseForm(form)["Signature"])
        val headers = DdnsSignatures.tencentHeaders("DescribeRecord", """{"Domain":"example.com","RecordId":123}""",
            "test-id", key, 1796472000)
        assertTrue(headers.getValue("Authorization").endsWith("Signature=745d50319c6e6b4294170ca3eaf89d7bee7f2d2df920d436cd83f89a874d4512"))
        assertEquals("%20%2A~%2B", DdnsSignatures.encode(" *~+"))
    }

    @Test fun onlyUsableIpv6AndExactRecordNames() {
        for (invalid in listOf("192.168.0.2", "::1", "fe80::2", "fd00::1", "2001:db8::1", "ff02::1", "example.com", "240e::1%wlan0")) {
            assertNull(invalid, DdnsValidation.normalizeIpv6(invalid))
        }
        assertTrue(DdnsValidation.sameAddress(ip, addr))
        assertEquals("example.com", DdnsValidation.recordName("example.com", "@"))
        assertEquals(host, DdnsValidation.recordName("example.com", "phone"))
        assertNull(DdnsValidation.hostname("foo.example.com/path"))
        assertNull(DdnsValidation.hostname("127.0.0.1"))
        rejected(DdnsError.INVALID_CONFIG) { DdnsValidation.validate(config(DdnsProvider.DUCKDNS).copy(hostname = "x.y.duckdns.org")) }
        rejected(DdnsError.INVALID_CONFIG) { DdnsValidation.validate(config(DdnsProvider.DNSPOD).copy(hostname = "example.com.evil.net")) }
        rejected(DdnsError.INVALID_CONFIG) { DdnsValidation.validate(config(DdnsProvider.CLOUDFLARE).copy(secret = "bad\nheader")) }
        assertFalse(config(DdnsProvider.CLOUDFLARE).toString().contains(key))
    }

    @Test fun updateAndBackoffPolicy() {
        assertTrue(DdnsUpdatePolicy.active(true, true, true, true))
        assertFalse(DdnsUpdatePolicy.active(false, true, true, true))
        assertFalse(DdnsUpdatePolicy.active(true, false, true, true))
        assertFalse(DdnsUpdatePolicy.active(true, true, false, true))
        assertFalse(DdnsUpdatePolicy.active(true, true, true, false))
        assertFalse(DdnsUpdatePolicy.needsUpdate(addr, addr, false))
        assertTrue(DdnsUpdatePolicy.needsUpdate(addr, addr, true))
        assertTrue(DdnsUpdatePolicy.needsUpdate(addr, null, false))
        assertEquals(30_000L, DdnsUpdatePolicy.retryMs(1))
        assertEquals(60_000L, DdnsUpdatePolicy.retryMs(2))
        assertEquals(900_000L, DdnsUpdatePolicy.retryMs(99))
    }

    private fun cfRecord(type: String = "AAAA", name: String = host, value: String = "240e::1", proxy: Boolean = false) =
        """{"success":true,"result":{"id":"$cloudId","type":"$type","name":"$name","content":"$value","proxied":$proxy,"ttl":600}}"""

    @Test fun cloudflareUpdatesOnlyContentAndRejectsOtherRecords() = runBlocking {
        val transport = FakeTransport(cfRecord(), cfRecord(value = addr))
        DdnsApi(transport, DdnsProviderImpl()).update(config(DdnsProvider.CLOUDFLARE), ip)
        assertEquals(listOf("GET", "PATCH"), transport.requests.map { it.method })
        val body = JSONObject(transport.requests[1].body!!)
        assertEquals(1, body.length())
        assertEquals(addr, body.getString("content"))
        for ((response, error) in listOf(cfRecord(type = "A") to DdnsError.RECORD_MISMATCH,
            cfRecord(name = "other.example.com") to DdnsError.RECORD_MISMATCH,
            cfRecord(proxy = true) to DdnsError.PROXIED)) {
            val fake = FakeTransport(response)
            rejected(error) { DdnsApi(fake, DdnsProviderImpl()).update(config(DdnsProvider.CLOUDFLARE), ip) }
            assertEquals(1, fake.requests.size)
        }
        val unchanged = FakeTransport(cfRecord(value = ip))
        DdnsApi(unchanged, DdnsProviderImpl()).update(config(DdnsProvider.CLOUDFLARE), addr)
        assertEquals(1, unchanged.requests.size)
    }

    @Test fun aliyunKeepsExistingTtlAndLine() = runBlocking {
        val existing = """{"RequestId":"req","RecordId":"123456","RR":"phone","DomainName":"example.com","Type":"AAAA","Status":"Enable","Locked":false,"TTL":600,"Line":"telecom","Value":"240e::1"}"""
        val fake = FakeTransport(existing, """{"RequestId":"req2","RecordId":"123456"}""")
        DdnsApi(fake, DdnsProviderImpl()).update(config(DdnsProvider.ALIYUN), ip)
        assertEquals(2, fake.requests.size)
        val form = parseForm(fake.requests.last().body!!)
        assertEquals("UpdateDomainRecord", form["Action"])
        assertEquals("AAAA", form["Type"])
        assertEquals("phone", form["RR"])
        assertEquals("telecom", form["Line"])
        assertEquals("600", form["TTL"])
        assertEquals(addr, form["Value"])
        val wrong = FakeTransport(existing.replace("AAAA", "A"))
        rejected(DdnsError.RECORD_MISMATCH) { DdnsApi(wrong, DdnsProviderImpl()).update(config(DdnsProvider.ALIYUN), ip) }
        assertEquals(1, wrong.requests.size)
    }

    @Test fun dnspodKeepsTtlLineWeightAndChecksType() = runBlocking {
        val existing = """{"Response":{"RequestId":"req","RecordInfo":{"Id":123,"SubDomain":"phone","RecordType":"AAAA","Value":"240e::1","RecordLine":"默认","RecordLineId":"0","TTL":600,"Weight":10,"Enabled":1}}}"""
        val fake = FakeTransport(existing, """{"Response":{"RequestId":"req2","RecordId":123}}""")
        DdnsApi(fake, DdnsProviderImpl()).update(config(DdnsProvider.DNSPOD), ip)
        assertEquals("ModifyRecord", fake.requests.last().headers["X-TC-Action"])
        val body = JSONObject(fake.requests.last().body!!)
        assertEquals("AAAA", body.getString("RecordType"))
        assertEquals("0", body.getString("RecordLineId"))
        assertEquals(600, body.getInt("TTL"))
        assertEquals(10, body.getInt("Weight"))
        assertEquals(addr, body.getString("Value"))
        val wrong = FakeTransport(existing.replace("AAAA", "A"))
        rejected(DdnsError.RECORD_MISMATCH) { DdnsApi(wrong, DdnsProviderImpl()).update(config(DdnsProvider.DNSPOD), ip) }
        assertEquals(1, wrong.requests.size)
    }

    @Test fun duckdnsNeverSendsIpv4OrClearParameters() = runBlocking {
        val fake = FakeTransport("OK\n\n$addr\nUPDATED\n")
        DdnsApi(fake, DdnsProviderImpl()).update(config(DdnsProvider.DUCKDNS), ip)
        val req = fake.requests.single()
        val form = parseForm(req.url.substringAfter('?'))
        assertEquals(setOf("domains", "token", "ipv6", "verbose"), form.keys)
        assertEquals(addr, form["ipv6"])
        assertFalse(req.toString().contains(key))
        rejected(DdnsError.API_REJECTED) { DdnsApi(FakeTransport("KO"), DdnsProviderImpl()).update(config(DdnsProvider.DUCKDNS), ip) }
    }
}
