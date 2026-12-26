package io.github.future0923.debug.tools.idea.client.socket

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.protocal.packet.response.HeartBeatResponsePacket
import io.github.future0923.debug.tools.common.protocal.packet.response.HotDeployResponsePacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunGroovyScriptResponsePacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import io.github.future0923.debug.tools.idea.client.socket.dispatcher.ClientPacketDispatcher
import io.github.future0923.debug.tools.idea.client.socket.handler.HeartBeatResponseHandler
import io.github.future0923.debug.tools.idea.client.socket.handler.HotDeployResponsePacketHandler
import io.github.future0923.debug.tools.idea.client.socket.handler.RunGroovyScriptResponseHandler
import io.github.future0923.debug.tools.idea.client.socket.handler.RunTargetMethodResponseHandler
import io.github.future0923.debug.tools.idea.client.socket.handler.RunTargetMethodStreamResponseHandler

/**
 * 客户端默认的分发器工厂类
 *
 * @author future0923
 */
object ClientDispatcherFactory {

    fun createDefault(project: Project): ClientPacketDispatcher {
        val d = ClientPacketDispatcher()
        d.register(HeartBeatResponsePacket::class.java, HeartBeatResponseHandler)
        d.register(RunTargetMethodResponsePacket::class.java, RunTargetMethodResponseHandler(project))
        d.register(RunTargetMethodStreamResponsePacket::class.java, RunTargetMethodStreamResponseHandler(project))
        d.register(RunGroovyScriptResponsePacket::class.java, RunGroovyScriptResponseHandler(project))
        d.register(HotDeployResponsePacket::class.java, HotDeployResponsePacketHandler(project))
        return d
    }
}
