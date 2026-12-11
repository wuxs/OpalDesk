package io.github.lengsukq.opalcast.net

internal object ClipboardPng {
    const val MAX_BYTES = 8 * 1024 * 1024
    private val signature = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
    fun valid(data: ByteArray): Boolean {
        if (data.size !in 24..MAX_BYTES || !signature.indices.all { data[it] == signature[it] }) return false
        val header=java.nio.ByteBuffer.wrap(data)
        if(header.getInt(8)!=13 || header.getInt(12)!=0x49484452) return false
        val width=header.getInt(16)
        val height=header.getInt(20)
        return width in 1..8192 && height in 1..8192 && width.toLong()*height<=32L*1024*1024
    }
}
