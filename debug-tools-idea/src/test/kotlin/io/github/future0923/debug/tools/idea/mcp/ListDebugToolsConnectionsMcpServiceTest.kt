package io.github.future0923.debug.tools.idea.mcp

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.base.enums.PrintSqlType
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.idea.client.socket.ClientConnectState
import io.github.future0923.debug.tools.idea.client.socket.DebugToolsTcpClient
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsconnections.ListDebugToolsConnectionsMcpService
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.netty.channel.embedded.EmbeddedChannel

class ListDebugToolsConnectionsMcpServiceTest : BasePlatformTestCase() {

    override fun tearDown() {
        try {
            ProjectState.getInstance(project).removeAllConnectionInfos().forEach { info ->
                info.client.stop()
            }
        } finally {
            super.tearDown()
        }
    }

    fun testListsCurrentConnectionDetails() {
        val info = ProjectState.getInstance(project).createConnectionInfo(
            applicationName = "demo.Application",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "local:demo.Application:1001",
            source = ProjectState.ConnectionSource.LOCAL,
            remark = "local demo",
        )
        info.defaultClassLoader = AllClassLoaderRes.Item("AppClassLoader", "loader-1")
        info.headerMap["X-Debug"] = "true"
        info.printSqlType = PrintSqlType.PRETTY
        setClientChannel(info.client, EmbeddedChannel())
        setClientState(info.client, ClientConnectState.CONNECTED)
        ProjectState.getInstance(project).upsertConnectionInfo(info)

        val result = ListDebugToolsConnectionsMcpService.list(project)

        assertEquals(1, result.count)
        val connection = result.connections.single()
        assertEquals("local:demo.Application:1001", connection.connectionId)
        assertEquals("demo.Application", connection.applicationName)
        assertEquals("1001", connection.pid)
        assertEquals("LOCAL", connection.source)
        assertEquals("127.0.0.1", connection.host)
        assertEquals(12345, connection.port)
        assertEquals(22222, connection.httpPort)
        assertEquals("local demo", connection.remark)
        assertEquals("CONNECTED", connection.state)
        assertTrue(connection.active)
        assertEquals(mapOf("X-Debug" to "true"), connection.headers)
        assertEquals("PRETTY", connection.printSqlType)
        assertEquals("AppClassLoader", connection.defaultClassLoader?.name)
        assertEquals("loader-1", connection.defaultClassLoader?.identity)
    }

    private fun setClientChannel(client: DebugToolsTcpClient, channel: EmbeddedChannel) {
        val field = client.javaClass.getDeclaredField("channel").apply {
            isAccessible = true
        }
        field.set(client, channel)
    }

    private fun setClientState(client: DebugToolsTcpClient, state: ClientConnectState) {
        val field = client.javaClass.getDeclaredField("state").apply {
            isAccessible = true
        }
        field.set(client, state)
    }
}
