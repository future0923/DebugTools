package io.github.future0923.debug.tools.idea.wsl

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Properties
import java.util.UUID

/** 协议与分块解析在无 WSL 的构建机上也必须完整验证。 */
class WslStartupProtocolTest {
    @Test
    fun `SDK namespace selects the actual distro and never guesses from a Windows SDK`() {
        val target = DebugToolsWslTarget.fromSdkPath("\\\\wsl.localhost\\Debian\\usr\\lib\\jvm\\java-25-openjdk-amd64")!!
        assertEquals("Debian", target.distribution)
        assertEquals("wsl.localhost/Debian/tmp/agent.jar", target.hostPath("/tmp/agent.jar").toString().replace('\\', '/').trimStart('/'))
        assertEquals("Ubuntu-24.04", DebugToolsWslTarget.fromSdkPath("//wsl$/Ubuntu-24.04/usr/lib/jvm/jdk")!!.distribution)
        assertNull(DebugToolsWslTarget.fromSdkPath("C:\\Program Files\\Java\\jdk-25"))
        assertNull(DebugToolsWslTarget.fromSdkPath("//server/share/jdk"))
        assertNull(DebugToolsWslTarget.fromSdkPath("//wsl.localhost/../jdk"))
    }

    @Test
    fun `readiness requires matching protocol identity and real distinct ports`() {
        val ready = WslStartupProtocol.parseReady(line())!!
        assertEquals("25", ready.pid)
        assertEquals("测试服务", ready.applicationName)
        assertNull(WslStartupProtocol.parseReady(line(mapOf("protocolVersion" to "2"))))
        assertNull(WslStartupProtocol.parseReady(line(mapOf("startupId" to "1-1-1-1-1"))))
        assertNull(WslStartupProtocol.parseReady(line(mapOf("tcpPort" to "0"))))
        assertNull(WslStartupProtocol.parseReady(line(mapOf("tcpPort" to "65536"))))
        assertNull(WslStartupProtocol.parseReady(line(mapOf("httpPort" to "20001"))))
        assertNull(WslStartupProtocol.parseReady(line(mapOf("pid" to "-1"))))
        assertNull(WslStartupProtocol.parseReady(WslStartupProtocol.READY_PREFIX + "truncated!"))
    }

    @Test
    fun `arbitrary console chunks and oversized business lines do not lose the next handshake`() {
        val lines = mutableListOf<String>()
        val decoder = WslStartupProtocol.Lines(lines::add)
        val protocol = line()
        val output = "normal startup\r\n" + "x".repeat(WslStartupProtocol.MAX_LINE_LENGTH + 1) + "\n$protocol\n"
        output.chunked(3).forEach(decoder::accept)
        assertEquals(2, lines.size)
        assertEquals("normal startup", lines[0])
        assertNotNull(WslStartupProtocol.parseReady(lines[1]))
    }

    @Test
    fun `network fallback accepts only bounded IPv4 addresses`() {
        assertEquals(listOf("172.24.8.2", "192.168.1.3"), DebugToolsWslTarget.parseAddresses(
            "172.24.8.2 192.168.1.3 172.24.8.2\n127.0.0.1 0.0.0.0 999.2.3.4 host.example ::1"))
    }

    /** 用与 agent 相同的 Java Properties/Base64 编码构造真实协议行。 */
    private fun line(overrides: Map<String, String> = emptyMap()): String {
        val values = mapOf("protocolVersion" to "1", "startupId" to UUID.randomUUID().toString(),
            "agentInstanceId" to UUID.randomUUID().toString(), "pid" to "25", "tcpPort" to "20001",
            "httpPort" to "20002", "applicationName" to "测试服务") + overrides
        val properties = Properties().apply { putAll(values) }
        val bytes = ByteArrayOutputStream().also { properties.store(it, null) }.toByteArray()
        return WslStartupProtocol.READY_PREFIX + Base64.getEncoder().encodeToString(bytes)
    }
}
