package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.CompileAndReloadModifiedFilesMcpArgumentReader
import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.CompileAndReloadModifiedFilesMcpRequest
import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.CompileAndReloadModifiedFilesMcpResult
import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.CompileAndReloadModifiedFilesMcpService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验 IDEA 原生 HotSwap MCP 工具的协议解析和结构化返回。
 */
class CompileAndReloadModifiedFilesMcpServiceTest {

    @Test
    fun `argument reader accepts optional session name and compile flag`() {
        val request = CompileAndReloadModifiedFilesMcpArgumentReader.request(
            arrayOf(
                """
                    {
                      "sessionName": "DemoApplication",
                      "compileBeforeReload": true
                    }
                """.trimIndent()
            )
        )

        assertEquals("DemoApplication", request.sessionName)
        assertEquals(true, request.compileBeforeReload)
    }

    @Test
    fun `argument reader leaves omitted options null so service can use debugger defaults`() {
        val request = CompileAndReloadModifiedFilesMcpArgumentReader.request(arrayOf("{}"))

        assertNull(request.sessionName)
        assertNull(request.compileBeforeReload)
    }

    @Test
    fun `result carries candidate session names when selection is ambiguous`() {
        val result = CompileAndReloadModifiedFilesMcpResult(
            success = false,
            sessionName = null,
            compileBeforeReload = false,
            message = "Multiple attached Java debugger sessions are available; pass sessionName to choose one",
            availableSessionNames = listOf("DemoApplication", "WorkerApplication"),
        )

        assertFalse(result.success)
        assertNull(result.sessionName)
        assertFalse(result.compileBeforeReload)
        assertTrue(result.message.contains("pass sessionName"))
        assertEquals(listOf("DemoApplication", "WorkerApplication"), result.availableSessionNames)
    }

    @Test
    fun `request defaults are safe for a single current project debugger session`() {
        val request = CompileAndReloadModifiedFilesMcpRequest()

        assertNull(request.sessionName)
        assertNull(request.compileBeforeReload)
    }

    @Test
    fun `void reload method is treated as successful invocation`() {
        val hotSwapUi = TestHotSwapUi()
        val session = TestDebuggerSession()

        CompileAndReloadModifiedFilesMcpService.invokeReloadChangedClasses(
            hotSwapUi,
            session,
            true,
        )

        assertEquals(session, hotSwapUi.reloadedSession)
        assertEquals(true, hotSwapUi.compileBeforeReload)
    }

    class TestDebuggerSession

    class TestHotSwapUi {
        var reloadedSession: TestDebuggerSession? = null
        var compileBeforeReload: Boolean? = null

        /** 模拟 IDEA HotSwapUI 中 JVM 返回类型为 void 的 reloadChangedClasses 方法。 */
        fun reloadChangedClasses(session: TestDebuggerSession, compileBeforeReload: Boolean) {
            reloadedSession = session
            this.compileBeforeReload = compileBeforeReload
        }
    }
}
