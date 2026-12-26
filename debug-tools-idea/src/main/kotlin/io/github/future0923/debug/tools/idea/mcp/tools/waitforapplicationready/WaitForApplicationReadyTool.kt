package io.github.future0923.debug.tools.idea.mcp.tools.waitforapplicationready

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 将直接 HTTP 就绪门控收敛为有界、可取消的 MCP 查询。 */
internal object WaitForApplicationReadyTool : DebugToolsMcpToolDefinition {
    override val name = DebugToolsMcpConstants.WAIT_FOR_APPLICATION_READY_TOOL_NAME
    override val description = "Check or wait for Spring readiness on the selected connection. waitMillis=0 performs one check. Stops on non-retryable states and never invokes business methods."
    override val properties = McpArguments.schema(""""waitMillis":{"type":"integer","minimum":0,"maximum":120000,"default":30000}""")
    override fun execute(project: Project, args: McpArguments): Any {
        val wait = args.integer("waitMillis", 30_000, 0, 120_000)
        val connection = args.connection(project)
        val result = SpringReadiness.await(wait.toLong(),
            { timeout -> AgentHttpClient.request(connection, "/spring/ready", timeoutMillis = timeout) },
            { project.isDisposed || Thread.currentThread().isInterrupted })
        return mapOf("connectionId" to connection.connectionId, "ready" to result.ready, "state" to result.state,
            "retryable" to result.retryable, "message" to result.message)
    }
}
