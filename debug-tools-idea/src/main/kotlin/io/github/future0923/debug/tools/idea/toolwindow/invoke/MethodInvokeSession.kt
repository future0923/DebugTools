package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import java.util.UUID

/**
 * 方法调用页面的独立生命周期，允许同一个面板在工具窗口和弹窗之间迁移。
 */
class MethodInvokeSession internal constructor(
    project: Project,
    val methodDataContext: MethodDataContext,
    initialHostType: MethodInvokeHostType,
    private val sessionService: MethodInvokeSessionService,
) : Disposable, MethodInvokeTransferController {

    val sessionId: String = UUID.randomUUID().toString()
    val panel: MethodInvokePanel = MethodInvokePanel(
        project = project,
        initialMethodDataContext = methodDataContext,
        transferController = this,
    )

    override var hostType: MethodInvokeHostType = initialHostType
        internal set

    override var transferring: Boolean = false
        internal set

    override var disposed: Boolean = false
        private set

    internal var dialog: MethodInvokeDialog? = null

    override fun transferToOtherHost() {
        sessionService.transferToOtherHost(this)
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        dialog = null
        Disposer.dispose(panel)
    }
}

enum class MethodInvokeHostType {
    TOOL_WINDOW,
    DIALOG,
}

/**
 * 页内迁移动作只依赖当前 Host 状态，不直接持有工具窗口或弹窗。
 */
interface MethodInvokeTransferController {
    val hostType: MethodInvokeHostType
    val transferring: Boolean
    val disposed: Boolean

    fun transferToOtherHost()
}
