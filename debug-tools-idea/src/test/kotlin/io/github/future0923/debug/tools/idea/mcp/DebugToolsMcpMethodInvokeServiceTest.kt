package io.github.future0923.debug.tools.idea.mcp

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.base.utils.DebugToolsDigestUtil
import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.common.enums.ResultClassType
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.common.protocal.packet.request.RunTargetMethodRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.request.RecoverRunTargetMethodResponseRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.request.CancelRunTargetMethodStreamRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamEventType
import io.github.future0923.debug.tools.idea.mcp.core.McpToolException
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.idea.client.socket.ClientConnectState
import io.github.future0923.debug.tools.idea.client.socket.DebugToolsTcpClient
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpInvokeRequest
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpMethodInvokeService
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.netty.channel.embedded.EmbeddedChannel

/**
 * 校验 MCP 方法调用服务的连接选择、请求构造和响应等待。
 */
class DebugToolsMcpMethodInvokeServiceTest : BasePlatformTestCase() {

    override fun tearDown() {
        try {
            ProjectState.getInstance(project).removeAllConnectionInfos().forEach { info ->
                info.client.stop()
            }
            DebugToolsGlobalSettingState.getInstance().globalHeader.clear()
        } finally {
            super.tearDown()
        }
    }

    fun testSingleConnectionCanBeInvokedWithoutExplicitConnectionId() {
        val info = connect("connection-a", classLoader("loader-a", "identity-a"))
        val channel = EmbeddedChannel()
        setClientChannel(info.client, channel)
        setClientState(info.client, ClientConnectState.CONNECTED)

        val future = DebugToolsMcpMethodInvokeService.getInstance(project).invokeJavaMethodAsync(
            DebugToolsMcpInvokeRequest(
                connectionId = null,
                className = "demo.UserService",
                methodName = "find",
                parameterTypes = listOf("java.lang.String"),
                argsJson = """{"arg0":{"type":"simple","content":"42"}}""",
                classLoaderIdentity = null,
                timeoutMillis = 2_000,
            )
        )

        val packet = waitForOutboundPacket(channel) as RunTargetMethodRequestPacket
        assertEquals("demo.UserService", packet.runDTO.targetClassName)
        assertEquals("find", packet.runDTO.targetMethodName)
        assertEquals(listOf("java.lang.String"), packet.runDTO.targetMethodParameterTypes)
        assertEquals("identity-a", packet.runDTO.classLoader.identity)
        assertEquals("42", packet.runDTO.targetMethodContent["arg0"]?.content)

        val handled = DebugToolsMcpMethodInvokeService.getInstance(project).handleResponse(
            RunTargetMethodResponsePacket().apply {
                identity = packet.runDTO.identity
                applicationName = info.applicationName
                className = "demo.UserService"
                methodName = "find"
                methodParameterTypes = listOf("java.lang.String")
                resultClassType = ResultClassType.SIMPLE
                printResult = "Bob"
                duration = 15L
            }
        )

        assertTrue(handled)
        val result = future.get()
        assertTrue(result.success)
        assertEquals("Bob", result.result)
        assertEquals(15L, result.durationMillis)
    }

    fun testInvokeRequestMapsAllRunDtoOptions() {
        val info = connect("connection-a", classLoader("loader-a", "identity-a"))
        DebugToolsGlobalSettingState.getInstance().globalHeader["X-Global"] = "global"
        DebugToolsGlobalSettingState.getInstance().globalHeader["X-Override"] = "global"
        info.headerMap["X-Connection"] = "connection"
        info.headerMap["X-Override"] = "connection"
        val channel = EmbeddedChannel()
        setClientChannel(info.client, channel)
        setClientState(info.client, ClientConnectState.CONNECTED)

        DebugToolsMcpMethodInvokeService.getInstance(project).invokeJavaMethodAsync(
            DebugToolsMcpInvokeRequest(
                connectionId = "connection-a",
                className = "demo.JobService",
                methodName = "execute",
                parameterTypes = listOf("java.lang.String"),
                argsJson = """{"arg0":{"type":"simple","content":"42"}}""",
                headers = linkedMapOf("X-Request" to "request", "X-Override" to "request"),
                xxlJobParam = "job-param",
                traceMethodDTO = TraceMethodDTO().apply {
                    traceMethod = true
                    traceMaxDepth = 3
                    traceMyBatis = true
                    traceSQL = true
                    traceSkipStartGetSetCheckBox = true
                    traceBusinessPackageRegexp = "demo.service"
                    traceIgnorePackageRegexp = "demo.ignore"
                },
                methodAroundContent = "public class DemoAround {}",
                methodAroundContentIdentity = "around-identity",
                classLoaderIdentity = null,
                timeoutMillis = 2_000,
            )
        )

        val packet = waitForOutboundPacket(channel) as RunTargetMethodRequestPacket
        assertEquals("request", packet.runDTO.headers["X-Request"])
        assertEquals("request", packet.runDTO.headers["X-Override"])
        assertEquals("connection", packet.runDTO.headers["X-Connection"])
        assertEquals("global", packet.runDTO.headers["X-Global"])
        assertEquals("job-param", packet.runDTO.xxlJobParam)
        assertEquals(true, packet.runDTO.traceMethodDTO.traceMethod)
        assertEquals(3, packet.runDTO.traceMethodDTO.traceMaxDepth)
        assertEquals(true, packet.runDTO.traceMethodDTO.traceMyBatis)
        assertEquals(true, packet.runDTO.traceMethodDTO.traceSQL)
        assertEquals(true, packet.runDTO.traceMethodDTO.traceSkipStartGetSetCheckBox)
        assertEquals("demo.service", packet.runDTO.traceMethodDTO.traceBusinessPackageRegexp)
        assertEquals("demo.ignore", packet.runDTO.traceMethodDTO.traceIgnorePackageRegexp)
        assertEquals("public class DemoAround {}", packet.runDTO.methodAroundContent)
        assertEquals("around-identity", packet.runDTO.methodAroundContentIdentity)
    }

    fun testMethodAroundIdentityDefaultsToContentMd5() {
        val info = connect("connection-a", classLoader("loader-a", "identity-a"))
        val channel = EmbeddedChannel()
        setClientChannel(info.client, channel)
        setClientState(info.client, ClientConnectState.CONNECTED)
        val aroundContent = "public class DemoAround {}"

        DebugToolsMcpMethodInvokeService.getInstance(project).invokeJavaMethodAsync(
            DebugToolsMcpInvokeRequest(
                connectionId = "connection-a",
                className = "demo.JobService",
                methodName = "execute",
                parameterTypes = emptyList(),
                argsJson = "{}",
                methodAroundContent = aroundContent,
                classLoaderIdentity = null,
                timeoutMillis = 2_000,
            )
        )

        val packet = waitForOutboundPacket(channel) as RunTargetMethodRequestPacket
        assertEquals(aroundContent, packet.runDTO.methodAroundContent)
        assertEquals(DebugToolsDigestUtil.md5(aroundContent), packet.runDTO.methodAroundContentIdentity)
    }

    fun testMultipleConnectionsRequireExplicitConnectionId() {
        listOf(
            connect("connection-a", classLoader("loader-a", "identity-a")),
            connect("connection-b", classLoader("loader-b", "identity-b")),
        ).forEach { info ->
            setClientChannel(info.client, EmbeddedChannel())
            setClientState(info.client, ClientConnectState.CONNECTED)
        }

        val result = DebugToolsMcpMethodInvokeService.getInstance(project).invokeJavaMethodAsync(
            DebugToolsMcpInvokeRequest(
                connectionId = null,
                className = "demo.UserService",
                methodName = "find",
                parameterTypes = emptyList(),
                argsJson = "{}",
                headers = emptyMap(),
                xxlJobParam = null,
                traceMethodDTO = null,
                methodAroundContent = null,
                methodAroundContentIdentity = null,
                classLoaderIdentity = null,
                timeoutMillis = 1_000,
            )
        ).get()

        assertFalse(result.success)
        assertTrue(result.throwable.orEmpty().contains("connectionId"))
    }

    fun testTimeoutRetainsHandleAndConsumesLateResponse() {
        val info = connect("connection-a", classLoader("loader-a", "identity-a"))
        val channel = EmbeddedChannel()
        setClientChannel(info.client, channel)
        setClientState(info.client, ClientConnectState.CONNECTED)

        val result = DebugToolsMcpMethodInvokeService.getInstance(project).invokeJavaMethodAsync(
            DebugToolsMcpInvokeRequest(
                connectionId = "connection-a",
                className = "demo.UserService",
                methodName = "find",
                parameterTypes = emptyList(),
                argsJson = "{}",
                headers = emptyMap(),
                xxlJobParam = null,
                traceMethodDTO = null,
                methodAroundContent = null,
                methodAroundContentIdentity = null,
                classLoaderIdentity = null,
                timeoutMillis = 1,
            )
        ).get()
        val packet = waitForOutboundPacket(channel) as RunTargetMethodRequestPacket

        assertFalse(result.success)
        assertTrue(result.throwable.orEmpty().contains("timeout"))
        assertNotNull(result.invocationId)
        assertTrue(
            DebugToolsMcpMethodInvokeService.getInstance(project).handleResponse(
                RunTargetMethodResponsePacket().apply {
                    identity = packet.runDTO.identity
                }
            )
        )
        val recovered = DebugToolsMcpMethodInvokeService.getInstance(project).recoverInvocation(result.invocationId!!, "connection-a", 0)
        assertEquals("COMPLETED", recovered["state"])
        assertNotNull(recovered["result"])
        assertNull(channel.readOutbound<Any>())
    }

    fun testRecoveryOnlySendsRecoveryPacketAndRejectsAnotherTarget() {
        val info = connect("recover", classLoader("loader", "identity"))
        val channel = EmbeddedChannel()
        setClientChannel(info.client, channel)
        setClientState(info.client, ClientConnectState.CONNECTED)
        val service = DebugToolsMcpMethodInvokeService.getInstance(project)
        val result = service.invokeJavaMethodAsync(DebugToolsMcpInvokeRequest("recover", "demo.Service", "run", emptyList(), "{}", classLoaderIdentity = null, timeoutMillis = 1)).get()
        assertTrue(waitForOutboundPacket(channel) is RunTargetMethodRequestPacket)
        try {
            service.recoverInvocation(result.invocationId!!, "other", 0)
            fail("Mismatched target must fail before sending")
        } catch (error: McpToolException) { assertEquals("TARGET_MISMATCH", error.failure.code) }
        assertNull(channel.readOutbound<Any>())
        assertEquals("UNKNOWN_OR_PENDING", service.recoverInvocation(result.invocationId!!, "recover", 0)["state"])
        val recovery = waitForOutboundPacket(channel) as RecoverRunTargetMethodResponseRequestPacket
        assertEquals(result.invocationId, recovery.identity)
    }

    fun testStreamReturnsHandleAndCancelWaitsForAgentAcknowledgement() {
        val info = connect("stream", classLoader("loader", "identity"))
        val channel = EmbeddedChannel()
        setClientChannel(info.client, channel)
        setClientState(info.client, ClientConnectState.CONNECTED)
        val service = DebugToolsMcpMethodInvokeService.getInstance(project)
        val future = service.invokeJavaMethodAsync(DebugToolsMcpInvokeRequest("stream", "demo.Service", "events", emptyList(), "{}", classLoaderIdentity = null, timeoutMillis = 2000))
        val request = waitForOutboundPacket(channel) as RunTargetMethodRequestPacket
        val id = request.runDTO.identity
        assertTrue(service.handleStream(RunTargetMethodStreamResponsePacket().apply {
            identity = id; eventType = RunTargetMethodStreamEventType.NEXT; data = "first"
        }))
        assertEquals("STREAM_AVAILABLE", future.get().status)
        assertEquals("STREAMING", service.readStream(id, "stream", 0, 10)["state"])
        assertEquals(true, service.cancelStream(id, "stream")["cancelRequested"])
        assertEquals(id, (waitForOutboundPacket(channel) as CancelRunTargetMethodStreamRequestPacket).identity)
        assertEquals(false, service.readStream(id, "stream", 0, 10)["complete"])
        service.handleStream(RunTargetMethodStreamResponsePacket().apply { identity = id; eventType = RunTargetMethodStreamEventType.CANCELLED })
        assertEquals("CANCELLED", service.readStream(id, "stream", 0, 10)["state"])
        assertEquals(false, service.cancelStream(id, "stream")["cancelRequested"])
        assertNull(channel.readOutbound<Any>())
    }

    private fun connect(connectionId: String, classLoader: AllClassLoaderRes.Item): ProjectState.ConnectionInfo {
        val info = ProjectState.getInstance(project).createConnectionInfo(
            applicationName = "demo-$connectionId",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = connectionId,
        )
        info.defaultClassLoader = classLoader
        ProjectState.getInstance(project).upsertConnectionInfo(info)
        return info
    }

    private fun classLoader(name: String, identity: String): AllClassLoaderRes.Item {
        return AllClassLoaderRes.Item(name, identity)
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

    private fun waitForOutboundPacket(channel: EmbeddedChannel): Any {
        val deadline = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < deadline) {
            val packet = channel.readOutbound<Any>()
            if (packet != null) {
                return packet
            }
            Thread.sleep(10)
        }
        error("Timed out waiting for outbound packet")
    }
}
