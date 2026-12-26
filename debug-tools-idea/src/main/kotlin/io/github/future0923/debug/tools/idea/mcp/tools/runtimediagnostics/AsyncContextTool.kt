package io.github.future0923.debug.tools.idea.mcp.tools.runtimediagnostics

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 自动传播仅作用于明确指定的应用 Executor 提交方法，生命周期通过返回 ID 管理。 */
internal object ManageAsyncContextTool:DebugToolsMcpToolDefinition {
    override val name="manage_async_context"
    override val description="LIST/START/STOP invocation-ID propagation at one explicitly selected loaded application Executor's declared execute(Runnable). START wraps submitted tasks with context restoration; task identity changes, so queue remove/shutdownNow returns wrapped tasks. Does not instrument bootstrap pools, ForkJoin/reactive schedulers or propagate business MDC. STOP prevents future wrapping; already queued tasks retain captured context."
    override val properties=McpArguments.schema(""""action":{"type":"string","enum":["LIST","START","STOP"],"default":"LIST"},"agentInstanceId":{"type":"string"},"contextId":{"type":"string"},"className":{"type":"string"},"classLoaderIdentity":{"type":"string"}""")
    override val required=setOf("agentInstanceId")
    override fun execute(project:Project,args:McpArguments):Any? {
        val action=args.text("action") ?: "LIST"
        require(action in setOf("LIST","START","STOP")) { "Invalid async context action" }
        val payload=linkedMapOf<String,Any?>("action" to action,"agentInstanceId" to args.text("agentInstanceId",true))
        if(action=="START") { payload["className"]=args.text("className",true);payload["classLoaderIdentity"]=args.text("classLoaderIdentity",true) }
        if(action=="STOP")payload["contextId"]=args.text("contextId",true)
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project),"/runtime/async-context",payload))
    }
}
