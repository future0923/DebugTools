package io.github.future0923.debug.tools.idea.debugger

import java.lang.reflect.Proxy
import java.util.Base64

/** 独立目标 JVM，通过发行 agent 的真实请求处理器执行，避免仅测试 GroovyShell 的模拟路径。 */
object GroovyDebugAgentTarget {
    @JvmStatic
    fun main(args: Array<String>) {
        val loader = javaClass.classLoader
        val bootstrap = Class.forName("io.github.future0923.debug.tools.server.DebugToolsBootstrap")
        val config = bootstrap.getField("serverConfig").get(null)
        config.javaClass.getMethod("setApplicationName", String::class.java).invoke(config, "GroovyDebugTest")
        val loaderHandler = Class.forName("io.github.future0923.debug.tools.server.http.handler.AllClassLoaderHttpHandler")
        val mapField = loaderHandler.getDeclaredField("classLoaderMap").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (mapField.get(null) as MutableMap<String, ClassLoader>)["test"] = loader
        val runtimeClass = Class.forName("io.github.future0923.debug.tools.server.http.handler.GroovyDebugHttpHandler")
        val runtimeId = runtimeClass.getField("RUNTIME_ID").get(null)
        val packetClass = Class.forName("io.github.future0923.debug.tools.common.protocal.packet.request.RunGroovyScriptRequestPacket")
        val handlerClass = Class.forName("io.github.future0923.debug.tools.server.netty.handler.RunGroovyScriptRequestHandler")
        val handler = handlerClass.getField("INSTANCE").get(null)
        val handle = handlerClass.methods.first { it.name == "handle" && it.parameterTypes[1] == packetClass }
        val contextClass = handle.parameterTypes[0]
        val context = Proxy.newProxyInstance(loader, arrayOf(contextClass)) { _, method, values ->
            if (method.name == "writeAndFlush") {
                val response = values[0]
                val success = response.javaClass.getMethod("isSuccess").invoke(response)
                check(success == true) { response.toString() }
                println("RESULT:" + response.javaClass.getMethod("getPrintResult").invoke(response))
            }
            null
        }
        for (line in System.`in`.bufferedReader().lineSequence()) {
            if (line == "quit") break
            val parts = line.split('|')
            val packet = packetClass.getDeclaredConstructor().newInstance()
            fun set(name: String, value: Any?) = packetClass.getMethod(name, String::class.java).invoke(packet, value)
            set("setScript", String(Base64.getDecoder().decode(parts[1]), Charsets.UTF_8))
            set("setIdentity", "test")
            set("setConnectionId", "test")
            if (parts[0] != "run") {
                set("setDebugSourceName", parts[0])
                set("setDebugRuntimeId", runtimeId)
            }
            val before = Thread.currentThread().contextClassLoader
            handle.invoke(handler, context, packet)
            check(Thread.currentThread().contextClassLoader === before)
        }
    }
}
