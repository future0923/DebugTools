package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.Disposable
import com.intellij.openapi.util.Disposer
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.Action
import javax.swing.JComponent

/**
 * 使用完整方法调用面板的独立无模态窗口。
 */
class MethodInvokeDialog(
    private val project: Project,
    internal val session: MethodInvokeSession,
) : DialogWrapper(project, true, IdeModalityType.MODELESS) {

    private val sessionService = MethodInvokeSessionService.getInstance(project)
    private val hostPanel = javax.swing.JPanel(BorderLayout()).apply {
        minimumSize = Dimension(MINIMUM_WIDTH, MINIMUM_HEIGHT)
        preferredSize = Dimension(DEFAULT_WIDTH, DEFAULT_HEIGHT)
        add(session.panel, BorderLayout.CENTER)
    }
    private var transferred = false

    init {
        title = DebugToolsBundle.message(
            "method.invoke.dialog.title",
            session.methodDataContext.displayRequestName,
        )
        setCancelButtonText(DebugToolsBundle.message("action.close"))
        init()
        Disposer.register(disposable, Disposable {
            sessionService.onDialogClosed(session, this, transferred)
        })
    }

    override fun createCenterPanel(): JComponent = hostPanel

    override fun createActions(): Array<Action> = arrayOf(cancelAction)

    override fun getDimensionServiceKey(): String = DIMENSION_SERVICE_KEY

    /**
     * 迁移成功后只关闭弹窗外壳，Session 和 Panel 继续由工具窗口承载。
     */
    internal fun closeAfterTransfer() {
        transferred = true
        hostPanel.remove(session.panel)
        close(CANCEL_EXIT_CODE)
    }

    private companion object {
        const val DEFAULT_WIDTH = 1100
        const val DEFAULT_HEIGHT = 800
        const val MINIMUM_WIDTH = 760
        const val MINIMUM_HEIGHT = 560
        const val DIMENSION_SERVICE_KEY = "DebugTools.MethodInvokeDialog"
    }
}
