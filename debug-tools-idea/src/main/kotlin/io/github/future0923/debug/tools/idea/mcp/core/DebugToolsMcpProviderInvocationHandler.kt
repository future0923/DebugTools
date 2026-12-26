package io.github.future0923.debug.tools.idea.mcp.core

import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method

/**
 * `McpToolsProvider` 的动态代理处理器。
 *
 * 这个类只保存 MCP Server 插件 classloader，并在平台真正请求工具列表时
 * 创建 DebugTools 工具代理。使用 InvocationHandler 可以避免当前插件类
 * 直接实现 MCP Server 接口，从而保持旧 IDE 的二进制兼容。
 */
internal class DebugToolsMcpProviderInvocationHandler(
    /**
     * 延迟生成工具列表；工厂可独立验证同步和挂起接口是否共享相同结果。
     */
    private val toolsFactory: () -> List<Any>,
) : InvocationHandler {

    /** 使用宿主 MCP classloader 创建真实工具，避免静态链接新版平台 API。 */
    constructor(classLoader: ClassLoader) : this({ createTools(classLoader) })

    /**
     * 暴露给 MCP Server 的工具代理，延迟到第一次 `getTools` 时创建。
     */
    private val tools by lazy(toolsFactory)

    private companion object {
        /** 统一生成原有及扩展工具，所有 provider 入口复用同一列表。 */
        fun createTools(classLoader: ClassLoader): List<Any> = listOf(
            DebugToolsMcpToolProxyFactory.createInvokeJavaMethodTool(classLoader),
            DebugToolsMcpToolProxyFactory.createGenerateMethodArgsTemplateTool(classLoader),
            DebugToolsMcpToolProxyFactory.createListDebugToolsConnectionsTool(classLoader),
            DebugToolsMcpToolProxyFactory.createListAttachableJvmsTool(classLoader),
            DebugToolsMcpToolProxyFactory.createAttachLocalJvmTool(classLoader),
            DebugToolsMcpToolProxyFactory.createListDebugToolsRunConfigurationsTool(classLoader),
            DebugToolsMcpToolProxyFactory.createExecuteDebugToolsRunConfigurationTool(classLoader),
            DebugToolsMcpToolProxyFactory.createCompileAndReloadModifiedFilesTool(classLoader),
            DebugToolsMcpToolProxyFactory.createGetDebugToolsStatusTool(classLoader),
            DebugToolsMcpToolProxyFactory.createSearchHttpUrlTool(classLoader),
            DebugToolsMcpToolProxyFactory.createReadTargetApplicationLogsTool(classLoader),
            DebugToolsMcpToolProxyFactory.createGetLastSqlStatementsTool(classLoader),
            DebugToolsMcpToolProxyFactory.createGetHotswapOperationTool(classLoader),
            DebugToolsMcpToolProxyFactory.createRunAndInvokeTool(classLoader),
            DebugToolsMcpToolProxyFactory.createListMethodAroundScriptsTool(classLoader),
            DebugToolsMcpToolProxyFactory.createGetMethodAroundScriptTool(classLoader),
        ) + ExtendedMcpTools.definitions.map { DebugToolsMcpToolProxyFactory.createDefinedTool(classLoader, it) }
    }

    /**
     * 响应 `McpToolsProvider` 接口方法。
     *
     * MCP Server 打开 Exposed Tools 或处理 MCP 请求时会调用 `getTools`。
     * 这里使用 JDK 动态代理，不能直接实现 `McpToolsProvider`，否则旧 IDE
     * verifier 会看到 `com.intellij.mcpserver` 的字节码引用。
     */
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
        return when (method.name) {
            // suspend 方法允许直接返回结果；不能返回 null 或同时 resume continuation。
            "getTools", "getToolsAsync" -> tools
            "toString" -> "DebugToolsMcpToolsProvider"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
        }
    }
}
