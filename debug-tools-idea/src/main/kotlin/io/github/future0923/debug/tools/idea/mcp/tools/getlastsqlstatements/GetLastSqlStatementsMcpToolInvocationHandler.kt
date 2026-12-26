package io.github.future0923.debug.tools.idea.mcp.tools.getlastsqlstatements

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*
import java.lang.reflect.InvocationHandler

/** 共享后台 HTTP 调度，避免在 MCP/EDT 回调中等待网络。 */
internal class GetLastSqlStatementsMcpToolInvocationHandler(classLoader: ClassLoader, descriptor: Any) :
    InvocationHandler by DefinedMcpToolHandler(classLoader, descriptor, Definition)

private object Definition : DebugToolsMcpToolDefinition {
    override val name = DebugToolsMcpConstants.GET_LAST_SQL_STATEMENTS_TOOL_NAME
    override val description = "Read bounded recent SQL from the selected agent."
    override val properties = GetLastSqlStatementsMcpSchema.INPUT_SCHEMA_JSON
    override fun execute(project: Project, args: McpArguments): Any? {
        val request = mapOf("limit" to args.integer("limit", 50, 1, 200),
            "since" to args.nonnegativeLong("since"), "invocationId" to args.text("invocationId"), "keyword" to args.text("keyword"))
        val connection = args.connection(project)
        return try {
            AgentHttpClient.requireSuccess(AgentHttpClient.request(connection, "/sql/recent", request, 3000))
        } catch (error: Exception) {
            throw McpToolException(DebugToolsMcpError("SQL_HISTORY_UNAVAILABLE", error.message.orEmpty(),
                retryable = error is java.net.SocketTimeoutException,
                details = mapOf("connectionId" to connection.connectionId, "causeCode" to (error as? AgentHttpException)?.code)))
        }
    }
}
