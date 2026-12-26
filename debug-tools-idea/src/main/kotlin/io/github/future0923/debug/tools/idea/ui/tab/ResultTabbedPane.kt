package io.github.future0923.debug.tools.idea.ui.tab

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBTabbedPane
import io.github.future0923.debug.tools.base.hutool.core.collection.CollUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.base.trace.MethodTreeNode
import io.github.future0923.debug.tools.common.dto.RunResultDTO
import io.github.future0923.debug.tools.common.enums.PrintResultType
import io.github.future0923.debug.tools.common.enums.ResultClassType
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.http.HttpClientUtils
import io.github.future0923.debug.tools.idea.ui.console.MyConsolePanel
import io.github.future0923.debug.tools.idea.ui.editor.JsonEditor
import io.github.future0923.debug.tools.idea.ui.tree.ResultDebugTreePanel
import io.github.future0923.debug.tools.idea.ui.tree.ResultTraceTreePanel
import io.github.future0923.debug.tools.idea.ui.tree.node.ResultDebugTreeNode
import io.github.future0923.debug.tools.idea.ui.tree.node.ResultDebugTreeNodeFactory
import io.github.future0923.debug.tools.idea.ui.tree.node.ResultTraceTreeNode
import java.awt.BorderLayout

/**
 * @author future0923
 */
open class ResultTabbedPane(
    private val project: Project,
    private val printResult: String?,
    private val connectionId: String?,
    private val offsetPath: String?,
    private val traceOffsetPath: String?,
    private val resultClassType: ResultClassType,
    private val onResultViewed: ((PrintResultType, String) -> Unit)? = null,
) : JBPanel<ResultTabbedPane>(), Disposable {

    private lateinit var tabPane: JBTabbedPane
    private lateinit var stringTab: MyConsolePanel
    private var jsonTab: JsonEditor? = null
    private var debugTab: ResultDebugTreePanel? = null
    private var traceTab: ResultTraceTreePanel? = null
    private var loadJson = false
    private var loadDebug = false
    private var loadTrace = false
    private var loadingJson = false
    private var loadingDebug = false
    private var loadingTrace = false
    private var disposed = false

    init {
        initView()
        initEvent()
    }

    private fun initView() {
        layout = BorderLayout(0, 0)

        tabPane = JBTabbedPane()

        stringTab = MyConsolePanel(project)
        stringTab.name = "STRING"
        val toStringText = printResult.orEmpty()
        stringTab.print(toStringText)
        onResultViewed?.invoke(PrintResultType.TOSTRING, toStringText)
        tabPane.addTab(DebugToolsBundle.message("result.tab.to.string"), stringTab)

        if (jsonTab()) {
            jsonTab = JsonEditor(project, null)
            jsonTab?.name = "JSON"
            tabPane.addTab(DebugToolsBundle.message("result.tab.json"), jsonTab)
        }

        if (
            ResultClassType.VOID != resultClassType &&
            ResultClassType.NULL != resultClassType &&
            debugTab()
        ) {
            debugTab = ResultDebugTreePanel(project, connectionId)
            tabPane.addTab(DebugToolsBundle.message("result.tab.debug"), debugTab)
        }

        if (StrUtil.isNotBlank(traceOffsetPath) && traceTab()) {
            traceTab = ResultTraceTreePanel(project)
            tabPane.addTab(DebugToolsBundle.message("result.tab.trace"), traceTab)
        }

        add(tabPane, BorderLayout.CENTER)
    }

    protected open fun jsonTab(): Boolean = false

    protected open fun debugTab(): Boolean = false

    protected open fun traceTab(): Boolean = false

    private fun initEvent() {
        tabPane.addChangeListener {
            when (tabPane.selectedComponent) {
                jsonTab -> if (!loadJson) {
                    changeJson()
                }

                debugTab -> if (!loadDebug) {
                    changeDebug()
                }

                traceTab -> if (!loadTrace) {
                    changeTrace()
                }
            }
        }
    }

    private fun changeJson() {
        if (loadingJson) {
            return
        }
        loadingJson = true
        ApplicationManager.getApplication().executeOnPooledThread {
            val text = runCatching {
                when (resultClassType) {
                    ResultClassType.VOID -> "{\n    \"result\": \"Void\"\n}"
                    ResultClassType.NULL -> "{\n    \"result\": \"Null\"\n}"
                    ResultClassType.SIMPLE -> "{\n    \"result\": \"$printResult\"\n}"
                    ResultClassType.OBJECT -> HttpClientUtils.resultType(
                        project,
                        requireConnectionId(),
                        offsetPath,
                        PrintResultType.JSON.type
                    )
                }
            }
            ApplicationManager.getApplication().invokeLater({
                loadingJson = false
                if (project.isDisposed) {
                    return@invokeLater
                }
                text.onSuccess { json ->
                    jsonTab?.setText(json)
                    onResultViewed?.invoke(PrintResultType.JSON, json)
                    loadJson = true
                }.onFailure {
                    Messages.showErrorDialog(
                        project,
                        DebugToolsBundle.message("result.request.failed"),
                        DebugToolsBundle.message("result.dialog.request.title")
                    )
                }
            }, ModalityState.any())
        }
    }

    private fun changeDebug() {
        val debugTab = debugTab ?: return
        when (resultClassType) {
            ResultClassType.VOID -> Messages.showErrorDialog(
                project,
                DebugToolsBundle.message("result.debug.void.unsupported"),
                DebugToolsBundle.message("result.dialog.debug.title")
            )

            ResultClassType.NULL -> Messages.showErrorDialog(
                project,
                DebugToolsBundle.message("result.debug.null.unsupported"),
                DebugToolsBundle.message("result.dialog.debug.title")
            )

            ResultClassType.SIMPLE -> {
                val resultDTO = RunResultDTO("result", printResult)
                resultDTO.leaf = true
                debugTab.setRoot(ResultDebugTreeNode(resultDTO))
                loadDebug = true
            }

            ResultClassType.OBJECT -> {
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
                        val currentDebugTab = this.debugTab ?: return@invokeLater
                        val node = debugNode.getOrNull()
                        if (node != null) {
                            currentDebugTab.setRoot(node)
                            loadDebug = true
                        } else {
                            Messages.showErrorDialog(
                                project,
                                DebugToolsBundle.message("result.request.failed"),
                                DebugToolsBundle.message("result.dialog.request.title")
                            )
                        }
                    }, ModalityState.any())
                }
            }

        }
    }

    private fun changeTrace() {
        val traceTab = traceTab ?: return
        if (StrUtil.isBlank(traceOffsetPath)) {
            Messages.showErrorDialog(
                project,
                DebugToolsBundle.message("result.trace.unsupported"),
                DebugToolsBundle.message("result.dialog.debug.title")
            )
            return
        }
        if (loadingTrace) {
            return
        }
        loadingTrace = true
        ApplicationManager.getApplication().executeOnPooledThread {
            val methodTreeNodes = runCatching<List<MethodTreeNode>> {
                HttpClientUtils.resultTrace(project, requireConnectionId(), traceOffsetPath)
            }
            ApplicationManager.getApplication().invokeLater({
                loadingTrace = false
                if (project.isDisposed) {
                    return@invokeLater
                }
                methodTreeNodes.onSuccess { nodes ->
                    if (CollUtil.isNotEmpty(nodes)) {
                        traceTab.setRoot(ResultTraceTreeNode(CollUtil.getFirst(nodes)))
                    }
                    loadTrace = true
                }.onFailure {
                    Messages.showErrorDialog(
                        project,
                        DebugToolsBundle.message("result.request.failed"),
                        DebugToolsBundle.message("result.dialog.request.title")
                    )
                }
            }, ModalityState.any())
        }
    }

    /**
     * 对象详情和 trace 都需要知道具体连接，缺失时按请求失败处理。
     */
    private fun requireConnectionId(): String {
        if (StrUtil.isBlank(connectionId)) {
            error(DebugToolsBundle.message("dialog.error.connection.id.required"))
        }
        return connectionId!!
    }

    override fun dispose() {
        if (disposed) {
            return
        }
        disposed = true
        if (!stringTab.isDisposed()) {
            Disposer.dispose(stringTab)
        }
        (jsonTab as? Disposable)?.let { editor ->
            Disposer.dispose(editor)
        }
    }
}
