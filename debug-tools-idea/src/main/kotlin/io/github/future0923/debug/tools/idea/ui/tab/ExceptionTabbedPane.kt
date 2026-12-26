package io.github.future0923.debug.tools.idea.ui.tab

import com.intellij.execution.ui.ConsoleViewContentType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBTabbedPane
import io.github.future0923.debug.tools.common.enums.PrintResultType
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.http.HttpClientUtils
import io.github.future0923.debug.tools.idea.ui.console.MyConsolePanel
import io.github.future0923.debug.tools.idea.ui.tree.ResultDebugTreePanel
import io.github.future0923.debug.tools.idea.ui.tree.node.ResultDebugTreeNodeFactory
import java.awt.BorderLayout

/**
 * @author future0923
 */
class ExceptionTabbedPane(
    private val project: Project,
    private val throwable: String?,
    private val connectionId: String?,
    private val offsetPath: String?
) : JBPanel<ExceptionTabbedPane>(), Disposable {

    private lateinit var tabPane: JBTabbedPane
    private lateinit var consoleView: MyConsolePanel
    private lateinit var debugTab: ResultDebugTreePanel
    private var loadDebug = false
    private var loadingDebug = false

    init {
        initView()
        initEvent()
    }

    private fun initView() {
        layout = BorderLayout(0, 0)

        tabPane = JBTabbedPane()

        consoleView = MyConsolePanel(project)
        consoleView.print(throwable.orEmpty(), ConsoleViewContentType.ERROR_OUTPUT)
        tabPane.addTab(DebugToolsBundle.message("result.tab.console"), consoleView)

        debugTab = ResultDebugTreePanel(project, connectionId)
        tabPane.addTab(DebugToolsBundle.message("result.tab.debug"), debugTab)

        add(tabPane, BorderLayout.CENTER)
    }

    private fun initEvent() {
        tabPane.addChangeListener {
            if (tabPane.selectedComponent == debugTab && !loadDebug) {
                changeDebug()
            }
        }
    }

    private fun changeDebug() {
        if (loadingDebug) {
            return
        }
        loadingDebug = true
        ApplicationManager.getApplication().executeOnPooledThread {
            val debugNode = runCatching {
                ResultDebugTreeNodeFactory.createNode(
                    HttpClientUtils.resultType(
                        project,
                        requireConnectionId(),
                        offsetPath,
                        PrintResultType.DEBUG.type
                    )
                )
            }
            ApplicationManager.getApplication().invokeLater({
                loadingDebug = false
                if (project.isDisposed) {
                    return@invokeLater
                }
                val node = debugNode.getOrNull()
                if (node != null) {
                    debugTab.setRoot(node)
                    loadDebug = true
                } else {
                    Messages.showErrorDialog(
                        project,
                        DebugToolsBundle.message("result.request.failed"),
                        DebugToolsBundle.message("result.dialog.exception.title")
                    )
                }
            }, ModalityState.any())
        }
    }

    /**
     * 异常对象详情请求和树节点展开都依赖连接上下文。
     */
    private fun requireConnectionId(): String {
        if (connectionId.isNullOrBlank()) {
            error(DebugToolsBundle.message("dialog.error.connection.id.required"))
        }
        return connectionId
    }

    override fun dispose() {
        if (!consoleView.isDisposed()) {
            Disposer.dispose(consoleView)
        }
    }
}
