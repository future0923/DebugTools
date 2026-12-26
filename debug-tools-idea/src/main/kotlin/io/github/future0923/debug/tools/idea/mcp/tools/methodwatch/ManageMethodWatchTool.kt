package io.github.future0923.debug.tools.idea.mcp.tools.methodwatch

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 观察真实流量，不为了观察而调用业务方法；所有操作绑定 agent 实例。 */
internal object ManageMethodWatchTool:DebugToolsMcpToolDefinition {
    override val name="manage_method_watch"
    override val description="LIST/START/READ/STOP/RELEASE a bounded observation of real calls to one exact loaded method/ClassLoader/JVM descriptor. START instruments only that method; max 100 calls/5 minutes, automatic transformer cleanup. Captures scalar args/result and exception metadata, never invokes the method. READ cursor includes late completion updates. After a lost START response use LIST; cleanup errors require follow-up."
    override val properties=McpArguments.schema(""""action":{"type":"string","enum":["LIST","START","READ","STOP","RELEASE"],"default":"LIST"},"agentInstanceId":{"type":"string"},"watchId":{"type":"string"},"classLoaderIdentity":{"type":"string"},"className":{"type":"string"},"methodName":{"type":"string"},"descriptor":{"type":"string"},"maxCalls":{"type":"integer","minimum":1,"maximum":100,"default":20},"durationMillis":{"type":"integer","minimum":100,"maximum":300000,"default":30000},"afterCursor":{"type":"integer","minimum":0,"default":0},"limit":{"type":"integer","minimum":1,"maximum":100,"default":50}""")
    override val required=setOf("agentInstanceId")
    override fun execute(project:Project,args:McpArguments):Any? {
        val action=args.text("action") ?: "LIST"
        require(action in setOf("LIST","START","READ","STOP","RELEASE")) { "Invalid watch action" }
        val request=mapOf("action" to action,"agentInstanceId" to args.text("agentInstanceId",true),"watchId" to args.text("watchId",action in setOf("READ","STOP","RELEASE")),
            "classLoaderIdentity" to args.text("classLoaderIdentity",action=="START"),"className" to args.text("className",action=="START"),"methodName" to args.text("methodName",action=="START"),"descriptor" to args.text("descriptor",action=="START"),
            "maxCalls" to args.integer("maxCalls",20,1,100),"durationMillis" to args.integer("durationMillis",30000,100,300000),"afterCursor" to args.nonnegativeLong("afterCursor"),"limit" to args.integer("limit",50,1,100))
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project),"/runtime/watch",request,30000))
    }
}
