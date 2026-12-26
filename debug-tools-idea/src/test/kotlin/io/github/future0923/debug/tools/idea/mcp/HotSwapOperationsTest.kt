package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.HotSwapOperations
import org.junit.Assert.*
import org.junit.Test

/** 验证异步回调、等待超时和项目隔离，不把请求接受误报为重载成功。 */
class HotSwapOperationsTest {
    @Test fun `wait timeout retains the same operation and accepts late completion`() {
        val store = HotSwapOperations()
        val (operation, created) = store.begin("app", true)
        assertTrue(created)
        operation.update("COMPILING")
        val timeout = operation.await(1)
        assertFalse(timeout.success)
        assertEquals("TIMEOUT", timeout.status)
        assertEquals("COMPILING", store.get(timeout.operationId)?.result?.status)
        val (reused, again) = store.begin("app", true)
        assertFalse(again)
        assertSame(operation, reused)
        operation.update("RELOADING")
        operation.finish("SUCCESS", null)
        assertEquals("SUCCESS", operation.await(1).status)
        operation.finish("FAILED", "late failure")
        assertTrue(operation.result.success)
    }

    @Test fun `operation identifiers cannot cross project stores`() {
        val first = HotSwapOperations()
        val second = HotSwapOperations()
        val operation = first.begin("app", false).first
        assertNull(second.get(operation.result.operationId))
        first.dispose()
        assertEquals("CANCELLED", operation.completion.join().status)
        assertNull(first.get(operation.result.operationId))
    }

    @Test fun `compilation failures and cancellation stop the operation`() {
        for (status in listOf("FAILED", "CANCELLED")) {
            val operation = HotSwapOperations().begin("app", true).first
            operation.finish(status, "compiler stopped")
            operation.update("RELOADING")
            assertEquals(status, operation.result.status)
            assertFalse(operation.result.success)
            assertEquals("compiler stopped", operation.result.error)
        }
    }
}
