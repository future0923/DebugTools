package io.github.future0923.debug.tools.idea.mcp.tools.readtargetapplicationlogs

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*
import java.lang.reflect.InvocationHandler

/** 共享后台 HTTP 调度，避免在 MCP/EDT 回调中等待网络。 */
internal class ReadTargetApplicationLogsMcpToolInvocationHandler(classLoader: ClassLoader, descriptor: Any) :
    InvocationHandler by DefinedMcpToolHandler(classLoader, descriptor, Definition)

private object Definition : DebugToolsMcpToolDefinition {
    override val name = DebugToolsMcpConstants.READ_TARGET_APPLICATION_LOGS_TOOL_NAME
    override val description = "Read bounded available logs; retain source and capture coverage."
    override val properties = ReadTargetApplicationLogsMcpSchema.INPUT_SCHEMA_JSON
    override fun execute(project: Project, args: McpArguments): Any? {
        val request = mapOf("limit" to args.integer("limit", 100, 1, 200),
            "since" to args.nonnegativeLong("since"), "invocationId" to args.text("invocationId"), "keyword" to args.text("keyword"), "level" to args.text("level"))
        val connection = args.connection(project)
        return try {
            AgentHttpClient.requireSuccess(AgentHttpClient.request(connection, "/logs/recent", request, 3000))
        } catch (error: Exception) {
            throw McpToolException(DebugToolsMcpError("LOGS_UNAVAILABLE", error.message.orEmpty(),
                retryable = error is java.net.SocketTimeoutException,
                details = mapOf("connectionId" to connection.connectionId, "causeCode" to (error as? AgentHttpException)?.code)))
        }
    }
}
