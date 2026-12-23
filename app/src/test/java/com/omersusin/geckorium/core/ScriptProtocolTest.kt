package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptProtocolTest {

    @Test
    fun formatsAndParsesRoundTrip() {
        val event = ScriptProtocol.Event(
            seq = 3,
            phase = 2,
            code = "OK",
            itemType = "DB",
            itemId = "places.sqlite",
            status = "OK",
            bytes = 12345L
        )
        val line = ScriptProtocol.format(event)
        assertEquals("EV\t3\t2\tOK\tDB\tplaces.sqlite\tOK\t12345", line)
        assertEquals(event, ScriptProtocol.parse(line))
        assertEquals(event, ScriptProtocol.parse("$line\r\n"))
    }

    @Test
    fun rejectsLogsAndMalformedProtocolLines() {
        assertNull(ScriptProtocol.parse("[INFO] PHASE 0: DISCOVERY"))
        assertNull(ScriptProtocol.parse("EV\t1\t0\tSTART\tTRANSFER\tsrc\tRUNNING"))
        assertNull(ScriptProtocol.parse("EV\tx\t0\tSTART\tTRANSFER\tsrc\tRUNNING\t0"))
        assertNull(ScriptProtocol.parse("EV\t1\t0\tSTART\tTRANSFER\tsrc\tRUNNING\t-1"))
        assertNull(ScriptProtocol.parse("EV\t1\t0\tBAD\tFIELD\tWITH\tTAB\tSTATUS\t0"))
        assertNull(ScriptProtocol.parse("EV\t1\t0\tCODE\tTYPE\tID\tSTATUS\nEXTRA\t0"))
    }

    @Test
    fun formatRejectsUnsafeFields() {
        val base = ScriptProtocol.Event(1, 0, "OK", "FILE", "a", "OK", 0)
        assertThrows(IllegalArgumentException::class.java) {
            ScriptProtocol.format(base.copy(itemId = "bad\tfield"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScriptProtocol.format(base.copy(code = "bad\nline"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScriptProtocol.format(base.copy(status = ""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScriptProtocol.format(base.copy(itemType = "x".repeat(257)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScriptProtocol.format(base.copy(bytes = -1))
        }
    }

    @Test
    fun mapsAllDocumentedExitCodes() {
        assertEquals(ScriptProtocol.ExitState.COMPLETE, ScriptProtocol.exitState(0))
        assertEquals(ScriptProtocol.ExitState.PARTIAL, ScriptProtocol.exitState(10))
        assertEquals(ScriptProtocol.ExitState.VALIDATION_FAILED, ScriptProtocol.exitState(20))
        assertEquals(ScriptProtocol.ExitState.FAILED_ROLLED_BACK, ScriptProtocol.exitState(21))
        assertEquals(
            ScriptProtocol.ExitState.FAILED_ROLLBACK_INCOMPLETE,
            ScriptProtocol.exitState(22)
        )
        assertEquals(ScriptProtocol.ExitState.CANCELLED_ROLLED_BACK, ScriptProtocol.exitState(30))
        assertEquals(
            ScriptProtocol.ExitState.CANCELLED_ROLLBACK_INCOMPLETE,
            ScriptProtocol.exitState(31)
        )
        assertEquals(ScriptProtocol.ExitState.UNKNOWN, ScriptProtocol.exitState(1))
        assertEquals(ScriptProtocol.ExitState.UNKNOWN, ScriptProtocol.exitState(-1))
        assertTrue(ScriptProtocol.isSuccess(0))
        assertTrue(ScriptProtocol.isSuccess(10))
        assertFalse(ScriptProtocol.isSuccess(20))
        assertFalse(ScriptProtocol.isSuccess(30))
        assertTrue(ScriptProtocol.isTerminalFailure(20))
        assertTrue(ScriptProtocol.isTerminalFailure(31))
        assertFalse(ScriptProtocol.isTerminalFailure(0))
        assertTrue(ScriptProtocol.rolledBackCleanly(21))
        assertTrue(ScriptProtocol.rolledBackCleanly(30))
        assertFalse(ScriptProtocol.rolledBackCleanly(22))
        assertFalse(ScriptProtocol.rolledBackCleanly(31))
    }

    @Test
    fun parseAllSkipsNonProtocolLines() {
        val events = ScriptProtocol.parseAll(
            listOf(
                "[INFO] starting",
                "EV\t1\t0\tSTART\tTRANSFER\tsrc\tRUNNING\t0",
                "random text",
                "EV\t2\t0\tEND\tTRANSFER\tsrc\tCOMPLETE\t0"
            )
        )
        assertEquals(2, events.size)
        assertEquals("START", events[0].code)
        assertEquals("COMPLETE", events[1].status)
    }
}
