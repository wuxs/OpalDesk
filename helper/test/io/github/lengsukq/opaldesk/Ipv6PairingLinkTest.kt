package io.github.lengsukq.opaldesk

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.lengsukq.opaldesk.cast.OpalPeerCastMutex
import io.github.lengsukq.opaldesk.net.Ipv6PairingLink
import io.github.lengsukq.opaldesk.ui.QrCodeMatrix
import org.junit.Assert.*
import org.junit.Test

class Ipv6PairingLinkTest {
    private val fingerprint = "ab".repeat(32)
    private val invite = "cd".repeat(16)

    @Test fun generatedQrIsReadableByTheActualScannerLibrary() {
        val uri = Ipv6PairingLink.build("240e:1234:abcd:5678:1234:abcd:5678:9876", 19878, fingerprint, invite)
        assertTrue(uri.isNotEmpty())
        val matrix = QrCodeMatrix.encode(uri)
        val scale = 6
        val quiet = 4
        val size = (matrix.size + quiet * 2) * scale
        val pixels = IntArray(size * size) { 0xffffffff.toInt() }
        for (y in 0 until matrix.size) for (x in 0 until matrix.size) {
            if (matrix.get(x, y)) for (dy in 0 until scale) for (dx in 0 until scale) {
                pixels[((y + quiet) * scale + dy) * size + (x + quiet) * scale + dx] = 0xff000000.toInt()
            }
        }
        val decoded = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(size, size, pixels)))).text
        assertEquals(uri, decoded)
        val parsed = Ipv6PairingLink.parse(decoded)!!
        assertEquals(fingerprint, parsed.fingerprint)
        assertEquals(invite, parsed.invitation)
        assertEquals(19878, parsed.port)
        assertFalse(uri.contains("authToken"))
    }

    @Test fun rejectsMalformedOrNonIpv6Invitations() {
        val valid = Ipv6PairingLink.build("240e::1", 19878, fingerprint, invite)
        assertNotNull(Ipv6PairingLink.parse(valid))
        assertNull(Ipv6PairingLink.parse(valid.replace("opalcast://", "https://")))
        assertNull(Ipv6PairingLink.parse(valid.replace("19878", "1")))
        assertNull(Ipv6PairingLink.parse(valid.replace(fingerprint, "ab")))
        assertNull(Ipv6PairingLink.parse(valid + "&extra=1"))
        assertEquals("", Ipv6PairingLink.build("192.168.1.2", 19878, fingerprint, invite))
        assertEquals("", Ipv6PairingLink.build("fe80::1", 19878, fingerprint, invite))
    }

    @Test fun domainQrIsVersionedAndDoesNotRequireDnsDuringParsing() {
        val uri = Ipv6PairingLink.buildDomain("phone.example.invalid", 19878, fingerprint, invite)
        val link = Ipv6PairingLink.parse(uri)!!
        assertTrue(link.isDomain)
        assertEquals("phone.example.invalid", link.host)
        assertEquals(fingerprint, link.fingerprint)
        assertEquals(invite, link.invitation)
        assertNull(Ipv6PairingLink.parse(uri.replace("v=2", "v=1")))
        assertEquals("", Ipv6PairingLink.buildDomain("192.168.1.2", 19878, fingerprint, invite))
        assertEquals("", Ipv6PairingLink.buildDomain("foo.example.com/path", 19878, fingerprint, invite))
        assertEquals("", Ipv6PairingLink.buildDomain("240e::1", 19878, fingerprint, invite))
        val matrix = QrCodeMatrix.encode(uri)
        val size = (matrix.size + 8) * 6
        val pixels = IntArray(size * size) { 0xffffffff.toInt() }
        for (y in 0 until matrix.size) for (x in 0 until matrix.size) {
            if (matrix.get(x, y)) for (dy in 0 until 6) for (dx in 0 until 6) {
                pixels[((y + 4) * 6 + dy) * size + (x + 4) * 6 + dx] = 0xff000000.toInt()
            }
        }
        assertEquals(uri, QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(size, size, pixels)))).text)
    }

    @Test fun selfCastChecksEquivalentIpv6Literals() {
        assertTrue(OpalPeerCastMutex.isSelfAddress("[::1]", ""))
        assertTrue(OpalPeerCastMutex.isSelfAddress("0:0:0:0:0:0:0:0", ""))
        assertTrue(OpalPeerCastMutex.isSelfAddress("240e:1234::1", "240e:1234:0:0:0:0:0:1"))
        assertEquals("[240e:0:0:0:0:0:0:1]:19878", Ipv6PairingLink.formatEndpoint("240e::1", 19878))
    }
}
