package io.github.future0923.debug.tools.idea.mcp.tools.runtimediagnostics

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 诊断只请求已选择连接，旧 agent 返回能力缺失，不探测其他端口。 */
internal object GetAgentCapabilitiesTool : DebugToolsMcpToolDefinition {
    override val name = "get_agent_capabilities"
    override val description = "Read the selected agent's version, instance ID, available diagnostic endpoints and limits. Feature support does not prove Spring is ready or SQL/log records exist. Older agents return CAPABILITY_UNAVAILABLE."
    override val properties = McpArguments.schema()
    override fun execute(project: Project, args: McpArguments): Any? =
        AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/capabilities", emptyMap<String, Any>()))
}

internal object GetJvmSnapshotTool : DebugToolsMcpToolDefinition {
    override val name = "get_jvm_snapshot"
    override val description = "Read JVM uptime, heap/non-heap usage, GC counters, class counts and thread counts from the selected agent. Does not trigger GC or create a heap dump. -1 metrics mean unsupported."
    override val properties = McpArguments.schema()
    override fun execute(project: Project, args: McpArguments): Any? =
        AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/runtime/jvm", emptyMap<String, Any>()))
}

internal object GetThreadSnapshotTool : DebugToolsMcpToolDefinition {
    override val name = "get_thread_snapshot"
    override val description = "Read bounded live thread stacks and deadlock IDs. Pages are live snapshots and threads can exit between requests. Includes monitor/synchronizer deadlock detection scope."
    override val properties = McpArguments.schema(""""offset":{"type":"integer","minimum":0,"maximum":1000000},"limit":{"type":"integer","minimum":1,"maximum":256,"default":50},"maxDepth":{"type":"integer","minimum":0,"maximum":128,"default":32}""")
    override fun execute(project: Project, args: McpArguments): Any? {
        val body = mapOf("offset" to args.integer("offset", 0, 0, 1_000_000), "limit" to args.integer("limit", 50, 1, 256),
            "maxDepth" to args.integer("maxDepth", 32, 0, 128))
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/runtime/threads", body))
    }
}

internal object InspectRuntimeClassTool : DebugToolsMcpToolDefinition {
    override val name = "inspect_runtime_class"
    override val description = "Inspect already loaded runtime classes, loaders, source jars and method signatures. Provide exact className or nameContains of at least three characters. Returns all matching loaders; never silently picks one or initializes a class."
    override val properties = McpArguments.schema(""""className":{"type":"string"},"nameContains":{"type":"string","minLength":3},"classLoaderIdentity":{"type":"string"},"offset":{"type":"integer","minimum":0,"maximum":1000000},"limit":{"type":"integer","minimum":1,"maximum":100,"default":50},"methodLimit":{"type":"integer","minimum":0,"maximum":200,"default":50}""")
    override fun execute(project: Project, args: McpArguments): Any? {
        val exact = args.text("className")
        val contains = args.text("nameContains")
        require(exact != null || (contains?.length ?: 0) >= 3) { "className or nameContains (at least three characters) is required" }
        val body = mapOf("className" to exact, "nameContains" to contains, "classLoaderIdentity" to args.text("classLoaderIdentity"),
            "offset" to args.integer("offset", 0, 0, 1_000_000), "limit" to args.integer("limit", 50, 1, 100),
            "methodLimit" to args.integer("methodLimit", 50, 0, 200))
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/runtime/classes", body))
    }
}
