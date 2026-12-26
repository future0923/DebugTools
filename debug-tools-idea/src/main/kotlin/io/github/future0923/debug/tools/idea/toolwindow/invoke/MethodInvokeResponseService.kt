package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.protocal.packet.request.RecoverRunTargetMethodResponseRequestPacket
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamEventType
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordStorageService
import io.github.future0923.debug.tools.idea.ui.main.StreamDisplayConfig
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * 按请求 identity 将方法调用响应投递回发起请求的调用页。
 */
@Service(Service.Level.PROJECT)
class MethodInvokeResponseService(private val project: Project) : Disposable {

    private val pendingResponsesByIdentity = ConcurrentHashMap<String, ConcurrentLinkedQueue<PendingResponse>>()

    /**
     * 注册等待响应的调用页，后续 socket 响应会优先投递到这里。
     */
    fun register(
        identity: String,
        panel: MethodInvokePanel,
        connectionId: String,
        recordIdentity: String,
        streamDisplayConfig: StreamDisplayConfig = StreamDisplayConfig(),
        recoverable: Boolean = true,
    ) {
        InvokeRecordStorageService.getInstance(project).registerPendingRequestIdentity(identity, recordIdentity)
        pendingResponsesByIdentity
            .computeIfAbsent(identity) { ConcurrentLinkedQueue() }
            .add(PendingResponse(panel, connectionId, recordIdentity, streamDisplayConfig, recoverable))
    }

    /**
     * 调用页关闭时清理它占用的所有等待响应记录。
     */
    fun unregisterPanel(panel: MethodInvokePanel) {
        pendingResponsesByIdentity.entries.removeIf { entry ->
            entry.value.removeIf { it.panel == panel }
            entry.value.isEmpty()
        }
    }

    /**
     * 返回 true 表示响应已嵌入调用页展示，false 表示调用方需要走旧弹窗兜底。
     */
    fun handle(packet: RunTargetMethodResponsePacket): Boolean {
        val identity = packet.identity?.takeIf { it.isNotBlank() } ?: return false
        val queue = pendingResponsesByIdentity[identity] ?: return false
        val pendingResponse = queue.poll() ?: return false
        if (queue.isEmpty()) {
            pendingResponsesByIdentity.remove(identity, queue)
        }
        pendingResponse.panel.showResponse(packet, pendingResponse.connectionId, pendingResponse.recordIdentity)
        return true
    }

    /**
     * 流式响应需要保持注册关系，直到 COMPLETE/ERROR/CANCELLED 这类终态事件到达。
     */
    fun handleStream(packet: RunTargetMethodStreamResponsePacket): Boolean {
        val identity = packet.identity?.takeIf { it.isNotBlank() } ?: return false
        val queue = pendingResponsesByIdentity[identity] ?: return false
        val pendingResponse = queue.peek() ?: return false
        pendingResponse.recoverable = false
        pendingResponse.panel.showStreamingResponseEvent(
            packet.toStreamingEvent(),
            identity,
            pendingResponse.connectionId,
            pendingResponse.streamDisplayConfig,
        )
        if (packet.eventType != RunTargetMethodStreamEventType.NEXT) {
            InvokeRecordStorageService.getInstance(project).updateStreamEnd(identity, packet)
            queue.poll()
            if (queue.isEmpty()) {
                pendingResponsesByIdentity.remove(identity, queue)
            }
        }
        return true
    }

    /**
     * 连接恢复到应用层可用后，向 agent 补领该连接上未完成的非流式响应。
     */
    fun recoverPendingResponses(connectionId: String) {
        pendingResponsesByIdentity.forEach { (identity, queue) ->
            if (queue.any { it.connectionId == connectionId && it.recoverable }) {
                SocketSendUtils.sendRecover(project, connectionId, RecoverRunTargetMethodResponseRequestPacket(identity))
            }
        }
    }

    override fun dispose() {
        pendingResponsesByIdentity.clear()
    }

    private data class PendingResponse(
        val panel: MethodInvokePanel,
        val connectionId: String,
        val recordIdentity: String,
        val streamDisplayConfig: StreamDisplayConfig,
        @Volatile var recoverable: Boolean,
    )

    companion object {
        fun getInstance(project: Project): MethodInvokeResponseService =
            DebugToolsPlatformCompat.service(project, MethodInvokeResponseService::class.java)
    }
}

private fun RunTargetMethodStreamResponsePacket.toStreamingEvent(): StreamingInvokeResponseEvent {
    return StreamingInvokeResponseEvent(
        sequence = sequence ?: 0,
        kind = when (eventType) {
            RunTargetMethodStreamEventType.COMPLETE -> StreamingInvokeResponseEvent.Kind.COMPLETE
            RunTargetMethodStreamEventType.ERROR -> StreamingInvokeResponseEvent.Kind.ERROR
            RunTargetMethodStreamEventType.CANCELLED -> StreamingInvokeResponseEvent.Kind.CANCELLED
            RunTargetMethodStreamEventType.NEXT, null -> StreamingInvokeResponseEvent.Kind.NEXT
        },
        data = data,
        dataClassName = dataClassName,
        event = event,
        id = eventId,
        retry = retry,
        comment = comment,
        throwable = throwable,
    )
}
