package io.github.future0923.debug.tools.idea.mcp.core

/** 按用户工作流集中分类；工具身份独立保留，避免重新分组重置单工具启用状态。 */
internal object DebugToolsMcpWorkflows {
    enum class Workflow(val shortName: String) {
        CONNECTIONS("DebugToolsConnectionsToolset"),
        RUN_AND_HOTSWAP("DebugToolsHotswapToolset"),
        METHOD_INVOCATION("DebugToolsMethodInvocationToolset"),
        HTTP("DebugToolsHttpToolset"),
        SCRIPTS_AND_DEPLOYMENT("DebugToolsScriptsAndDeploymentToolset"),
        SPRING("DebugToolsSpringToolset"),
        RUNTIME_DIAGNOSTICS("DebugToolsRuntimeDiagnosticsToolset"),
        LOGS_AND_SQL("DebugToolsLogsAndSqlToolset"),
        KUBERNETES("DebugToolsKubernetesToolset");

        val fullyQualifiedName: String get() = "io.github.future0923.debug.tools.idea.mcp.$shortName"
    }

    private val groupedTools = linkedMapOf(
        Workflow.CONNECTIONS to listOf(
            "get_debug_tools_status", "list_debug_tools_connections", "list_attachable_jvms", "attach_local_jvm",
            "manage_debug_tools_connection", "manage_connection_context", "get_agent_capabilities",
        ),
        Workflow.RUN_AND_HOTSWAP to listOf(
            "list_debug_tools_run_configurations", "execute_debug_tools_run_configuration", "manage_run_instance",
            "compile_and_reload_modified_files", "get_hotswap_operation",
        ),
        // 结果、流、快照和单次调用诊断都是同一调用流程，不再拆独立技术分类。
        Workflow.METHOD_INVOCATION to listOf(
            "generate_method_args_template", "invoke_java_method", "run_and_invoke",
            "list_method_around_scripts", "get_method_around_script", "manage_method_around_script", "manage_method_preset",
            "get_invocation_result", "inspect_run_result", "release_run_results", "read_invocation_stream", "cancel_invocation_stream",
            "capture_result_snapshot", "compare_result_snapshots", "release_result_snapshot", "get_method_trace", "diagnose_invocation",
        ),
        Workflow.HTTP to listOf("search_http_url", "build_controller_http_request", "execute_http_request"),
        Workflow.SCRIPTS_AND_DEPLOYMENT to listOf(
            "execute_groovy_script", "compile_and_deploy_java", "deploy_class_files", "deploy_resources", "get_agent_operation",
        ),
        Workflow.SPRING to listOf("wait_for_application_ready", "get_spring_config", "inspect_spring_beans", "explain_spring_config"),
        Workflow.RUNTIME_DIAGNOSTICS to listOf(
            "find_class_loaders", "inspect_runtime_class", "get_jvm_snapshot", "get_thread_snapshot",
            "manage_method_watch", "manage_trace_selection", "manage_async_context",
        ),
        Workflow.LOGS_AND_SQL to listOf(
            "manage_business_log_capture", "read_target_application_logs", "get_last_sql_statements",
            "manage_sql_capture", "aggregate_sql_statements", "read_sql_history",
        ),
        Workflow.KUBERNETES to listOf("discover_kubernetes_targets", "manage_kubernetes_connection"),
    )

    val byTool: Map<String, Workflow> = groupedTools.flatMap { (workflow, tools) -> tools.map { it to workflow } }
        .also { entries -> require(entries.map { it.first }.distinct().size == entries.size) { "MCP tool has duplicate workflow assignments" } }
        .toMap()

    /** 新工具未分类就失败，避免再次悄悄塞回默认方法调用组。 */
    fun forTool(name: String): Workflow = requireNotNull(byTool[name]) { "No workflow assigned to MCP tool: $name" }

    /** 这五个工具历史上使用Hotswap身份，其余均使用方法组身份，保持既有配置键不变。 */
    fun stableToolFqn(name: String): String {
        forTool(name)
        val legacyHotswap = name in setOf("list_debug_tools_run_configurations", "execute_debug_tools_run_configuration",
            "compile_and_reload_modified_files", "get_hotswap_operation", "run_and_invoke")
        val owner = if (legacyHotswap) DebugToolsMcpConstants.DEBUG_TOOLS_HOTSWAP_TOOLSET_FQN else DebugToolsMcpConstants.DEBUG_TOOLS_MCP_TOOLSET_FQN
        return "$owner.$name"
    }
}
