package io.github.future0923.debug.tools.idea.wsl

import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessOutputTypes
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.base.config.AgentArgs
import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.base.utils.DebugToolsLibUtils
import io.github.future0923.debug.tools.idea.client.socket.ClientConnectState
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertNotEquals

/** 使用真实打包 agent/HTTP/TCP 验证跨系统协议；仅将 WSL 文件入口映射到测试临时目录。 */
class WslAutoAttachServiceTest : BasePlatformTestCase() {
    fun testConcurrentStartupUsesActualPortsAndNeverRequiresProcessPid() {
        val service = WslAutoAttachService(project)
        try {
            AgentTarget(service).use { first ->
                AgentTarget(service).use { second ->
                    val firstInfo = first.awaitConnection()
                    val secondInfo = second.awaitConnection()
                    assertNotEquals(firstInfo.connectionId, secondInfo.connectionId)
                    assertNotEquals(firstInfo.wslMetadata!!.agentInstanceId, secondInfo.wslMetadata!!.agentInstanceId)
                    assertTrue(firstInfo.port > 0 && firstInfo.httpPort!! > 0)
                    assertEquals(ProjectState.ConnectionSource.REMOTE, firstInfo.source)
                    assertEquals("Debian", firstInfo.wslMetadata!!.distribution)
                    assertEquals(firstInfo.pid, service.processIdFor(first.handler))

                    first.stop()
                    await("terminated process must stop only its connection") {
                        firstInfo.client.state == ClientConnectState.STOPPED && !Files.exists(first.files.hostRoot)
                    }
                    assertTrue(secondInfo.client.isActive)
                    assertTrue(Files.exists(second.files.hostRoot.resolve("agent.jar")))

                    // 活着的 WSL JVM 重连时仍绑定原实例，新 client 也必须随原 handler 释放。
                    secondInfo.client.disconnect()
                    service.reconnect(second.files.startupId)
                    val reconnected = second.awaitConnection { it !== secondInfo }
                    second.stop()
                    await("reconnected client must stop with the process") { reconnected.client.state == ClientConnectState.STOPPED }
                }
            }
        } finally { service.dispose() }
    }

    fun testStaleOrOtherAgentIdentityCannotTakeOverAConnection() {
        val service = WslAutoAttachService(project)
        try {
            AgentTarget(service).use { target ->
                val info = target.awaitConnection()
                val ready = target.session.ready!!
                assertTrue(service.matchesEndpoint("127.0.0.1", ready))
                assertFalse(service.matchesEndpoint("127.0.0.1", ready.copy(agentInstanceId = UUID.randomUUID().toString())))
                assertFalse(service.matchesEndpoint("127.0.0.1", ready.copy(pid = "999999999")))

                // 重放相同 UUID 到另一个 handler 后，终止该 handler 不得断开原连接。
                val foreign = TestHandler()
                service.watchProcess(foreign)
                foreign.startNotify()
                foreign.text(WslStartupProtocol.STARTING_PREFIX + target.files.startupId + "\n")
                foreign.terminated()
                assertTrue(info.client.isActive)
            }
        } finally { service.dispose() }
    }

    fun testServiceDisposalCancelsConnectionAndRemovesListeners() {
        val service = WslAutoAttachService(project)
        AgentTarget(service).use { target ->
            val info = target.awaitConnection()
            service.dispose()
            await("project service disposal must release the connection and files") {
                info.client.state == ClientConnectState.STOPPED && !Files.exists(target.files.hostRoot)
            }
            assertTrue(target.process.isAlive)
            target.handler.text(WslStartupProtocol.STARTING_PREFIX + target.files.startupId + "\n")
            assertEquals(ClientConnectState.STOPPED, info.client.state)
        }
    }

    fun testPreparingStartupCopiesConfigsAndRewritesOnlyTargetPaths() {
        val service = WslAutoAttachService(project)
        val fixture = Files.createTempDirectory("debug-tools-wsl-config-")
        try {
            val source = Files.writeString(fixture.resolve("忽略 SQL, 配置.conf"), "select 1\n")
            val files = launchFiles(fixture.resolve("target"))
            val args = AgentArgs().apply { ignoreSqlConfigPath = source.toString() }
            val (_, agentPath) = service.prepare(DebugToolsWslTarget("Debian"), packagedAgent().toString(), args, true, files)
            assertEquals(files.targetPath("agent.jar"), agentPath)
            assertEquals(files.targetPath("ignore-sql.conf"), args.ignoreSqlConfigPath)
            assertEquals("select 1\n", Files.readString(files.hostRoot.resolve("ignore-sql.conf")))
            assertEquals("true", args.server)
            assertEquals("false", args.autoAttach)
            assertEquals("0", args.tcpPort)
            assertEquals("0", args.httpPort)
            service.dispose()
            await("unstarted launches are released with the project") { !Files.exists(files.hostRoot) }
        } finally {
            service.dispose()
            fixture.toFile().deleteRecursively()
        }
    }

    fun testStoppingBeforeHandshakePreventsLateOutputFromCreatingAConnection() {
        val service = WslAutoAttachService(project)
        val fixture = Files.createTempDirectory("debug-tools-wsl-cancel-")
        try {
            val files = launchFiles(fixture.resolve("target"))
            service.prepare(DebugToolsWslTarget("Debian"), packagedAgent().toString(), AgentArgs(), true, files)
            val handler = TestHandler()
            service.watchProcess(handler)
            handler.startNotify()
            handler.text(WslStartupProtocol.STARTING_PREFIX + files.startupId + "\n")
            handler.terminated()
            handler.text(WslStartupProtocol.STARTING_PREFIX + files.startupId + "\n")
            await("cancelled startup files must be released") { !Files.exists(files.hostRoot) }
            assertTrue(ProjectState.getInstance(project).getConnectionInfos().none { it.wslMetadata?.startupId == files.startupId })
        } finally {
            service.dispose()
            fixture.toFile().deleteRecursively()
        }
    }

    fun testBuiltinCachePathAlwaysUsesTheCurrentPackagedAgent() {
        val fixture = Files.createTempDirectory("debug-tools-wsl-cache-")
        val files = launchFiles(fixture.resolve("target"))
        try {
            // 不改写用户的缓存文件；即使同版本缓存陈旧，也必须复制本插件的资源。
            val cached = DebugToolsLibUtils.getDebugToolsLibDir().toPath()
                .resolve(IdeaPluginProjectConstants.AGENT_TMP_PREFIX + ProjectConstants.VERSION + ".jar")
            files.copyAgent(cached)
            assertEquals(Files.size(packagedAgent()), Files.size(files.hostRoot.resolve("agent.jar")))
            assertTrue(Files.mismatch(packagedAgent(), files.hostRoot.resolve("agent.jar")) == -1L)
        } finally { fixture.toFile().deleteRecursively() }
    }

    fun testUnsupportedCustomAgentFailsBeforeInjectionAndRemovesPreparedFiles() {
        val service = WslAutoAttachService(project)
        val fixture = Files.createTempDirectory("debug-tools-wsl-old-agent-")
        val files = launchFiles(fixture.resolve("target"))
        try {
            val oldAgent = fixture.resolve("old-agent.jar")
            java.util.jar.JarOutputStream(Files.newOutputStream(oldAgent)).use { }
            var rejected = false
            try {
                service.prepare(DebugToolsWslTarget("Debian"), oldAgent.toString(), AgentArgs(), true, files)
            } catch (_: IllegalArgumentException) { rejected = true }
            assertTrue(rejected)
            assertFalse(Files.exists(files.hostRoot))
        } finally {
            service.dispose()
            fixture.toFile().deleteRecursively()
        }
    }

    /** 测试 handler 不提供 Process 或 PID，证明连接及结束清理仅依赖启动协议。 */
    private class TestHandler(private val target: Process? = null) : ProcessHandler() {
        fun text(text: String) = notifyTextAvailable(text, ProcessOutputTypes.STDOUT)
        fun terminated() = notifyProcessTerminated(0)
        override fun destroyProcessImpl() { target?.destroy() }
        override fun detachProcessImpl() = notifyProcessDetached()
        override fun detachIsDefault() = false
        override fun getProcessInput(): OutputStream? = target?.outputStream
    }

    /** 独立 JVM 通过真实 premain 输出握手，不在测试中伪造服务器身份或端口。 */
    private inner class AgentTarget(service: WslAutoAttachService) : AutoCloseable {
        private val fixture = Files.createTempDirectory("debug-tools-wsl-agent-")
        val files = launchFiles(fixture.resolve("target"))
        val session: WslAutoAttachService.Session
        val process: Process
        val handler: TestHandler
        private val output = StringBuffer()
        private val pump: Thread

        init {
            val compilerHome = Path.of(System.getProperty("debugTools.test.javaHome", System.getProperty("java.home")))
            val javaHome = System.getProperty("debugTools.test.javaHomes")?.split(java.io.File.pathSeparator)
                ?.lastOrNull { it.isNotBlank() }?.let(Path::of) ?: compilerHome
            val source = Files.writeString(fixture.resolve("WslTarget.java"),
                "public class WslTarget { public static void main(String[] args) throws Exception { System.out.println(\"APPLICATION_READY\"); System.in.read(); } }")
            val log = fixture.resolve("compile.log")
            val compiler = ProcessBuilder(compilerHome.resolve("bin/javac").toString(), "--release", "8", source.toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start()
            assertTrue("Fixture compilation timed out", compiler.waitFor(30, TimeUnit.SECONDS))
            assertEquals(Files.readString(log), 0, compiler.exitValue())
            val args = AgentArgs().apply {
                applicationName = "WslFixture"
                hotswap = "false"
                autoHotswap = "false"
            }
            session = service.prepare(DebugToolsWslTarget("Debian"), packagedAgent().toString(), args, true, files).first
            process = ProcessBuilder(javaHome.resolve("bin/java").toString(), "-Duser.home=$fixture",
                "-D${WslStartupProtocol.STARTUP_PROPERTY}=${files.startupId}",
                "-javaagent:${files.hostRoot.resolve("agent.jar")}=${args.format()}", "-cp", fixture.toString(), "WslTarget")
                .redirectErrorStream(true).start()
            handler = TestHandler(process)
            service.watchProcess(handler)
            handler.startNotify()
            pump = Thread({
                process.inputStream.bufferedReader().useLines { lines -> lines.forEach { line ->
                    output.append(line).append('\n')
                    handler.text(line + "\n")
                } }
                process.waitFor()
                handler.terminated()
            }, "DebugTools-WSL-Test-Pump").apply { isDaemon = true; start() }
        }

        fun awaitConnection(extra: (ProjectState.ConnectionInfo) -> Boolean = { true }): ProjectState.ConnectionInfo {
            var found: ProjectState.ConnectionInfo? = null
            try {
                await("agent must connect without a PID API") {
                    if (!process.isAlive) throw AssertionError("Agent exited: $output")
                    found = ProjectState.getInstance(project).getConnectionInfos()
                        .firstOrNull { it.wslMetadata?.startupId == files.startupId && it.client.isActive && extra(it) }
                    found != null
                }
            } catch (failure: Throwable) {
                throw AssertionError("Agent output:\n$output", failure)
            }
            return found!!
        }

        fun stop() {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
            pump.join(5000)
        }

        override fun close() {
            stop()
            await("process files must be released before deleting the fixture") { !Files.exists(files.hostRoot) }
            fixture.toFile().deleteRecursively()
        }
    }

    private fun packagedAgent(): Path = Path.of("src/main/resources" + IdeaPluginProjectConstants.AGENT_JAR_PATH).toAbsolutePath()

    /** 模拟 UNC 到 Linux 目标目录的映射，文件操作与生产实现相同。 */
    private fun launchFiles(root: Path): WslLaunchFiles {
        val id = UUID.randomUUID().toString()
        Files.createDirectory(root)
        return WslLaunchFiles(id, "/tmp/debug-tools-$id", root)
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (System.nanoTime() < deadline) {
            if (condition()) return
            Thread.sleep(20)
        }
        assertTrue(message, condition())
    }
}
