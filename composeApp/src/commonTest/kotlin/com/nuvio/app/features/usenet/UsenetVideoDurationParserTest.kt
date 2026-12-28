package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UsenetVideoDurationParserTest {
    @Test
    fun `reads duration and scale from a Matroska header`() {
        val bytes = byteArrayOf(
            0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x80.toByte(),
            0x18, 0x53, 0x80.toByte(), 0x67, 0x97.toByte(),
            0x15, 0x49, 0xA9.toByte(), 0x66, 0x92.toByte(),
            0x2A, 0xD7.toByte(), 0xB1.toByte(), 0x83.toByte(), 0x1E, 0x84.toByte(), 0x80.toByte(), // 2,000,000 ns/tick
            0x44, 0x89.toByte(), 0x88.toByte(),
        ) + 61_750.0.toBits().toBigEndian() // 123.5 seconds

        assertEquals(124L, UsenetVideoDurationParser.parse(bytes))
        assertNull(UsenetVideoDurationParser.parse(bytes.dropLast(8).toByteArray() + 123.5.toBits().toBigEndian()))
    }

    @Test
    fun `uses the default Matroska timestamp scale`() {
        val bytes = byteArrayOf(
            0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x80.toByte(),
            0x18, 0x53, 0x80.toByte(), 0x67, 0x90.toByte(),
            0x15, 0x49, 0xA9.toByte(), 0x66, 0x8B.toByte(),
            0x44, 0x89.toByte(), 0x88.toByte(),
        ) + 123_500.0.toBits().toBigEndian()

        assertEquals(124L, UsenetVideoDurationParser.parse(bytes))
    }

    @Test
    fun `reads duration from an MP4 movie header`() {
        val box = byteArrayOf(
            0x00, 0x00, 0x00, 0x1C, 'm'.code.toByte(), 'v'.code.toByte(), 'h'.code.toByte(), 'd'.code.toByte(),
            0, 0, 0, 0, // version and flags
            0, 0, 0, 0, // creation time
            0, 0, 0, 0, // modification time
            0, 0, 0x03, 0xE8.toByte(), // timescale
            0, 0x90.toByte(), 0xA2.toByte(), 0x00, // 9,478,656 ticks
        ) + ByteArray(80)
        box[3] = box.size.toByte()

        assertEquals(9_479L, UsenetVideoDurationParser.parse(box))
        box[26] = 0x72 // 0x907200 = 9,466,368 ticks, as in the original fixture
        assertEquals(9_466L, UsenetVideoDurationParser.parse(box))
    }

    @Test
    fun `rejects invalid and implausible headers`() {
        assertNull(UsenetVideoDurationParser.parse(byteArrayOf(0, 1, 2, 3)))
        assertNull(UsenetVideoDurationParser.parse(8_000_000.0.toBits().toBigEndian()))
    }

    private fun Long.toBigEndian(): ByteArray =
        ByteArray(8) { index -> (this ushr ((7 - index) * 8)).toByte() }
}
