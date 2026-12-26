package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.Disposer
import com.intellij.ui.awt.RelativePoint
import io.github.future0923.debug.tools.base.utils.DebugToolsStringUtils
import io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils
import java.awt.Point

/**
 * 本地 attach 弹窗，扫描可附加 JVM 并触发 agent 注入。
 */
class AttachServerPopup(
    private val project: Project,
) {

    private val rootPanel = AttachServerPanel(
        onRefresh = { loadVmAsync(project) },
        onAttach = { doAttach(it) },
        onCancel = { popup?.cancel() },
    )

    private var popup: JBPopup? = null
    private var runContextListenerDisposable: Disposable? = null

    /**
     * 展示弹窗并立即开始后台扫描 JVM。
     */
    fun show(location: Point) {
        popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(rootPanel, null)
            .setResizable(true)
            .setMovable(false)
            .setRequestFocus(true)
            .setCancelOnClickOutside(true)
            .setCancelOnOtherWindowOpen(true)
            .createPopup()
        popup?.addListener(object : com.intellij.openapi.ui.popup.JBPopupListener {
            override fun onClosed(event: com.intellij.openapi.ui.popup.LightweightWindowEvent) {
                disposeRunContextListener()
            }
        })
        subscribeRunContextUpdates()
        loadVmAsync(project)
        popup?.show(RelativePoint(location))
    }

    private fun subscribeRunContextUpdates() {
        disposeRunContextListener()
        runContextListenerDisposable = ProjectState.getInstance(project).addRunContextListener {
            if (popup?.isDisposed == true) return@addRunContextListener
            ApplicationManager.getApplication().invokeLater(
                {
                    if (popup?.isDisposed == true) return@invokeLater
                    loadVmAsync(project)
                },
                project.disposed,
            )
        }
    }

    private fun disposeRunContextListener() {
        runContextListenerDisposable?.let(Disposer::dispose)
        runContextListenerDisposable = null
    }

    private fun loadVmAsync(project: Project) {
        rootPanel.showLoading()

        // 扫描本地 JVM 和 attach 都可能较慢，必须离开 EDT。
        ApplicationManager.getApplication().executeOnPooledThread {
            val jvmList: List<VirtualMachineDescriptorDTO> = DebugToolsAttachUtils.vmList(project)
            ApplicationManager.getApplication().invokeLater(
                {
                    rootPanel.showServers(jvmList)
                },
                project.disposed,
            )
        }
    }

    private fun doAttach(descriptor: VirtualMachineDescriptorDTO) {
        popup?.cancel()
        ApplicationManager.getApplication().executeOnPooledThread {
            val settingState = DebugToolsGlobalSettingState.getInstance()
            val agentPath = settingState.loadAgentPath()
            if (DebugToolsStringUtils.isBlank(agentPath)) {
                return@executeOnPooledThread
            }
            DebugToolsAttachUtils.attachLocal(
                project,
                descriptor.pid,
                descriptor.attachName,
                agentPath,
                null,
            )
        }
    }
}
