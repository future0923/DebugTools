package io.github.future0923.debug.tools.idea.client.socket.dispatcher

import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.timeout.IdleStateEvent
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import org.junit.Test

/**
 * 校验客户端 idle 事件处理，避免 Suspend All 断点期间误判 agent 失联。
 */
class ClientDispatchHandlerTest {

    @Test
    fun `reader idle keeps channel open while target application may be suspended`() {
        val channel = EmbeddedChannel(ClientDispatchHandler(ClientPacketDispatcher()))

        channel.pipeline().fireUserEventTriggered(IdleStateEvent.READER_IDLE_STATE_EVENT)

        assertTrue(channel.isOpen)
        channel.close()
    }

    @Test
    fun `writer idle does not send heartbeat packet`() {
        val channel = EmbeddedChannel(ClientDispatchHandler(ClientPacketDispatcher()))

        channel.pipeline().fireUserEventTriggered(IdleStateEvent.WRITER_IDLE_STATE_EVENT)

        assertNull(channel.readOutbound<Any>())
        channel.close()
    }
}
