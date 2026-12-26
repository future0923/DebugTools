package io.github.future0923.debug.tools.idea.action

import io.github.future0923.debug.tools.idea.state.ProjectState

/**
 * Trace 方法动作的连接选择策略：单连接直发，多连接交给调用方弹窗选择。
 */
object TraceMethodConnectionSelector {

    fun resolveSelection(connections: List<ProjectState.ConnectionInfo>): Selection {
        return ConnectionActionSelector.resolveSelection(connections).toTraceSelection()
    }

    fun resolveSelectionByConnectionIds(
        connections: List<ProjectState.ConnectionInfo>,
        connectionIds: Set<String>,
    ): Selection {
        return ConnectionActionSelector.resolveSelectionByConnectionIds(connections, connectionIds).toTraceSelection()
    }

    fun titleText(info: ProjectState.ConnectionInfo): String = ConnectionActionSelector.titleText(info)

    fun tooltipText(info: ProjectState.ConnectionInfo): String = ConnectionActionSelector.tooltipText(info)

    fun sourceText(info: ProjectState.ConnectionInfo): String = ConnectionActionSelector.sourceText(info)

    private fun ConnectionActionSelector.Selection.toTraceSelection(): Selection {
        return when (this) {
            ConnectionActionSelector.Selection.None -> Selection.None
            is ConnectionActionSelector.Selection.Direct -> Selection.Direct(info)
            is ConnectionActionSelector.Selection.Popup -> Selection.Popup(connections)
        }
    }

    sealed interface Selection {
        data object None : Selection
        data class Direct(val info: ProjectState.ConnectionInfo) : Selection
        data class Popup(val connections: List<ProjectState.ConnectionInfo>) : Selection
    }
}
