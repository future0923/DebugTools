package io.github.future0923.debug.tools.idea.mcp.tools.methodwatch

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** trace 旧语义按类名全 loader 生效，写入必须显式承认作用域。 */
internal object ManageTraceSelectionTool:DebugToolsMcpToolDefinition {
    override val name="manage_trace_selection"
    override val description="LIST/ADD/REMOVE existing trace method selections. ADD/REMOVE require explicit ALL_CLASSLOADERS scope, agentInstanceId and exact JVM descriptor. Acknowledges transformer registration/reset, not an observed business call. For exact-loader real-traffic observation use manage_method_watch."
    override val properties=McpArguments.schema(""""action":{"type":"string","enum":["LIST","ADD","REMOVE"],"default":"LIST"},"scope":{"type":"string","enum":["ALL_CLASSLOADERS"]},"agentInstanceId":{"type":"string"},"className":{"type":"string","maxLength":512},"methodName":{"type":"string","maxLength":256},"descriptor":{"type":"string","maxLength":2048},"offset":{"type":"integer","minimum":0,"maximum":100000},"limit":{"type":"integer","minimum":1,"maximum":200,"default":50}""")
    override fun execute(project:Project,args:McpArguments):Any? {
        val action=args.text("action") ?: "LIST"
        require(action in setOf("LIST","ADD","REMOVE")) { "Invalid trace action" }
        val scope=args.text("scope",action!="LIST")
        require(action=="LIST" || scope=="ALL_CLASSLOADERS") { "Explicit ALL_CLASSLOADERS scope is required" }
        val request=mapOf("action" to action,"scope" to scope,"agentInstanceId" to args.text("agentInstanceId",action!="LIST"),"className" to args.text("className",action!="LIST"),"methodName" to args.text("methodName",action!="LIST"),"descriptor" to args.text("descriptor",action!="LIST"),"offset" to args.integer("offset",0,0,100000),"limit" to args.integer("limit",50,1,200))
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project),"/trace/selection",request,30000))
    }
}
