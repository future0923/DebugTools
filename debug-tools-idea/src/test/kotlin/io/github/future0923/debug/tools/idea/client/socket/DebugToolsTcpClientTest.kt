package io.github.future0923.debug.tools.idea.client.socket

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.netty.channel.embedded.EmbeddedChannel
import java.nio.file.Files
import java.nio.file.Path

/**
 * 校验 TCP client 对连接失败状态的显式收口，避免 UI 长时间停在连接中。
 */
class DebugToolsTcpClientTest : BasePlatformTestCase() {

    fun testTcpClientDoesNotReferenceInternalPooledByteBufAllocator() {
        val source = Files.readString(
            Path.of(
                "src/main/kotlin/io/github/future0923/debug/tools/idea/client/socket/DebugToolsTcpClient.kt",
            ),
        )

        assertFalse(source.contains("PooledByteBufAllocator"))
    }

    fun testMarkConnectFailedUpdatesStateAndStopsClient() {
        val client = DebugToolsTcpClient(ClientConfig(), ClientDispatcherFactory.createDefault(project))

        client.markConnectFailed()

        assertEquals(ClientConnectState.CONNECT_FAILED, client.state)
        assertFalse(client.canConnect)
    }

    fun testReconnectLimitKeepsClientAvailableForLongDebugPause() {
        val client = DebugToolsTcpClient(ClientConfig(), ClientDispatcherFactory.createDefault(project))
        try {
            setRetryCount(client, 10)

            scheduleReconnect(client)

            assertEquals(ClientConnectState.RECONNECTING, client.state)
            assertTrue(client.canConnect)
        } finally {
            client.stop()
        }
    }

    fun testReconnectTcpSuccessWaitsForApplicationPacketBeforeConnected() {
        val client = DebugToolsTcpClient(ClientConfig(), ClientDispatcherFactory.createDefault(project))
        try {
            scheduleReconnect(client)

            connectSuccess(client, markConnectedImmediately = false)

            assertEquals(ClientConnectState.RECONNECTING, client.state)
            assertTrue(client.isChannelActive)
            assertFalse(client.isActive)

            client.markApplicationReady()

            assertEquals(ClientConnectState.CONNECTED, client.state)
            assertTrue(client.isActive)
        } finally {
            client.stop()
        }
    }

    fun testReconnectTcpSuccessNotifiesChannelActiveBeforeApplicationReady() {
        val client = DebugToolsTcpClient(ClientConfig(), ClientDispatcherFactory.createDefault(project))
        var notified = false
        try {
            client.addChannelActiveListener {
                notified = true
            }
            scheduleReconnect(client)

            connectSuccess(client, markConnectedImmediately = false)

            assertTrue(notified)
            assertEquals(ClientConnectState.RECONNECTING, client.state)
        } finally {
            client.stop()
        }
    }

    private fun setRetryCount(client: DebugToolsTcpClient, value: Int) {
        val retryCountField = DebugToolsTcpClient::class.java.getDeclaredField("retryCount").apply {
            isAccessible = true
        }
        retryCountField.set(client, value)
    }

    private fun scheduleReconnect(client: DebugToolsTcpClient) {
        val method = DebugToolsTcpClient::class.java.getDeclaredMethod("scheduleReconnect").apply {
            isAccessible = true
        }
        method.invoke(client)
    }

    private fun connectSuccess(client: DebugToolsTcpClient, markConnectedImmediately: Boolean) {
        val channel = EmbeddedChannel()
        val future = channel.newSucceededFuture()
        val method = DebugToolsTcpClient::class.java.getDeclaredMethod(
            "connectSuccess",
            io.netty.channel.ChannelFuture::class.java,
            Boolean::class.javaPrimitiveType,
        ).apply {
            isAccessible = true
        }
        method.invoke(client, future, markConnectedImmediately)
    }
}
