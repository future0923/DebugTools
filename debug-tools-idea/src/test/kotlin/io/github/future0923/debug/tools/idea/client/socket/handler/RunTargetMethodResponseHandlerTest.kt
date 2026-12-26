package io.github.future0923.debug.tools.idea.client.socket.handler

import java.nio.file.Path
import kotlin.io.path.readText
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验方法调用响应优先唤醒 MCP 等待器，避免同一响应继续弹旧 UI。
 */
class RunTargetMethodResponseHandlerTest {

    @Test
    fun `handler dispatches response to mcp waiters before toolwindow fallback`() {
        val source = Path.of(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/client/socket/handler/RunTargetMethodResponseHandler.kt"
        ).readText()

        val mcpIndex = source.indexOf("DebugToolsMcpMethodInvokeService.getInstance(project).handleResponse(packet)")
        val toolWindowIndex = source.indexOf("MethodInvokeResponseService.getInstance(project).handle(packet)")
        val dialogIndex = source.indexOf("ResponseDialog(project, packet)")

        assertTrue(mcpIndex >= 0)
        assertTrue(toolWindowIndex > mcpIndex)
        assertTrue(dialogIndex > toolWindowIndex)
    }
}
