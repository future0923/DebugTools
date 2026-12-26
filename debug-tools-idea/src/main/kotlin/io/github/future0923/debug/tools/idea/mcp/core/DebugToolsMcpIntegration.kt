package io.github.future0923.debug.tools.idea.mcp.core

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.extensions.ExtensionPointName
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.MCP_SERVER_PLUGIN_ID
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.MCP_TOOLS_PROVIDER_CLASS
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.MCP_TOOLS_PROVIDER_EP
import io.github.future0923.debug.tools.idea.utils.DebugToolsPluginCompat
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 运行时接入 IDEA MCP Server。
 *
 * 这里刻意不在 plugin.xml 声明 MCP 依赖，也不静态导入 MCP Server API：
 * 旧 IDE 没有 MCP Server 插件，静态依赖或字节码直接引用都会让 verifier 报兼容性问题。
 */
object DebugToolsMcpIntegration {

    /**
     * MCP 集成日志实例，仅用于动态注册或反射失败时记录 warning。
     */
    private val log = Logger.getInstance(DebugToolsMcpIntegration::class.java)

    /**
     * 进程级注册保护，避免多个项目启动时重复注册同一个 application-level 扩展。
     */
    private val registered = AtomicBoolean(false)

    /**
     * 在项目启动后尝试注册 DebugTools MCP 工具。
     *
     * 这个入口只做运行时探测：当前 IDE 没有 MCP Server 插件、插件未启用、
     * 或者已经注册过时都会直接返回。真正的 MCP 类型通过 MCP Server 插件
     * classloader 反射加载，保证旧 IDE 在加载 DebugTools 主插件时不会解析
     * 不存在的 MCP API。
     */
    fun registerProjectTools() {
        val descriptor = DebugToolsPluginCompat.pluginDescriptor(MCP_SERVER_PLUGIN_ID) ?: return
        if (!DebugToolsPluginCompat.isEnabled(descriptor)) {
            return
        }
        if (!registered.compareAndSet(false, true)) {
            return
        }

        runCatching {
            val classLoader = descriptor.pluginClassLoader ?: return
            val providerClass = classLoader.loadClass(MCP_TOOLS_PROVIDER_CLASS)
            val provider = Proxy.newProxyInstance(
                classLoader,
                arrayOf(providerClass),
                DebugToolsMcpProviderInvocationHandler(classLoader)
            )
            @Suppress("UNCHECKED_CAST")
            val extensionPoint = ExtensionPointName<Any>(MCP_TOOLS_PROVIDER_EP).point
            extensionPoint.registerExtension(provider, ApplicationManager.getApplication() as Disposable)
        }.onFailure { throwable ->
            registered.set(false)
            log.warn("Failed to register DebugTools MCP tools", throwable)
        }
    }
}
