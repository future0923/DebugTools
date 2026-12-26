package io.github.future0923.debug.tools.idea.mcp.tools.runtimediagnostics

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 查询执行状态和对应线程，不把超时视作失败，也不尝试中断任意业务方法。 */
internal object DiagnoseInvocationTool:DebugToolsMcpToolDefinition {
    override val name="diagnose_invocation"
    override val description="Inspect an invocation's recorded lifecycle, execution thread, bounded live stack and lock owner after a timeout. Does not cancel, interrupt or repeat the method. METHOD_RETURNED_OR_STREAMING is not stream completion; UNKNOWN_OR_EXPIRED does not mean unexecuted."
    override val properties=McpArguments.schema(""""invocationId":{"type":"string"},"maxDepth":{"type":"integer","minimum":1,"maximum":128,"default":32}""")
    override val required=setOf("invocationId")
    override fun execute(project:Project,args:McpArguments):Any?=AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project),"/runtime/invocation",mapOf("invocationId" to args.text("invocationId",true),"maxDepth" to args.integer("maxDepth",32,1,128))))
}
