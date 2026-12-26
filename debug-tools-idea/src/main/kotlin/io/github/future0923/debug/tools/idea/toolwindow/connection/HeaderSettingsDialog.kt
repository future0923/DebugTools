package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderDisplaySource
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderSyncAction
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTableMode
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTablePanel
import java.awt.Dimension
import javax.swing.JComponent

/**
 * 使用 HeaderTablePanel 编辑全局或单连接 Header，并由调用方决定保存目标。
 */
class HeaderSettingsDialog(
    project: Project,
    titleText: String,
    initialHeaders: Map<String, String>,
    saveNotificationKey: String,
    mode: HeaderTableMode,
    syncHeaderHandler: (HeaderSyncAction, HeaderDisplaySource, String, String) -> Boolean = { _, _, _, _ -> false },
    private val saveHeaders: (Map<String, String>) -> Unit,
) : DialogWrapper(project) {

    private val headerTablePanel = HeaderTablePanel(
        project,
        resetHeaderProvider = { initialHeaders },
        saveHeaderHandler = saveHeaders,
        saveNotificationKey = saveNotificationKey,
        mode = mode,
        syncHeaderHandler = syncHeaderHandler,
    ).apply {
        border = JBUI.Borders.empty(8)
        initialHeaders.forEach(::addRowData)
    }

    init {
        title = titleText
        init()
    }

    override fun createCenterPanel(): JComponent = headerTablePanel

    override fun getInitialSize(): Dimension {
        return Dimension(800, 600)
    }

    /**
     * 点击对话框保存时，把表格当前选中的 Header 写回调用方指定的数据源。
     */
    override fun doOKAction() {
        saveHeaders(headerTablePanel.getHeaderMap(DataType.SELECTED))
        super.doOKAction()
    }
}
