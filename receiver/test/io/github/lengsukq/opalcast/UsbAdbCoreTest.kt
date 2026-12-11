package io.github.lengsukq.opalcast

import io.github.lengsukq.opaldesk.net.UsbAdbPacket
import io.github.lengsukq.opaldesk.net.UsbAdbReceiverLaunch
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class UsbAdbCoreTest {
    @Test fun adbPacketRoundTrip() {
        val data = byteArrayOf(0, 1, -1, -128)
        val packet = UsbAdbPacket(UsbAdbPacket.WRTE, 3, 7, data)
        assertEquals(24, packet.header().size)
        assertEquals(384, UsbAdbPacket.checksum(data))
        val decoded = UsbAdbPacket.decode(packet.header(), data, true)
        assertEquals(UsbAdbPacket.WRTE, decoded.command)
        assertEquals(3, decoded.arg0)
        assertEquals(7, decoded.arg1)
        assertArrayEquals(data, decoded.data)
    }

    @Test(expected = IOException::class)
    fun rejectsCorruptMagic() {
        val packet = UsbAdbPacket(UsbAdbPacket.CNXN, 1, 2, byteArrayOf())
        val header = packet.header()
        header[23] = (header[23].toInt() xor 1).toByte()
        UsbAdbPacket.payloadLength(header)
    }

    @Test(expected = IOException::class)
    fun rejectsCorruptChecksum() {
        val packet = UsbAdbPacket(UsbAdbPacket.WRTE, 1, 2, byteArrayOf(1))
        UsbAdbPacket.decode(packet.header(), byteArrayOf(2), true)
    }

    @Test fun receiverPriority() {
        assertEquals(UsbAdbReceiverLaunch.CAST_PACKAGE, UsbAdbReceiverLaunch.selectPackage(true, true))
        assertEquals(UsbAdbReceiverLaunch.CAST_PACKAGE, UsbAdbReceiverLaunch.selectPackage(true, false))
        assertEquals(UsbAdbReceiverLaunch.DESK_PACKAGE, UsbAdbReceiverLaunch.selectPackage(false, true))
        assertNull(UsbAdbReceiverLaunch.selectPackage(false, false))
    }

    @Test(expected = IllegalStateException::class)
    fun cannotLaunchBeforeReverseRoute() {
        UsbAdbReceiverLaunch.command(UsbAdbReceiverLaunch.CAST_PACKAGE, 19879, false, false, "a".repeat(64), "b".repeat(64))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownReceiver() {
        UsbAdbReceiverLaunch.command("another.package", 19879, false, true, "a".repeat(64), "b".repeat(64))
    }

    @Test fun usesExplicitReceiverComponent() {
        val command = UsbAdbReceiverLaunch.command(UsbAdbReceiverLaunch.DESK_PACKAGE, 19879, true, true, "a".repeat(64), "b".repeat(64))
        assertTrue(command.contains("io.github.lengsukq.opaldesk/.cast.UsbReceiverEntryActivity"))
        assertTrue(command.contains("--ei usb_peer_mode 1"))
        assertTrue(command.contains("--es usb_peer_fingerprint " + "a".repeat(64)))
        assertTrue(command.endsWith("--es usb_peer_secret " + "b".repeat(64)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesInvalidFingerprint() {
        UsbAdbReceiverLaunch.command(UsbAdbReceiverLaunch.CAST_PACKAGE, 19879, false, true, "invalid", "b".repeat(64))
    }

    @Test fun reversePortAllocation() {
        assertEquals(19879, io.github.lengsukq.opaldesk.net.UsbAdbReverseRoute.parseAllocatedPort("OKAY000519879".toByteArray()))
    }

    @Test(expected = IOException::class)
    fun rejectsMalformedReverseAllocation() {
        io.github.lengsukq.opaldesk.net.UsbAdbReverseRoute.parseAllocatedPort("OKAY000619879".toByteArray())
    }
}
