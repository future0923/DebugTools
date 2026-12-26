package io.github.future0923.debug.tools.idea.mcp.core

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.state.ProjectState

internal object McpTargetResolver {
    fun connection(project: Project, connectionId: String?): TargetResolution<ProjectState.ConnectionInfo> {
        val all = ProjectState.getInstance(project).getConnectionInfos()
        if (!connectionId.isNullOrBlank()) {
            val info = all.firstOrNull { it.connectionId == connectionId }
                ?: return TargetResolution.Error(DebugToolsMcpError("CONNECTION_NOT_FOUND", "DebugTools connection not found: $connectionId", "Call get_debug_tools_status and choose a connectionId.", nextAction = "SELECT_CONNECTION"))
            if (!info.client.isActive) {
                return TargetResolution.Error(DebugToolsMcpError("CONNECTION_INACTIVE", "DebugTools connection is not active: $connectionId", "Reconnect the target or attach it again.", retryable = true, nextAction = "RECONNECT"))
            }
            return TargetResolution.Value(info)
        }
        val active = all.filter { it.client.isActive }
        return when (active.size) {
            0 -> TargetResolution.Error(DebugToolsMcpError("NO_CONNECTION", "No active DebugTools connection is available.", "Call list_attachable_jvms or execute_debug_tools_run_configuration.", nextAction = "ATTACH_JVM"))
            1 -> TargetResolution.Value(active.single())
            else -> TargetResolution.Error(
                DebugToolsMcpError(
                    "CONNECTION_AMBIGUOUS",
                    "Multiple active DebugTools connections are available.",
                    "Pass connectionId explicitly.",
                    active.map { DebugToolsMcpOption(it.connectionId, it.applicationName, "connection", it.client.state.name) },
                    nextAction = "SELECT_CONNECTION",
                ),
            )
        }
    }

    sealed interface TargetResolution<out T> {
        data class Value<T>(val value: T) : TargetResolution<T>
        data class Error(val error: DebugToolsMcpError) : TargetResolution<Nothing>
    }
}
