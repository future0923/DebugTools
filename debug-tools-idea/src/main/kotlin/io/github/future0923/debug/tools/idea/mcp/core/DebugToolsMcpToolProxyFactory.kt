package io.github.future0923.debug.tools.idea.mcp.core

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.INVOKE_JAVA_METHOD_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.ATTACH_LOCAL_JVM_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.COMPILE_AND_RELOAD_MODIFIED_FILES_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.EXECUTE_DEBUG_TOOLS_RUN_CONFIGURATION_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.GENERATE_METHOD_ARGS_TEMPLATE_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.LIST_ATTACHABLE_JVMS_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.LIST_DEBUG_TOOLS_CONNECTIONS_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.LIST_DEBUG_TOOLS_RUN_CONFIGURATIONS_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.GET_DEBUG_TOOLS_STATUS_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.SEARCH_HTTP_URL_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.LIST_METHOD_AROUND_SCRIPTS_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.GET_METHOD_AROUND_SCRIPT_TOOL_NAME
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.MCP_TOOL_CLASS
import io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm.AttachLocalMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm.AttachLocalMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.CompileAndReloadModifiedFilesMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.CompileAndReloadModifiedFilesMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration.ExecuteDebugToolsRunConfigurationMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration.ExecuteDebugToolsRunConfigurationMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate.GenerateMethodArgsTemplateMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate.GenerateMethodArgsTemplateMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.InvokeJavaMethodSchema
import io.github.future0923.debug.tools.idea.mcp.tools.listattachablejvms.ListAttachableJvmsSchema
import io.github.future0923.debug.tools.idea.mcp.tools.listattachablejvms.ListAttachableJvmsToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsconnections.ListDebugToolsConnectionsMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsconnections.ListDebugToolsConnectionsMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations.ListDebugToolsRunConfigurationsMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations.ListDebugToolsRunConfigurationsMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.getdebugtoolsstatus.GetDebugToolsStatusMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.getdebugtoolsstatus.GetDebugToolsStatusMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.searchhttpurl.SearchHttpUrlMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.searchhttpurl.SearchHttpUrlMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.readtargetapplicationlogs.ReadTargetApplicationLogsMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.readtargetapplicationlogs.ReadTargetApplicationLogsMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.getlastsqlstatements.GetLastSqlStatementsMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.getlastsqlstatements.GetLastSqlStatementsMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.gethotswapoperation.GetHotswapOperationMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.gethotswapoperation.GetHotswapOperationMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.runandinvoke.RunAndInvokeMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.runandinvoke.RunAndInvokeMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.listmethodaroundscripts.ListMethodAroundScriptsMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.listmethodaroundscripts.ListMethodAroundScriptsMcpToolInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.tools.getmethodaroundscript.GetMethodAroundScriptMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.getmethodaroundscript.GetMethodAroundScriptMcpToolInvocationHandler
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

/**
 * 负责创建 DebugTools 暴露给 MCP Server 的工具代理对象。
 *
 * 返回值保持为 `Any`，代理接口通过 MCP Server 插件 classloader 动态加载，避免
 * DebugTools 主插件在旧 IDE 上直接链接不存在的 MCP Server API。
 */
internal object DebugToolsMcpToolProxyFactory {

    /** 复用既有反射 descriptor 和 provider，保持旧 IDE 单插件兼容。 */
    fun createDefinedTool(classLoader: ClassLoader, definition: DebugToolsMcpToolDefinition): Any {
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(classLoader, definition.name, definition.description,
            definition.properties, definition.required)
        return createTool(classLoader, classLoader.loadClass(MCP_TOOL_CLASS), DefinedMcpToolHandler(classLoader, descriptor, definition))
    }

    /**
     * 创建 `invoke_java_method` 的 `McpTool` 动态代理实例。
     *
     * descriptor 由 `DebugToolsMcpDescriptorFactory` 负责按新旧 MCP API 创建；
     * handler 由调用方传入，便于后续新增 MCP 工具时复用这个代理创建逻辑。
     */
    fun createInvokeJavaMethodTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader = classLoader,
            toolName = INVOKE_JAVA_METHOD_TOOL_NAME,
            description = "Invoke a Java method through DebugTools and wait for the target JVM result. If a DebugTools connection is already active, call this tool directly. If no active connection exists, call list_attachable_jvms, then attach_local_jvm, then call this tool. Pass projectPath when the MCP project context is ambiguous.",
            inputSchemaJson = InvokeJavaMethodSchema.INPUT_SCHEMA_JSON,
            requiredProperties = InvokeJavaMethodSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, DebugToolsMcpToolInvocationHandler(classLoader, descriptor))
    }

    /**
     * 创建 `generate_method_args_template` 的 `McpTool` 动态代理实例。
     *
     * 该工具复用 IDEA UI 的参数 JSON 生成逻辑，为 `invoke_java_method.argsJson`
     * 生成可直接填写 content 的模板。
     */
    fun createGenerateMethodArgsTemplateTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader = classLoader,
            toolName = GENERATE_METHOD_ARGS_TEMPLATE_TOOL_NAME,
            description = "Generate DebugTools method argument JSON template for invoke_java_method.argsJson from the target Java class and method. Use this before invoke_java_method when the target method has parameters or when parameter names/types are unclear. Pass projectPath when the MCP project context is ambiguous.",
            inputSchemaJson = GenerateMethodArgsTemplateMcpSchema.INPUT_SCHEMA_JSON,
            requiredProperties = GenerateMethodArgsTemplateMcpSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, GenerateMethodArgsTemplateMcpToolInvocationHandler(classLoader, descriptor))
    }

    /**
     * 创建 `list_debug_tools_connections` 的 `McpTool` 动态代理实例。
     *
     * 该工具只读取当前 ProjectState 中已经创建的 DebugTools 连接，不执行 attach。
     */
    fun createListDebugToolsConnectionsTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader = classLoader,
            toolName = LIST_DEBUG_TOOLS_CONNECTIONS_TOOL_NAME,
            description = "List current DebugTools connections for this project, including connection id, application, pid, host, ports, source, state, selected classLoader, headers, and SQL print mode. Pass projectPath when the MCP project context is ambiguous. Use returned host and httpPort for direct DebugTools HTTP ClassLoader checks when needed: GET /allClassLoader and POST /classLoader/hasClass. If exactly one loader can load the target class, pass that identity as invoke_java_method.classLoaderIdentity. If multiple loaders can load the target class, ask the user to choose instead of guessing.",
            inputSchemaJson = ListDebugToolsConnectionsMcpSchema.INPUT_SCHEMA_JSON,
            requiredProperties = ListDebugToolsConnectionsMcpSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, ListDebugToolsConnectionsMcpToolInvocationHandler(classLoader, descriptor))
    }

    /**
     * 创建 `list_attachable_jvms` 的 `McpTool` 动态代理实例。
     *
     * 该工具复用 attach UI 的 JVM 枚举逻辑，仅查询可附着进程，不执行 attach。
     */
    fun createListAttachableJvmsTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader = classLoader,
            toolName = LIST_ATTACHABLE_JVMS_TOOL_NAME,
            description = "Discover local JVM processes before attach_local_jvm. Use this only when no suitable DebugTools connection is already active or when the user asks which JVMs can be attached. Pass projectPath when the MCP project context is ambiguous.",
            inputSchemaJson = ListAttachableJvmsSchema.INPUT_SCHEMA_JSON,
            requiredProperties = ListAttachableJvmsSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, ListAttachableJvmsToolInvocationHandler(classLoader, descriptor))
    }

    /**
     * 创建 `attach_local_jvm` 的 `McpTool` 动态代理实例。
     *
     * 该工具等价于 Attach 弹窗中选中 JVM 后双击或点击确定。
     */
    fun createAttachLocalJvmTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader = classLoader,
            toolName = ATTACH_LOCAL_JVM_TOOL_NAME,
            description = "Attach DebugTools agent to a local JVM process when no suitable connection is active. Usually call list_attachable_jvms first, pass the selected pid, and set waitForConnectionMillis when you want the result to include connectionId, host, port, and httpPort after the connection becomes available. Pass projectPath when the MCP project context is ambiguous.",
            inputSchemaJson = AttachLocalMcpSchema.INPUT_SCHEMA_JSON,
            requiredProperties = AttachLocalMcpSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, AttachLocalMcpToolInvocationHandler(classLoader, descriptor))
    }

    /**
     * 创建 `list_debug_tools_run_configurations` 的 `McpTool` 动态代理实例。
     *
     * 该工具列出当前项目所有 IDEA 运行配置，不额外过滤 Hotswap 支持状态。
     */
    fun createListDebugToolsRunConfigurationsTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader = classLoader,
            toolName = LIST_DEBUG_TOOLS_RUN_CONFIGURATIONS_TOOL_NAME,
            description = "List run configurations in the current project for use with execute_debug_tools_run_configuration. This list matches IntelliJ run configurations and does not filter by DebugTools Hotswap support. Optional filters include moduleName, mainClassNameContains, and typeDisplayName. Pass projectPath when the MCP project context is ambiguous.",
            inputSchemaJson = ListDebugToolsRunConfigurationsMcpSchema.INPUT_SCHEMA_JSON,
            requiredProperties = ListDebugToolsRunConfigurationsMcpSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, ListDebugToolsRunConfigurationsMcpToolInvocationHandler(classLoader, descriptor))
    }

    /**
     * 创建 `execute_debug_tools_run_configuration` 的 `McpTool` 动态代理实例。
     *
     * 该工具等价于点击 `Hotswap '<configuration>' with DebugTools`。
     */
    fun createExecuteDebugToolsRunConfigurationTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader = classLoader,
            toolName = EXECUTE_DEBUG_TOOLS_RUN_CONFIGURATION_TOOL_NAME,
            description = "Start a run configuration with DebugTools Hotswap executor, equivalent to clicking Hotswap '<configuration>' with DebugTools. This only requests startup; the result includes nextAction and requiresManualAttach so MCP clients know whether to list connections or attach manually. Pass projectPath when the MCP project context is ambiguous.",
            inputSchemaJson = ExecuteDebugToolsRunConfigurationMcpSchema.INPUT_SCHEMA_JSON,
            requiredProperties = ExecuteDebugToolsRunConfigurationMcpSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, ExecuteDebugToolsRunConfigurationMcpToolInvocationHandler(classLoader, descriptor))
    }

    /**
     * 创建 `compile_and_reload_modified_files` 的 `McpTool` 动态代理实例。
     *
     * 该工具等价于 IDEA Java Debugger 的 `Compile and Reload Modified Files`。
     */
    fun createCompileAndReloadModifiedFilesTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader = classLoader,
            toolName = COMPILE_AND_RELOAD_MODIFIED_FILES_TOOL_NAME,
            description = "Trigger IDEA Java Debugger HotSwap Compile and Reload Modified Files for an attached Java debugger session. The changed files/classes are tracked by IDEA since debugger session start or the previous reload, and are not based on VCS/git modified files. Pass sessionName when multiple attached Java debugger sessions are available; compileBeforeReload defaults to the current Java Debugger setting. Pass projectPath when the MCP project context is ambiguous.",
            inputSchemaJson = CompileAndReloadModifiedFilesMcpSchema.INPUT_SCHEMA_JSON,
            requiredProperties = CompileAndReloadModifiedFilesMcpSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, CompileAndReloadModifiedFilesMcpToolInvocationHandler(classLoader, descriptor))
    }

    fun createGetDebugToolsStatusTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(classLoader, GET_DEBUG_TOOLS_STATUS_TOOL_NAME, "Aggregate DebugTools connections, attachable JVMs, debugger sessions and capability probes for the current project.", GetDebugToolsStatusMcpSchema.INPUT_SCHEMA_JSON, GetDebugToolsStatusMcpSchema.requiredProperties)
        return createTool(classLoader, toolClass, GetDebugToolsStatusMcpToolInvocationHandler(classLoader, descriptor))
    }

    fun createSearchHttpUrlTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(classLoader, SEARCH_HTTP_URL_TOOL_NAME, "Search indexed HTTP endpoints and return stable controller method metadata.", SearchHttpUrlMcpSchema.INPUT_SCHEMA_JSON, SearchHttpUrlMcpSchema.requiredProperties)
        return createTool(classLoader, toolClass, SearchHttpUrlMcpToolInvocationHandler(classLoader, descriptor))
    }

    fun createReadTargetApplicationLogsTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(classLoader, DebugToolsMcpConstants.READ_TARGET_APPLICATION_LOGS_TOOL_NAME, "Read recent target application logs from the DebugTools agent ring buffer.", ReadTargetApplicationLogsMcpSchema.INPUT_SCHEMA_JSON, ReadTargetApplicationLogsMcpSchema.requiredProperties)
        return createTool(classLoader, toolClass, ReadTargetApplicationLogsMcpToolInvocationHandler(classLoader, descriptor))
    }

    fun createGetLastSqlStatementsTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(classLoader, DebugToolsMcpConstants.GET_LAST_SQL_STATEMENTS_TOOL_NAME, "Read recent SQL statements from the DebugTools agent SQL ring buffer.", GetLastSqlStatementsMcpSchema.INPUT_SCHEMA_JSON, GetLastSqlStatementsMcpSchema.requiredProperties)
        return createTool(classLoader, toolClass, GetLastSqlStatementsMcpToolInvocationHandler(classLoader, descriptor))
    }

    fun createGetHotswapOperationTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(classLoader, DebugToolsMcpConstants.GET_HOTSWAP_OPERATION_TOOL_NAME, "Read a previously requested IDEA HotSwap operation.", GetHotswapOperationMcpSchema.INPUT_SCHEMA_JSON, GetHotswapOperationMcpSchema.requiredProperties)
        return createTool(classLoader, toolClass, GetHotswapOperationMcpToolInvocationHandler(classLoader, descriptor))
    }

    fun createRunAndInvokeTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(classLoader, DebugToolsMcpConstants.RUN_AND_INVOKE_TOOL_NAME, "Compile and reload modified classes, then invoke a Java method and return a structured step result.", RunAndInvokeMcpSchema.INPUT_SCHEMA_JSON, RunAndInvokeMcpSchema.requiredProperties)
        return createTool(classLoader, toolClass, RunAndInvokeMcpToolInvocationHandler(classLoader, descriptor))
    }

    fun createListMethodAroundScriptsTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader,
            LIST_METHOD_AROUND_SCRIPTS_TOOL_NAME,
            "List Method Around Java scripts saved in the current IDEA project. Use a returned name with invoke_java_method.methodAroundName or get_method_around_script.",
            ListMethodAroundScriptsMcpSchema.INPUT_SCHEMA_JSON,
            ListMethodAroundScriptsMcpSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, ListMethodAroundScriptsMcpToolInvocationHandler(classLoader, descriptor))
    }

    fun createGetMethodAroundScriptTool(classLoader: ClassLoader): Any {
        val toolClass = classLoader.loadClass(MCP_TOOL_CLASS)
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptor(
            classLoader,
            GET_METHOD_AROUND_SCRIPT_TOOL_NAME,
            "Read a saved Method Around Java script from the current IDEA project. Pass its name without the .java suffix.",
            GetMethodAroundScriptMcpSchema.INPUT_SCHEMA_JSON,
            GetMethodAroundScriptMcpSchema.requiredProperties,
        )
        return createTool(classLoader, toolClass, GetMethodAroundScriptMcpToolInvocationHandler(classLoader, descriptor))
    }

    /**
     * 创建单个 `McpTool` 代理对象。
     *
     * JDK proxy 不会自动执行接口默认方法，统一保留宿主工具可配置性的默认 true。
     * 其余行为交给原有 handler，不解析业务参数，也不创建 descriptor。
     */
    internal fun createTool(
        classLoader: ClassLoader,
        toolClass: Class<*>,
        handler: InvocationHandler,
    ): Any {
        return Proxy.newProxyInstance(classLoader, arrayOf(toolClass)) { proxy, method, args ->
            if (method.name == "isUserConfigurable" && method.parameterCount == 0) {
                true
            } else {
                handler.invoke(proxy, method, args)
            }
        }
    }
}
