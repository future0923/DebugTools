package io.github.future0923.debug.tools.idea.mcp.tools.getinvocationresult

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpMethodInvokeService

/** 超时和重连后的结果补领入口，不重新调用目标业务方法。 */
internal object GetInvocationResultTool : DebugToolsMcpToolDefinition {
    override val name = DebugToolsMcpConstants.GET_INVOCATION_RESULT_TOOL_NAME
    override val description = "Query or recover a Java invocation using its invocationId after timeout or reconnect, without re-executing it. UNKNOWN_OR_PENDING does not prove the method is still running. Handles expire after 30 minutes and belong to this IDEA project."
    override val required = setOf("invocationId")
    override val properties = McpArguments.schema(""""invocationId":{"type":"string"},"waitMillis":{"type":"integer","minimum":0,"maximum":30000,"default":1000}""")
    override fun execute(project: Project, args: McpArguments): Any =
        DebugToolsMcpMethodInvokeService.getInstance(project).recoverInvocation(args.text("invocationId", true)!!,
            args.text("connectionId"), args.integer("waitMillis", 1000, 0, 30_000).toLong())
}
