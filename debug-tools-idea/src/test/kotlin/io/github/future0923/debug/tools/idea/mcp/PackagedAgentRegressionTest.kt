package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.common.codec.PacketCodecNetty
import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.common.protocal.packet.Packet
import io.github.future0923.debug.tools.common.protocal.packet.request.RecoverRunTargetMethodResponseRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.request.RunTargetMethodRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import io.netty.buffer.Unpooled
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit

/** 每次启动独立 JVM 加载最终 agent jar，经真实 TCP/HTTP 验证；不连接用户应用。 */
class PackagedAgentRegressionTest {
    @Test(timeout = 600000)
    fun `packaged agent preserves single execution recovery target binding and watch cleanup`() {
        val homes = System.getProperty("debugTools.test.javaHomes", System.getProperty("debugTools.test.javaHome", System.getProperty("java.home")))
            .split(java.io.File.pathSeparator).filter { it.isNotBlank() }.distinct()
        assertTrue("Target JDK matrix must not be empty", homes.isNotEmpty())
        for (home in homes) {
            try { verifyRuntime(Path.of(home)) }
            catch (failure: Throwable) { throw AssertionError("Packaged agent regression failed on $home", failure) }
            println("PACKAGED_AGENT_PASS $home")
        }
    }

    /** 每个目标独立验证，避免新版 JDK 解析旧字节码冒充目标版本支持。 */
    private fun verifyRuntime(javaHome: Path) {
        AgentProcess(javaHome).use { first ->
            val target = first.target()
            assertEquals(true, (first.capabilities["capabilities"] as Map<*, *>)["invocation.targetBinding"])
            val firstResult = first.invoke(target, "increment")
            assertTrue(firstResult.throwable, firstResult.isSuccess)
            assertEquals("1", firstResult.printResult)
            val failed = first.invoke(target, "fail")
            assertFalse(failed.isSuccess)
            assertTrue(failed.throwable.contains("fixture failure"))

            val slow = first.request(target, "slowIncrement")
            assertThrows(SocketTimeoutException::class.java) { first.exchange(RunTargetMethodRequestPacket(slow), 50) }
            first.await("slow invocation must finish") {
                first.post("/runtime/invocation", mapOf("invocationId" to slow.identity)).second["state"] == "RESPONSE_RECORDED"
            }
            val recovered = first.exchange(RecoverRunTargetMethodResponseRequestPacket().apply { identity = slow.identity }) as RunTargetMethodResponsePacket
            assertTrue(recovered.throwable, recovered.isSuccess)
            assertEquals(slow.identity, recovered.identity)
            assertEquals("2", recovered.printResult)
            assertEquals("2", first.invoke(target, "currentCount").printResult)

            val operationId = "op_${System.currentTimeMillis()}_${UUID.randomUUID()}"
            val submission = mapOf("action" to "SUBMIT", "kind" to "GROOVY", "agentInstanceId" to first.id,
                "operationId" to operationId, "classLoaderIdentity" to target.identity,
                "script" to "return ${TARGET_CLASS}.increment()")
            assertEquals(202, first.post("/operations", submission).first)
            var groovy: Map<*, *> = emptyMap<Any, Any>()
            first.await("Groovy operation must complete") {
                groovy = first.operation(operationId)
                groovy["state"] !in listOf("QUEUED", "RUNNING")
            }
            assertEquals(groovy.toString(), "SUCCEEDED", groovy["state"])
            assertEquals(202, first.post("/operations", submission).first)
            assertEquals("3", first.invoke(target, "currentCount").printResult)

            val watch = first.post("/runtime/watch", mapOf("action" to "START", "agentInstanceId" to first.id,
                "classLoaderIdentity" to target.identity, "className" to TARGET_CLASS,
                "methodName" to "increment", "descriptor" to "()I", "maxCalls" to 3, "durationMillis" to 10000))
            assertEquals(watch.second.toString(), 200, watch.first)
            val watchId = watch.second["watchId"]
            val observed = first.invoke(target, "increment")
            assertEquals("4", observed.printResult)
            val read = first.post("/runtime/watch", mapOf("action" to "READ", "agentInstanceId" to first.id, "watchId" to watchId)).second
            val events = read["events"] as List<*>
            assertEquals(1, events.size)
            assertEquals(observed.identity, (events.single() as Map<*, *>)["invocationId"])
            assertEquals("RELEASED", first.post("/runtime/watch", mapOf("action" to "RELEASE", "agentInstanceId" to first.id, "watchId" to watchId)).second["state"])
            assertEquals("5", first.invoke(target, "increment").printResult)
            assertTrue((first.post("/runtime/watch", mapOf("action" to "LIST", "agentInstanceId" to first.id)).second["watches"] as List<*>).isEmpty())

            // 编译检查不改变业务；显式部署后通过真实 TCP 调用确认方法体已替换。
            val deploymentClass = DEPLOYMENT_CLASS
            fun deployedValue() = (first.exchange(RunTargetMethodRequestPacket(first.request(target, "value").apply {
                targetClassName = deploymentClass
            })) as RunTargetMethodResponsePacket).printResult
            assertEquals("10", deployedValue())
            val compileRequest = mapOf("kind" to "COMPILE", "classLoaderIdentity" to target.identity,
                "files" to mapOf(deploymentClass to "package $FIXTURE_PACKAGE; public final class AgentDeploymentTarget { public final int value() { return 20; } }"))
            assertEquals("SUCCEEDED", first.submit(compileRequest + ("deploy" to false))["state"])
            assertEquals("10", deployedValue())
            val deployed = first.submit(compileRequest + ("deploy" to true))
            assertEquals(deployed.toString(), "SUCCEEDED", deployed["state"])
            assertEquals("20", deployedValue())
            val badLoader = first.submit(compileRequest + mapOf("deploy" to true, "classLoaderIdentity" to "missing-loader"))
            assertEquals("FAILED", badLoader["state"])
            assertEquals("20", deployedValue())

            // 对象只释放已返回的根句柄，第二次释放应表明缓存已不存在。
            val objectResult = first.submit(mapOf("kind" to "GROOVY", "classLoaderIdentity" to target.identity,
                "script" to "return [answer: 42]"))
            assertEquals(objectResult.toString(), "SUCCEEDED", objectResult["state"])
            val offset = (objectResult["result"] as Map<*, *>)["offsetPath"] as String
            fun released() = (first.post("/result/release", mapOf("offsetPaths" to listOf(offset))).second["results"] as List<*>).single() as Map<*, *>
            assertEquals(true, released()["removed"])
            assertEquals(false, released()["removed"])

            AgentProcess(javaHome).use { replacement ->
                assertNotEquals(first.id, replacement.id)
                val other = replacement.target()
                val stale = replacement.request(other, "increment").apply { expectedAgentInstanceId = first.id }
                val rejected = replacement.exchange(RunTargetMethodRequestPacket(stale)) as RunTargetMethodResponsePacket
                assertFalse(rejected.isSuccess)
                assertTrue(rejected.throwable.contains("TARGET_INSTANCE_CHANGED"))
                assertEquals("0", replacement.invoke(other, "currentCount").printResult)
                assertEquals(409, replacement.post("/operations", mapOf("action" to "GET", "agentInstanceId" to first.id, "operationId" to operationId)).first)
                assertEquals("5", first.invoke(target, "currentCount").printResult)
            }
        }
    }

    /** 只管理本测试创建的子进程和临时 HOME；失败保留输出于断言。 */
    private class AgentProcess(private val javaHome: Path) : AutoCloseable {
        private val directory = Files.createTempDirectory("debug-tools-agent-regression-")
        private val log = directory.resolve("agent.log")
        private val tcpPort = availablePort()
        private var httpPort = 0
        private val process: Process
        var capabilities: Map<*, *> = emptyMap<Any, Any>()
        val id: String get() = capabilities["agentInstanceId"] as String
        init {
            // 与插件加载入口共用版本路径，避免发版后仍测试旧版 agent。
            val agent = Path.of("src/main/resources" + IdeaPluginProjectConstants.AGENT_JAR_PATH).toAbsolutePath()
            assertTrue("Packaged agent is missing: $agent", Files.isRegularFile(agent))
            // Java 样例只在临时目录生成，使用该 JDK 编译产生对应版本字节码。
            val classes = directory.resolve("classes")
            Files.createDirectories(classes)
            val source = directory.resolve("AgentRegressionTarget.java")
            val deployment = directory.resolve("AgentDeploymentTarget.java")
            Files.writeString(source, """
                package $FIXTURE_PACKAGE;
                public final class AgentRegressionTarget {
                    private static final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
                    public static void main(String[] args) throws Exception { new AgentDeploymentTarget().value(); System.out.println("REGRESSION_READY"); System.in.read(); }
                    public static int increment() { return calls.incrementAndGet(); }
                    public static int currentCount() { return calls.get(); }
                    public static int slowIncrement() throws Exception { int value = calls.incrementAndGet(); Thread.sleep(400); return value; }
                    public static int fail() { throw new IllegalStateException("fixture failure"); }
                }
            """.trimIndent())
            Files.writeString(deployment, "package $FIXTURE_PACKAGE; public final class AgentDeploymentTarget { public final int value() { return 10; } }")
            val compiler = ProcessBuilder(javaHome.resolve("bin/javac").toString(), "-d", classes.toString(), source.toString(), deployment.toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start()
            try {
                assertTrue("Fixture compiler timed out: $javaHome", compiler.waitFor(30, TimeUnit.SECONDS))
                assertEquals(Files.readString(log), 0, compiler.exitValue())
            } catch (failure: Throwable) {
                compiler.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
                deleteDirectory()
                throw failure
            }
            val release = Files.readString(javaHome.resolve("release"))
            val java8 = release.contains("JAVA_VERSION=\"1.8.")
            val command = mutableListOf(javaHome.resolve("bin/java").toString(), "-Duser.home=$directory")
            if (!java8) command.add("--add-opens=java.base/java.lang=ALL-UNNAMED")
            command.addAll(listOf(
                "-javaagent:$agent=server=true,tcpPort=$tcpPort,httpPort=$httpPort,applicationName=McpRegression,autoAttach=false,hotswap=false,autoHotswap=false",
                "-cp", "$classes${java.io.File.pathSeparator}$agent", TARGET_CLASS))
            process = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start()
            try {
                // HTTP 让操作系统直接分配端口；先读就绪日志再请求，避免探活连接抢占候选端口。
                await("fixture startup", 30000) {
                    if (!process.isAlive) throw AssertionError("Agent exited: ${Files.readString(log)}")
                    val output = Files.readString(log)
                    val bound = Regex("start http server trans and bind port in (\\d+)").find(output)
                    if (bound != null) httpPort = bound.groupValues[1].toInt()
                    output.contains("REGRESSION_READY") && httpPort > 0
                }
                await("agent capabilities") {
                    post("/capabilities", emptyMap<String, Any>()).also { if (it.first == 200) capabilities = it.second }.first == 200
                }
            } catch (error: Throwable) { close(); throw error }
        }
        fun target(): AllClassLoaderRes.Item {
            val items = post("/allClassLoader", emptyMap<String, Any>()).second["itemList"] as List<*>
            val match = items.map { it as Map<*, *> }.single { (it["name"] as String).contains("AppClassLoader") }
            return AllClassLoaderRes.Item(match["name"] as String, match["identity"] as String)
        }
        fun request(loader: AllClassLoaderRes.Item, method: String) = RunDTO().apply {
            identity = UUID.randomUUID().toString(); expectedAgentInstanceId = id; classLoader = loader
            targetClassName = TARGET_CLASS; targetMethodName = method
            targetMethodParameterTypes = emptyList(); targetMethodContent = emptyMap()
        }
        fun invoke(loader: AllClassLoaderRes.Item, method: String) = exchange(RunTargetMethodRequestPacket(request(loader, method))) as RunTargetMethodResponsePacket
        /** 操作结果有界查询，不重复提交业务。 */
        fun submit(payload: Map<String, Any?>): Map<*, *> {
            val operationId = "op_${System.currentTimeMillis()}_${UUID.randomUUID()}"
            val submitted = post("/operations", payload + mapOf("action" to "SUBMIT", "agentInstanceId" to id, "operationId" to operationId))
            assertEquals(submitted.second.toString(), 202, submitted.first)
            var result: Map<*, *> = emptyMap<Any, Any>()
            await("operation must finish") {
                result = operation(operationId)
                result["state"] !in listOf("QUEUED", "RUNNING")
            }
            return result
        }
        fun operation(operationId: String) = post("/operations", mapOf("action" to "GET", "agentInstanceId" to id, "operationId" to operationId)).second
        fun exchange(packet: Packet, timeout: Int = 5000): Packet {
            Socket("127.0.0.1", tcpPort).use { socket ->
                socket.soTimeout = timeout
                val buffer = Unpooled.buffer()
                try { PacketCodecNetty.INSTANCE.encode(buffer, packet); val bytes = ByteArray(buffer.readableBytes()); buffer.readBytes(bytes); socket.getOutputStream().write(bytes) }
                finally { buffer.release() }
                val input = DataInputStream(socket.getInputStream())
                val header = ByteArray(12); input.readFully(header)
                val length = ByteBuffer.wrap(header).getInt(8)
                require(length in 0..1048576) { "Invalid packet size $length" }
                val body = ByteArray(length); input.readFully(body)
                val response = Unpooled.wrappedBuffer(header + body)
                return try { PacketCodecNetty.INSTANCE.decode(response) } finally { response.release() }
            }
        }
        fun post(path: String, payload: Map<String, Any?>): Pair<Int, Map<*, *>> {
            val connection = URI("http://127.0.0.1:$httpPort$path").toURL().openConnection() as HttpURLConnection
            connection.requestMethod = "POST"; connection.doOutput = true; connection.connectTimeout = 1000; connection.readTimeout = 5000
            connection.setRequestProperty("Content-Type", "application/json")
            try {
                connection.outputStream.use { it.write(DebugToolsJsonUtils.toJsonStr(payload).toByteArray()) }
                val status = connection.responseCode
                val text = (if(status < 400) connection.inputStream else connection.errorStream).bufferedReader().use { it.readText() }
                return status to DebugToolsJsonUtils.toBean(text, Map::class.java)
            } finally { connection.disconnect() }
        }
        fun await(message: String, timeout: Long = 10000, condition: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout)
            while (System.nanoTime() < deadline) { if (condition()) return; Thread.sleep(50) }
            fail("$message timed out\n${Files.readString(log)}")
        }
        override fun close() {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) { process.destroyForcibly(); process.waitFor(5, TimeUnit.SECONDS) }
            deleteDirectory()
        }
        private fun deleteDirectory() {
            Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
        companion object { private fun availablePort() = ServerSocket(0).use { it.localPort } }
    }
    companion object {
        private const val FIXTURE_PACKAGE = "io.github.future0923.debug.tools.regression"
        private const val TARGET_CLASS = "$FIXTURE_PACKAGE.AgentRegressionTarget"
        private const val DEPLOYMENT_CLASS = "$FIXTURE_PACKAGE.AgentDeploymentTarget"
    }
}
