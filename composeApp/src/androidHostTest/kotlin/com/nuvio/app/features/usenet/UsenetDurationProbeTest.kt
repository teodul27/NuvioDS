package com.nuvio.app.features.usenet

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals

class UsenetDurationProbeTest {
    @Test fun `mp4 mvhd header gives duration seconds`() {
        val payload = ByteArray(32)
        payload[0] = 0
        payload[4] = 0
        payload[12] = 0
        payload[16] = 0
        val timescale = ByteBuffer.allocate(4).putInt(1000).array()
        timescale.copyInto(payload, 20)
        val duration = ByteBuffer.allocate(4).putInt(158_000).array()
        duration.copyInto(payload, 24)

        val mvhd = ByteArray(8 + payload.size)
        ByteBuffer.wrap(mvhd, 0, 4).putInt(mvhd.size)
        "mvhd".toByteArray(Charsets.US_ASCII).copyInto(mvhd, 4)
        payload.copyInto(mvhd, 8)

        assertEquals(158L, UsenetDurationProbe.mp4Duration(mvhd))
    }

    @Test fun `mkv duration element gives duration seconds`() {
        val bytes = ByteArray(12)
        bytes[0] = 0x44
        bytes[1] = 0x89
        bytes[2] = 0x88.toByte()
        ByteBuffer.wrap(bytes, 3, 8).order(ByteOrder.BIG_ENDIAN).putDouble(9480.0)
        assertEquals(9480L, UsenetDurationProbe.mkvDuration(bytes))
    }
}
