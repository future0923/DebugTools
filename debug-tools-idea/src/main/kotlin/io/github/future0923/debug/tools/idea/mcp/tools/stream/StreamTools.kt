package io.github.future0923.debug.tools.idea.mcp.tools.stream

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpMethodInvokeService

/** 流式读取和取消使用同一调用句柄，不能重新执行源方法。 */
internal object ReadInvocationStreamTool : DebugToolsMcpToolDefinition {
    override val name = "read_invocation_stream"
    override val description = "Read bounded Flux/SSE events by invocationId and afterCursor. Up to 256 events are retained; gap and droppedEvents report lost history. Collection requests cancellation after five minutes. Does not replay or reinvoke."
    override val required = setOf("invocationId")
    override val properties = McpArguments.schema(""""invocationId":{"type":"string"},"afterCursor":{"type":"integer","minimum":0},"limit":{"type":"integer","minimum":1,"maximum":256,"default":100}""")
    override fun execute(project: Project, args: McpArguments): Any =
        DebugToolsMcpMethodInvokeService.getInstance(project).readStream(args.text("invocationId", true)!!,
            args.text("connectionId"), args.nonnegativeLong("afterCursor"), args.integer("limit", 100, 1, 256))
}

/** 取消请求回执与服务端终态分开，避免把 socket 发送成功当成取消完成。 */
internal object CancelInvocationStreamTool : DebugToolsMcpToolDefinition {
    override val name = "cancel_invocation_stream"
    override val description = "Request cancellation of this invocation's Flux/SSE subscription. Confirm CANCELLED/COMPLETE/ERROR using read_invocation_stream; this never interrupts arbitrary Java threads."
    override val required = setOf("invocationId")
    override val properties = McpArguments.schema(""""invocationId":{"type":"string"}""")
    override fun execute(project: Project, args: McpArguments): Any =
        DebugToolsMcpMethodInvokeService.getInstance(project).cancelStream(args.text("invocationId", true)!!, args.text("connectionId"))
}
