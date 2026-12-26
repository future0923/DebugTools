package io.github.future0923.debug.tools.idea.ui.main

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import javax.swing.Action
import javax.swing.JComponent

/**
 * 展示目标方法运行结果的对话框。
 */
class ResponseDialog(
    private val project: Project,
    private val packet: RunTargetMethodResponsePacket,
    private val connectionId: String? = null,
) : DialogWrapper(project, true, IdeModalityType.MODELESS) {

    init {
        title = DebugToolsBundle.message("response.dialog.title")
        init()
        setSize(1100, 800)
    }

    override fun createCenterPanel(): JComponent {
        return ResponsePanel(project, packet, connectionId)
    }

    override fun createActions(): Array<Action> {
        return arrayOf(okAction)
    }

    override fun dispose() = super.dispose()
}
