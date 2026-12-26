package io.github.future0923.debug.tools.idea.client.socket.dispatcher

import io.github.future0923.debug.tools.common.handler.PacketHandler
import io.github.future0923.debug.tools.common.protocal.packet.Packet
import io.netty.channel.ChannelHandlerContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 客户端数据包分发器
 *
 * @author future0923
 */
class ClientPacketDispatcher {

    private val handlers: MutableMap<Class<out Packet>, PacketHandler<*>> = ConcurrentHashMap()

    fun <P : Packet> register(type: Class<P>, handler: PacketHandler<P>) {
        handlers[type] = handler
    }

    fun dispatch(ctx: ChannelHandlerContext, packet: Packet) {
        @Suppress("UNCHECKED_CAST")
        val handler = handlers[packet.javaClass] as? PacketHandler<Packet> ?: return
        handler.handle(ctx, packet)
    }
}
