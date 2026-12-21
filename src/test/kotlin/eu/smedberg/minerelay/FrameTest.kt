package eu.smedberg.minerelay

import java.util.HexFormat
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

internal val sample = Frame(42, 7, 1797854400000L, -1250, 3120)

class FrameTest {
    @Test
    fun `matches the reference sensor vector`() {
        val hex = "4d5201000000002a00000007000001a298790e00fb1e0c30a4c0bcdd"
        assertEquals(hex, HexFormat.of().formatHex(sample.encode()))
        assertEquals(sample, Frame.decode(HexFormat.of().parseHex(hex)))
    }

    @Test
    fun `round trips boundary values and 2000 seeded readings`() {
        val min = Frame(1, 0, 0, -32768, 0)
        val max = Frame(4294967295, 4294967295, 253402300799999, 32767, 65535)
        for (frame in listOf(min, max)) assertEquals(frame, Frame.decode(frame.encode()))
        val random = Random(2718)
        repeat(2000) {
            val frame = Frame(
                random.nextLong(1, 1L shl 32),
                random.nextLong(0, 1L shl 32),
                random.nextLong(0, 253402300800000),
                random.nextInt(-32768, 32768),
                random.nextInt(65536),
            )
            assertEquals(frame, Frame.decode(frame.encode()))
        }
    }

    @Test
    fun `all 224 single bit changes fail validation`() {
        repeat(Frame.SIZE * 8) { bit ->
            val bytes = sample.encode()
            bytes[bit / 8] = (bytes[bit / 8].toInt() xor (1 shl (bit % 8))).toByte()
            assertThrows<IllegalArgumentException> { Frame.decode(bytes) }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 1, 27, 29, 300])
    fun `rejects partial or concatenated input`(length: Int) {
        assertThrows<IllegalArgumentException> { Frame.decode(ByteArray(length)) }
    }

    @Test
    fun `refuses values that would silently truncate`() {
        assertThrows<IllegalArgumentException> { sample.copy(asset = 0) }
        assertThrows<IllegalArgumentException> { sample.copy(sequence = 1L shl 32) }
        assertThrows<IllegalArgumentException> { sample.copy(observedAtMs = -1) }
        assertThrows<IllegalArgumentException> { sample.copy(temperatureCentiC = 32768) }
        assertThrows<IllegalArgumentException> { sample.copy(vibrationUmPerS = 65536) }
    }
}
