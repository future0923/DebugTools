package io.github.future0923.debug.tools.idea.mcp.tools.businesslogs

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 为指定日志框架显式注册/解绑采集器，普通日志查询不修改应用日志配置。 */
internal object ManageBusinessLogCaptureTool : DebugToolsMcpToolDefinition {
    override val name = "manage_business_log_capture"
    override val description = "STATUS, START or STOP Logback/Log4j2 root-appender capture. START/STOP require an explicit classLoaderIdentity and framework. Capture starts now, preserves logger levels, and may exclude non-additive loggers. Read records with read_target_application_logs and retain source/coverage."
    override val properties = McpArguments.schema(""""action":{"type":"string","enum":["STATUS","START","STOP"],"default":"STATUS"},"classLoaderIdentity":{"type":"string"},"framework":{"type":"string","enum":["LOGBACK","LOG4J2"]}""")
    override fun execute(project: Project, args: McpArguments): Any? {
        val action = args.text("action") ?: "STATUS"
        require(action in setOf("STATUS", "START", "STOP")) { "Invalid log capture action" }
        val loader = args.text("classLoaderIdentity", action != "STATUS")
        val framework = args.text("framework", action != "STATUS")
        require(framework == null || framework in setOf("LOGBACK", "LOG4J2")) { "Invalid log framework" }
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/logs/capture",
            mapOf("action" to action, "classLoaderIdentity" to loader, "framework" to framework)))
    }
}
