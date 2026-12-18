package com.barroute.engine

import com.barroute.engine.copilot.*
import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ConnectionDoctorRuleTest {
    @Test
    fun diagnose() {
        fun check(code: String, key: String) =
            assertTrue(ConnectionDoctor.diagnose(code).reason.contains(key))
        check("ECONNREFUSED", "防火墙")
        assertTrue(ConnectionDoctor.diagnose("ConnectException").command.contains("--host 0.0.0.0"))
        check("SocketTimeoutException", "同一 Wi-Fi")
        check("404", "/v1")
        check("401", "余额")
        check("403", "API Key")
        check("400 min_p", "min_p")
        assertEquals("parameter", ConnectionDoctor.diagnose("400 min_p").fix)
        val generic400 = ConnectionDoctor.diagnose("400: invalid model")
        assertEquals("", generic400.fix)
        assertTrue(generic400.reason.contains("invalid model"))
    }

    @Test
    fun repair() {
        val fence = "\u0060".repeat(3)
        val text = "${fence}json\n{\"temperature\":1.2,\"main\":\"x,}\",}\n$fence"
        assertEquals("x,}", Copilot.parse("文风调优", text).str("main"))
        assertTrue(runCatching { Copilot.parse("文风调优", "{}") }.isFailure)
        assertTrue(runCatching { Copilot.parse("文风调优", "no braces at all") }.exceptionOrNull() is IllegalArgumentException)
    }
}
