package io.github.future0923.debug.tools.idea.mcp.tools.getdebugtoolsstatus

import com.intellij.debugger.DebuggerManagerEx
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.McpHttpProbeService
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils

internal object GetDebugToolsStatusMcpService {
    fun status(project: Project): GetDebugToolsStatusMcpResult {
        val state = ProjectState.getInstance(project)
        val connections = state.getConnectionInfos().map { info ->
            val root = McpHttpProbeService.get(info, "/")
            val app = McpHttpProbeService.get(info, "/getApplicationName")
            val spring = McpHttpProbeService.get(info, "/spring/ready")
            StatusConnection(
                connectionId = info.connectionId,
                applicationName = info.applicationName,
                pid = info.pid,
                host = info.host,
                port = info.port,
                httpPort = info.httpPort,
                source = info.source.name,
                state = info.client.state.name,
                active = info.client.isActive,
                springReady = spring.available,
                capabilities = mapOf(
                    "invokeJavaMethod" to if (info.client.isActive) "AVAILABLE" else "UNAVAILABLE",
                    "classLoaderQuery" to if (app.available) "AVAILABLE" else "UNKNOWN",
                    "resultFetch" to if (app.available) "AVAILABLE" else "UNKNOWN",
                    "logs" to "UNKNOWN",
                    "sql" to "UNKNOWN",
                ),
                httpProbe = root.available,
            )
        }
        val jvms = runCatching { DebugToolsAttachUtils.vmList(project) }.getOrDefault(emptyList()).map {
            StatusJvm(it.pid, it.displayName, it.configurationName, it.moduleName)
        }
        val sessions = debuggerSessions(project).mapNotNull { session ->
            if ((invokeNoArg(session, "isAttached") as? Boolean) != true) return@mapNotNull null
            StatusSession(
                name = (invokeNoArg(session, "getSessionName") as? String).orEmpty().ifBlank { session.toString() },
                processId = (invokeNoArg(session, "getProcess")?.let { invokeNoArg(it, "getProcessId") } as? Number)?.toLong(),
                vmName = invokeNoArg(invokeNoArg(session, "getVirtualMachine"), "getDescription") as? String,
                attached = true,
                hotSwap = "AVAILABLE",
            )
        }
        val nextAction = when {
            connections.count { it.active } > 1 -> "SELECT_CONNECTION"
            connections.any { it.active && it.springReady == false } -> "WAIT_FOR_SPRING"
            connections.any { it.active } -> "INVOKE"
            sessions.size > 1 -> "SELECT_DEBUGGER_SESSION"
            jvms.isNotEmpty() -> "ATTACH_JVM"
            else -> "START_RUN_CONFIGURATION"
        }
        return GetDebugToolsStatusMcpResult(
            ProjectSummary(project.name, project.basePath), connections, jvms, sessions, nextAction,
        )
    }

    private fun debuggerSessions(project: Project): List<Any> {
        val manager = DebuggerManagerEx.getInstanceEx(project)
        return (manager.javaClass.methods.firstOrNull { it.name == "getSessions" && it.parameterCount == 0 }
            ?.invoke(manager) as? Iterable<*>)?.filterNotNull().orEmpty()
    }

    private fun invokeNoArg(target: Any?, name: String): Any? = target?.let {
        runCatching { it.javaClass.methods.firstOrNull { method -> method.name == name && method.parameterCount == 0 }?.invoke(it) }.getOrNull()
    }
}

internal data class GetDebugToolsStatusMcpResult(
    val project: ProjectSummary,
    val connections: List<StatusConnection>,
    val attachableJvms: List<StatusJvm>,
    val debuggerSessions: List<StatusSession>,
    val nextAction: String,
)
internal data class ProjectSummary(val name: String, val path: String?)
internal data class StatusConnection(
    val connectionId: String, val applicationName: String, val pid: String?, val host: String,
    val port: Int, val httpPort: Int?, val source: String, val state: String, val active: Boolean,
    val springReady: Boolean, val capabilities: Map<String, String>, val httpProbe: Boolean,
)
internal data class StatusJvm(val pid: String, val displayName: String, val configurationName: String?, val moduleName: String?)
internal data class StatusSession(val name: String, val processId: Long?, val vmName: String?, val attached: Boolean, val hotSwap: String)
