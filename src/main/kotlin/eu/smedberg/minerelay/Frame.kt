package eu.smedberg.minerelay

import java.nio.ByteBuffer
import java.util.zip.CRC32C

/** A condition sample from a sensor node. Integer units survive a round trip exactly. */
data class Frame(
    val asset: Long,
    val sequence: Long,
    val observedAtMs: Long,
    val temperatureCentiC: Int,
    val vibrationUmPerS: Int,
) {
    init {
        require(asset in 1..0xffff_ffffL)
        require(sequence in 0..0xffff_ffffL)
        require(observedAtMs in 0..253_402_300_799_999L)
        require(temperatureCentiC in Short.MIN_VALUE..Short.MAX_VALUE)
        require(vibrationUmPerS in 0..65535)
    }

    fun encode(): ByteArray = ByteBuffer.allocate(SIZE).apply {
        putInt(HEADER)
        putInt(asset.toInt())
        putInt(sequence.toInt())
        putLong(observedAtMs)
        putShort(temperatureCentiC.toShort())
        putShort(vibrationUmPerS.toShort())
        putInt(checksum(array()))
    }.array()

    companion object {
        const val SIZE = 28
        private const val HEADER = 0x4D520100

        fun decode(bytes: ByteArray): Frame {
            require(bytes.size == SIZE)
            val input = ByteBuffer.wrap(bytes)
            require(input.int == HEADER)
            require(input.getInt(SIZE - Int.SIZE_BYTES) == checksum(bytes))
            return Frame(
                input.int.toUInt().toLong(),
                input.int.toUInt().toLong(),
                input.long,
                input.short.toInt(),
                input.short.toUShort().toInt(),
            )
        }

        private fun checksum(bytes: ByteArray): Int = CRC32C().run {
            update(bytes, 0, SIZE - Int.SIZE_BYTES)
            value.toInt()
        }
    }
}
