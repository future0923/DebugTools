package io.github.future0923.debug.tools.idea.mcp.core

/**
 * DebugTools MCP 集成使用的运行时类名、扩展点和工具命名常量。
 *
 * 这些值必须保持字符串形式，避免旧 IDE 在加载 DebugTools 插件时静态解析
 * `com.intellij.mcpserver.*` API，导致 verifier 或运行时类加载失败。
 */
internal object DebugToolsMcpConstants {

    /**
     * IDEA MCP Server 内置插件 ID，用于运行时探测插件是否存在。
     */
    const val MCP_SERVER_PLUGIN_ID: String = "com.intellij.mcpServer"

    /**
     * MCP 工具提供者扩展点名称，用于动态注册 provider。
     */
    const val MCP_TOOLS_PROVIDER_EP: String = "com.intellij.mcpServer.mcpToolsProvider"

    /**
     * `McpToolsProvider` 的二进制类名，必须保持字符串形式避免旧 IDE 静态解析。
     */
    const val MCP_TOOLS_PROVIDER_CLASS: String = "com.intellij.mcpserver.McpToolsProvider"

    /**
     * `McpTool` 的二进制类名，用于创建单个工具代理。
     */
    const val MCP_TOOL_CLASS: String = "com.intellij.mcpserver.McpTool"

    /**
     * `McpToolDescriptor` 的二进制类名，用于创建工具元数据。
     */
    const val MCP_TOOL_DESCRIPTOR_CLASS: String = "com.intellij.mcpserver.McpToolDescriptor"

    /**
     * 新版 MCP category 类名；旧 IDE 没有该类时会回退旧 descriptor。
     */
    const val MCP_TOOL_CATEGORY_CLASS: String = "com.intellij.mcpserver.McpToolCategory"

    /**
     * `McpToolSchema` 的二进制类名，用于描述 MCP 输入参数。
     */
    const val MCP_TOOL_SCHEMA_CLASS: String = "com.intellij.mcpserver.McpToolSchema"

    /**
     * `McpToolCallResult` 的二进制类名，用于返回 MCP text/error 结果。
     */
    const val MCP_TOOL_CALL_RESULT_CLASS: String = "com.intellij.mcpserver.McpToolCallResult"

    /**
     * MCP call info Kotlin helper 类名，用于从 coroutine context 提取 Project。
     */
    const val MCP_CALL_INFO_CLASS: String = "com.intellij.mcpserver.McpCallInfoKt"

    /**
     * Exposed Tools 页面展示的 DebugTools 方法调用工具组短名。
     */
    const val DEBUG_TOOLS_MCP_TOOLSET_NAME: String = "DebugToolsMethodInvocationToolset"

    /**
     * DebugTools 方法调用工具组的稳定全限定名，新版 MCP 用它分组和定位工具。
     */
    const val DEBUG_TOOLS_MCP_TOOLSET_FQN: String =
        "io.github.future0923.debug.tools.idea.mcp.DebugToolsMethodInvocationToolset"

    /**
     * Exposed Tools 页面展示的 DebugTools 热部署运行配置工具组短名。
     */
    const val DEBUG_TOOLS_HOTSWAP_TOOLSET_NAME: String = "DebugToolsHotswapToolset"

    /**
     * DebugTools 热部署运行配置工具组的稳定全限定名。
     */
    const val DEBUG_TOOLS_HOTSWAP_TOOLSET_FQN: String =
        "io.github.future0923.debug.tools.idea.mcp.DebugToolsHotswapToolset"

    /**
     * 当前暴露给 MCP client 的 Java 方法调用工具名。
     */
    const val INVOKE_JAVA_METHOD_TOOL_NAME: String = "invoke_java_method"

    /**
     * 暴露给 MCP client 的可附着 JVM 列表工具名。
     */
    const val LIST_ATTACHABLE_JVMS_TOOL_NAME: String = "list_attachable_jvms"

    /**
     * 暴露给 MCP client 的当前 DebugTools 连接列表工具名。
     */
    const val LIST_DEBUG_TOOLS_CONNECTIONS_TOOL_NAME: String = "list_debug_tools_connections"

    /**
     * 暴露给 MCP client 的本地 JVM attach 工具名。
     */
    const val ATTACH_LOCAL_JVM_TOOL_NAME: String = "attach_local_jvm"

    /**
     * 暴露给 MCP client 的方法参数模板生成工具名。
     */
    const val GENERATE_METHOD_ARGS_TEMPLATE_TOOL_NAME: String = "generate_method_args_template"

    /**
     * 暴露给 MCP client 的 DebugTools 运行配置列表工具名。
     */
    const val LIST_DEBUG_TOOLS_RUN_CONFIGURATIONS_TOOL_NAME: String = "list_debug_tools_run_configurations"

    /**
     * 暴露给 MCP client 的 DebugTools 热部署启动运行配置工具名。
     */
    const val EXECUTE_DEBUG_TOOLS_RUN_CONFIGURATION_TOOL_NAME: String = "execute_debug_tools_run_configuration"

    /**
     * 暴露给 MCP client 的 IDEA 原生编译并热重载变更文件工具名。
     */
    const val COMPILE_AND_RELOAD_MODIFIED_FILES_TOOL_NAME: String = "compile_and_reload_modified_files"

    const val GET_DEBUG_TOOLS_STATUS_TOOL_NAME: String = "get_debug_tools_status"
    const val SEARCH_HTTP_URL_TOOL_NAME: String = "search_http_url"
    const val READ_TARGET_APPLICATION_LOGS_TOOL_NAME: String = "read_target_application_logs"
    const val GET_LAST_SQL_STATEMENTS_TOOL_NAME: String = "get_last_sql_statements"
    const val RUN_AND_INVOKE_TOOL_NAME: String = "run_and_invoke"
    const val GET_HOTSWAP_OPERATION_TOOL_NAME: String = "get_hotswap_operation"
    const val LIST_METHOD_AROUND_SCRIPTS_TOOL_NAME: String = "list_method_around_scripts"
    const val GET_METHOD_AROUND_SCRIPT_TOOL_NAME: String = "get_method_around_script"
    const val GET_SPRING_CONFIG_TOOL_NAME: String = "get_spring_config"
    const val WAIT_FOR_APPLICATION_READY_TOOL_NAME: String = "wait_for_application_ready"
    const val FIND_CLASS_LOADERS_TOOL_NAME: String = "find_class_loaders"
    const val GET_METHOD_TRACE_TOOL_NAME: String = "get_method_trace"
    const val INSPECT_RUN_RESULT_TOOL_NAME: String = "inspect_run_result"
    const val GET_INVOCATION_RESULT_TOOL_NAME: String = "get_invocation_result"
}
