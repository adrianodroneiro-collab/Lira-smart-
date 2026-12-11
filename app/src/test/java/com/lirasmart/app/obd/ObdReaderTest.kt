package com.lirasmart.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ObdReaderTest {
    @Test
    fun parsesSpeedFromStandardPidResponse() {
        assertEquals(listOf(0x28), parsePidResponse("41 0D 28\r>", 0x0D))
    }

    @Test
    fun parsesTwoByteVoltageResponse() {
        assertEquals(listOf(0x0B, 0xB8), parsePidResponse("410D1A 41420BB8>", 0x42))
    }

    @Test
    fun reportsUnsupportedPidAsUnavailable() {
        assertNull(parsePidResponse("NO DATA>", 0x42))
    }

    @Test
    fun rejectsIncompleteTwoBytePidResponse() {
        assertNull(parsePidResponse("41 42 0B>", 0x42))
    }
}
