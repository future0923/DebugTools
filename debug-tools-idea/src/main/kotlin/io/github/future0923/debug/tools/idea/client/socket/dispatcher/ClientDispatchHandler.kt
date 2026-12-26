package io.github.future0923.debug.tools.idea.client.socket.dispatcher

import io.github.future0923.debug.tools.common.protocal.packet.Packet
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.handler.timeout.IdleStateEvent

/**
 * 客户端分发器
 *
 * @author future0923
 */
class ClientDispatchHandler(
    private val dispatcher: ClientPacketDispatcher,
    private val onPacketReceived: () -> Unit = {},
) : SimpleChannelInboundHandler<Packet>() {

    override fun channelRead0(ctx: ChannelHandlerContext, packet: Packet) {
        onPacketReceived()
        dispatcher.dispatch(ctx, packet)
    }

    override fun userEventTriggered(ctx: ChannelHandlerContext, evt: Any) {
        if (evt is IdleStateEvent) {
            return
        }
        super.userEventTriggered(ctx, evt)
    }
}
