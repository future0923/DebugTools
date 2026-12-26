package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.core.AgentHttpClient
import io.github.future0923.debug.tools.idea.mcp.core.SpringReadiness
import org.junit.Assert.*
import org.junit.Test

/** 使用可控时钟验证真实 HTTP 状态机，不依赖睡眠或运行中的业务应用。 */
class SpringReadinessTest {
    @Test fun `starting is retried then up allows invocation`() {
        var calls = 0
        var now = 0L
        val result = SpringReadiness.await(1000, probe = {
            if (calls++ == 0) AgentHttpClient.Response(503, """{"state":"STARTING","retryable":true,"ready":false}""")
            else AgentHttpClient.Response(200, """{"state":"UP","retryable":false,"ready":true}""")
        }, nanoTime = { now }, pause = { now += it * 1_000_000 })
        assertTrue(result.ready)
        assertEquals(2, calls)
    }
    @Test fun `non retryable state stops immediately`() {
        var calls = 0
        val result = SpringReadiness.await(1000, probe = {
            calls++
            AgentHttpClient.Response(503, """{"state":"NO_SPRING_CONTEXT","retryable":false}""")
        }, pause = { fail("Must not poll a non-retryable state") })
        assertFalse(result.ready)
        assertEquals("NO_SPRING_CONTEXT", result.state)
        assertEquals(1, calls)
    }
    @Test fun `bounded wait reports starting without pretending application failed`() {
        var now = 0L
        val result = SpringReadiness.await(500, probe = {
            AgentHttpClient.Response(503, """{"state":"STARTING","retryable":true}""")
        }, nanoTime = { now }, pause = { now += it * 1_000_000 })
        assertEquals(500_000_000, now)
        assertFalse(result.ready)
        assertTrue(result.retryable)
    }
    @Test fun `missing or malformed endpoint is not a ready application`() {
        assertEquals("UNSUPPORTED", SpringReadiness.await(0, { AgentHttpClient.Response(404, "") }).state)
        assertEquals("CHECK_ERROR", SpringReadiness.await(0, { AgentHttpClient.Response(200, "not-json") }).state)
    }
}
