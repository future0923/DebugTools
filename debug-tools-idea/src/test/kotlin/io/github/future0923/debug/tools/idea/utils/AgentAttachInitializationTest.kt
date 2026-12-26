package io.github.future0923.debug.tools.idea.utils

import com.sun.tools.attach.AgentLoadException
import com.sun.tools.attach.VirtualMachine
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** 用独立 JVM 验证真实 agent 首次附着、预加载后附着及编译环境重试。 */
class AgentAttachInitializationTest {
    @Test(timeout = 180000)
    fun `cold attach and premain share compiler initialization while log level stays configurable`() {
        val homes = System.getProperty("debugTools.test.javaHomes", System.getProperty("debugTools.test.javaHome"))
            .split(java.io.File.pathSeparator).filter(String::isNotBlank).distinct()
        for (home in homes) {
            for (preload in listOf(false, true)) {
                Target(Path.of(home), preload).use { target ->
                    target.command("STATUS", "STATE:$preload:INFO")
                    target.attach("DEBUG")
                    target.command("STATUS", "STATE:true:DEBUG")
                    target.command("COMPILER", "COMPILER:true")
                    target.attach("ERROR")
                    target.command("STATUS", "STATE:true:ERROR")
                    target.attach(null)
                    target.command("STATUS", "STATE:true:ERROR")
                    // 成功后即使再次并发请求初始化，也应保持同一个编译器环境。
                    target.command("CONCURRENT", "CONCURRENT:true")
                    if (target.java8) {
                        assertEquals(target.output(), 1, Regex("Loaded tools.jar file in").findAll(target.output()).count())
                    }
                }
            }
            if (Files.readString(Path.of(home, "release")).contains("JAVA_VERSION=\"1.8.")) {
                Target(Path.of(home), false).use { target ->
                    // 不先访问 ToolProvider，保证测试覆盖 tools.jar 尚未加载的真实场景。
                    target.command("FAIL_LOAD", "STATE:false:INFO")
                    target.command("CONCURRENT", "CONCURRENT:true")
                    target.command("COMPILER", "COMPILER:true")
                    assertEquals(target.output(), 1, Regex("Loaded tools.jar file in").findAll(target.output()).count())
                }
            }
            println("ATTACH_INITIALIZATION_PASS $home")
        }
    }

    /** 只连接本测试创建的 JVM，输出写入临时文件避免管道阻塞。 */
    private class Target(javaHome: Path, preload: Boolean) : AutoCloseable {
        private val directory = Files.createTempDirectory("debug-tools-attach-init-")
        private val log = directory.resolve("target.log")
        private val agent = Files.list(Path.of("src/main/resources/lib")).use { paths ->
            paths.filter { it.fileName.toString().matches(Regex("debug-tools-agent-.*\\.jar")) }
                .findFirst().orElseThrow().toAbsolutePath()
        }
        val java8 = Files.readString(javaHome.resolve("release")).contains("JAVA_VERSION=\"1.8.")
        private val tcpPort = ServerSocket(0).use { it.localPort }
        private val httpPort = ServerSocket(0).use { it.localPort }
        private val process: Process

        init {
            val source = directory.resolve("AttachInitializationTarget.java")
            Files.writeString(source, SOURCE)
            val compilerHome = Path.of(System.getProperty("debugTools.test.javaHome", System.getProperty("java.home")))
            val compiler = ProcessBuilder(compilerHome.resolve("bin/javac").toString(), "--release", "8", source.toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start()
            try {
                assertTrue("Fixture compilation timed out", compiler.waitFor(30, TimeUnit.SECONDS))
                assertEquals(output(), 0, compiler.exitValue())
            } catch (failure: Throwable) {
                compiler.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
                deleteDirectory()
                throw failure
            }
            val command = mutableListOf(javaHome.resolve("bin/java").toString(), "-Duser.home=$directory")
            // 普通运行不再预加版本相关参数，验证后续真实附加仍然可用。
            if (preload) command.add("-javaagent:$agent=server=false,hotswap=false,autoHotswap=false,logLevel=INFO")
            command.addAll(listOf("-cp", "$directory${java.io.File.pathSeparator}$agent", "AttachInitializationTarget"))
            process = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start()
            try { awaitLine("READY") } catch (failure: Throwable) { close(); throw failure }
        }

        fun output(): String = Files.readString(log)

        fun command(command: String, expected: String) {
            val count = output().lineSequence().count { it == expected }
            process.outputStream.write("$command\n".toByteArray())
            process.outputStream.flush()
            awaitLine(expected, count + 1)
        }

        fun attach(level: String?) {
            val vm = VirtualMachine.attach(process.pid().toString())
            try {
                val args = "applicationName=AttachInitialization,tcpPort=$tcpPort,httpPort=$httpPort" +
                    (level?.let { ",logLevel=$it" } ?: "")
                try { vm.loadAgent(agent.toString(), args) }
                catch (error: AgentLoadException) {
                    // 新版 Attach API 调用 JDK 8 时可能把成功返回值 0 当作加载异常。
                    if (!java8 || error.message !in listOf("0", "Failed to load agent library: 0")) throw error
                } catch (error: IOException) {
                    if (!java8 || error.message?.contains("Non-numeric value found") != true) throw error
                }
            } finally { vm.detach() }
        }

        private fun awaitLine(expected: String, count: Int = 1) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            while (System.nanoTime() < deadline) {
                assertTrue(output(), process.isAlive)
                if (output().lineSequence().count { it == expected } >= count) return
                Thread.sleep(25)
            }
            fail("Missing $expected ($count)\n${output()}")
        }

        override fun close() {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
            deleteDirectory()
        }

        private fun deleteDirectory() {
            Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }

    companion object {
        // 测试目标用 Java 8 源码动态编译，仓库中测试仍统一维护在 Kotlin 下。
        private val SOURCE = """
            import java.io.*;
            import java.lang.reflect.*;
            public class AttachInitializationTarget {
                private static Class<?> agent() throws Exception {
                    return Class.forName("io.github.future0923.debug.tools.attach.DebugToolsAttach");
                }
                private static boolean loaded() throws Exception {
                    Field flag = agent().getDeclaredField("toolsJarLoaded");
                    flag.setAccessible(true);
                    return flag.getBoolean(null);
                }
                private static void status() throws Exception {
                    Field level = Class.forName("io.github.future0923.debug.tools.base.logging.Logger").getDeclaredField("rootLevel");
                    level.setAccessible(true);
                    System.out.println("STATE:" + loaded() + ":" + level.get(null));
                }
                private static void load(String home) throws Exception {
                    Method method = agent().getDeclaredMethod("loadToolsJar", String.class);
                    method.setAccessible(true);
                    method.invoke(null, home);
                }
                public static void main(String[] args) throws Exception {
                    System.out.println("READY");
                    BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
                    String command;
                    while ((command = reader.readLine()) != null) {
                        if (command.equals("STATUS")) status();
                        else if (command.equals("FAIL_LOAD")) { load("/debug-tools-test-missing-jdk/home"); status(); }
                        else if (command.equals("CONCURRENT")) {
                            java.util.List<Throwable> errors = java.util.Collections.synchronizedList(new java.util.ArrayList<Throwable>());
                            Thread[] threads = new Thread[8];
                            for (int i = 0; i < threads.length; i++) {
                                threads[i] = new Thread(() -> {
                                    try { load(System.getProperty("java.home")); } catch (Throwable e) { errors.add(e); }
                                });
                                threads[i].start();
                            }
                            for (Thread thread : threads) thread.join();
                            System.out.println("CONCURRENT:" + (loaded() && errors.isEmpty()));
                        } else if (command.equals("COMPILER")) {
                            Class.forName("com.sun.tools.javac.processing.JavacProcessingEnvironment");
                            System.out.println("COMPILER:true");
                        }
                    }
                }
            }
        """.trimIndent()
    }
}
