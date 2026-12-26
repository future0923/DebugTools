package io.github.future0923.debug.tools.idea.client.socket.handler

import io.github.future0923.debug.tools.base.logging.Logger
import io.github.future0923.debug.tools.common.handler.PacketHandler
import io.github.future0923.debug.tools.common.protocal.packet.response.HeartBeatResponsePacket
import io.netty.channel.ChannelHandlerContext

/**
 * 心跳响应
 *
 * @author future0923
 */
object HeartBeatResponseHandler : PacketHandler<HeartBeatResponsePacket> {

    private val logger = Logger.getLogger(HeartBeatResponseHandler::class.java)

    override fun handle(ctx: ChannelHandlerContext, packet: HeartBeatResponsePacket) {
        logger.debug("heartbeat response ok: {}", packet)
    }
}
