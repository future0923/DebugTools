package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.core.SpringReadiness
import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.CompileAndReloadModifiedFilesMcpResult
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpInvokeRequest
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpInvokeResult
import io.github.future0923.debug.tools.idea.mcp.tools.runandinvoke.*
import org.junit.Assert.*
import org.junit.Test

/** 通过步骤替身验证调用闭环顺序，尤其不能把接受重载请求当作完成。 */
class RunAndInvokeWorkflowTest {
    private fun options() = RunAndInvokeOptions.parse("""{"className":"demo.OrderService","methodName":"find","verifyLogs":true,"verifySql":true}""")
    private class Backend : RunAndInvokeMcpService.Backend {
        val calls = mutableListOf<String>()
        var reloadStatus = "SUCCESS"
        var ready = true
        var logsFail = false
        var invokedConnection: String? = null
        override fun select(request: RunAndInvokeOptions, steps: MutableList<RunStep>): String {
            calls += "select"
            return "selected-target"
        }
        override fun ready(request: RunAndInvokeOptions): SpringReadiness.Result {
            calls += "ready"
            return SpringReadiness.Result(ready, if (ready) "UP" else "STARTING", !ready)
        }
        override fun reload(request: RunAndInvokeOptions): CompileAndReloadModifiedFilesMcpResult {
            calls += "reload"
            return CompileAndReloadModifiedFilesMcpResult(true, "app", true, "reload", emptyList(), "op-1", reloadStatus)
        }
        override fun invoke(request: DebugToolsMcpInvokeRequest): DebugToolsMcpInvokeResult {
            calls += "invoke"
            invokedConnection = request.connectionId
            return DebugToolsMcpInvokeResult.failure(request.className, request.methodName, emptyList(), "").copy(success = true, throwable = null)
        }
        override fun evidence(kind: String, since: Long): Any {
            calls += kind
            assertTrue(since > 0)
            if (kind == "logs" && logsFail) error("Endpoint unavailable")
            return listOf("evidence")
        }
    }

    @Test fun `pending or failed reload never invokes business method`() {
        for (status in listOf("REQUESTED", "COMPILING", "RELOADING", "TIMEOUT", "FAILED", "CANCELLED")) {
            val backend = Backend().apply { reloadStatus = status }
            val result = RunAndInvokeMcpService.execute(options(), backend)
            assertFalse(result.success)
            assertEquals(listOf("select", "ready", "reload"), backend.calls)
            assertEquals("op-1", result.hotswap?.operationId)
        }
    }
    @Test fun `readiness failure stops before reload`() {
        val backend = Backend().apply { ready = false }
        val result = RunAndInvokeMcpService.execute(options(), backend)
        assertEquals("SPRING_NOT_READY", result.error?.code)
        assertEquals(listOf("select", "ready"), backend.calls)
    }
    @Test fun `completed reload invokes selected target then fetches evidence`() {
        val backend = Backend()
        val result = RunAndInvokeMcpService.execute(options(), backend)
        assertTrue(result.success)
        assertEquals("selected-target", backend.invokedConnection)
        assertEquals(listOf("select", "ready", "reload", "invoke", "logs", "sql"), backend.calls)
    }
    @Test fun `evidence failure remains distinct from successful business execution`() {
        val backend = Backend().apply { logsFail = true }
        val result = RunAndInvokeMcpService.execute(options(), backend)
        assertFalse(result.success)
        assertEquals(true, result.invokeResult?.success)
        assertEquals("LOGS_UNAVAILABLE", result.error?.code)
        assertEquals("FAILED", result.steps.single { it.name == "logs" }.status)
        assertNotNull(result.sql)
    }
    @Test fun `invalid startup request is rejected before any execution`() {
        assertThrows(IllegalArgumentException::class.java) {
            RunAndInvokeOptions.parse("""{"className":"demo.App","methodName":"run","allowStart":true}""")
        }
    }
}
