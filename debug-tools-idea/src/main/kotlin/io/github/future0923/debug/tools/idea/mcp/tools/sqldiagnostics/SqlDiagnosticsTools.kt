package io.github.future0923.debug.tools.idea.mcp.tools.sqldiagnostics

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** SQL 设置返回 agent 读回值；统计仅代表当前有界采集窗口。 */
internal object ManageSqlCaptureTool : DebugToolsMcpToolDefinition {
    override val name = "manage_sql_capture"
    override val description = "Read or set SQL print mode in the selected agent. GET_MODE is read-only; SET_MODE changes agent-wide printing/capture. Returns actual mode. Does not install JDBC instrumentation."
    override val properties = McpArguments.schema(""""action":{"type":"string","enum":["GET_MODE","SET_MODE"],"default":"GET_MODE"},"mode":{"type":"string","enum":["Pretty","Compress","No"]}""")
    override fun execute(project: Project, args: McpArguments): Any? {
        val action = args.text("action") ?: "GET_MODE"
        require(action in setOf("GET_MODE", "SET_MODE")) { "Invalid action" }
        val mode = args.text("mode", action == "SET_MODE")
        require(mode == null || mode in setOf("Pretty", "Compress", "No")) { "Invalid SQL mode" }
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/sql/diagnostics", mapOf("action" to action, "mode" to mode)))
    }
}

internal object AggregateSqlStatementsTool : DebugToolsMcpToolDefinition {
    override val name = "aggregate_sql_statements"
    override val description = "Normalize SQL literals/comments and rank groups by TOTAL, MAX or COUNT within the latest 500 captured records. Reports sample coverage; not full history or an execution plan."
    override val properties = McpArguments.schema(""""since":{"type":"integer","minimum":0},"limit":{"type":"integer","minimum":1,"maximum":100,"default":20},"sortBy":{"type":"string","enum":["TOTAL","MAX","COUNT"],"default":"TOTAL"}""")
    override fun execute(project: Project, args: McpArguments): Any? {
        val sort = args.text("sortBy") ?: "TOTAL"
        require(sort in setOf("TOTAL", "MAX", "COUNT")) { "Invalid sortBy" }
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/sql/diagnostics", mapOf("action" to "AGGREGATE", "since" to args.nonnegativeLong("since"), "limit" to args.integer("limit",20,1,100), "sortBy" to sort)))
    }
}
