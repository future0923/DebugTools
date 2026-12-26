package io.github.future0923.debug.tools.idea.ui.table.header

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.ui.AnActionButton
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBCheckBox
import com.intellij.util.IconUtil
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.notifyHeaderSettingsChanged
import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.AutoCompletionItem
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.AutoCompletionTablePanel
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.TableAutoCompletionItemFactory
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.definition.DefaultColumnDefinition
import io.github.future0923.debug.tools.idea.ui.table.definition.KeyValueAutoCompletionTableDefinition
import io.github.future0923.debug.tools.idea.ui.table.definition.TableColumnDefinition
import io.github.future0923.debug.tools.idea.ui.table.definition.TableDefinition
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.Component
import java.awt.Graphics
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.Icon
import javax.swing.DefaultCellEditor
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JTable
import javax.swing.ToolTipManager
import javax.swing.table.TableCellEditor
import javax.swing.table.TableCellRenderer

/**
 * @author future0923
 */
class HeaderTablePanel(
    project: Project,
    keyMax: Int? = null,
    resetHeaderProvider: () -> Map<String, String> = { DebugToolsGlobalSettingState.getInstance().globalHeader },
    saveHeaderHandler: (Map<String, String>) -> Unit = { headers ->
        val setting = DebugToolsGlobalSettingState.getInstance()
        setting.clearGlobalHeaderCache()
        headers.forEach { (key, value) -> setting.putGlobalHeader(key, value) }
        notifyHeaderSettingsChanged()
    },
    saveNotificationKey: String = "global.param.panel.notification.header.save",
    showMethodSourceTag: Boolean = false,
    private val mode: HeaderTableMode = if (showMethodSourceTag) {
        HeaderTableMode.METHOD_LAYERED
    } else {
        HeaderTableMode.PROJECT_SETTINGS
    },
    private val syncHeaderHandler: (HeaderSyncAction, HeaderDisplaySource, String, String) -> Boolean = { _, _, _, _ -> false },
) : AutoCompletionTablePanel<KeyValue>(
    init(project, keyMax, resetHeaderProvider, saveHeaderHandler, saveNotificationKey, mode)
) {
    private val rowSources = mutableListOf<HeaderDisplaySource>()
    private var webContextCheckBox: JBCheckBox? = null

    /** 仅方法请求页启用此配置，Header 设置页继续只管理请求头。 */
    fun showWebContextOption() {
        if (webContextCheckBox != null) return
        val checkBox = JBCheckBox(DebugToolsBundle.message("main.panel.header.initialize.web.context")).apply {
            name = "debug-tools-initialize-web-context"
            isOpaque = false
            border = JBUI.Borders.emptyLeft(8)
        }
        webContextCheckBox = checkBox
        setToolbarContent(checkBox)
    }

    var initializeWebContext: Boolean
        get() = webContextCheckBox?.isSelected ?: false
        set(value) {
            webContextCheckBox?.isSelected = value
        }

    override fun refreshBundle() {
        super.refreshBundle()
        webContextCheckBox?.text = DebugToolsBundle.message("main.panel.header.initialize.web.context")
    }

    init {
        ToolTipManager.sharedInstance().registerComponent(getTable())
    }

    companion object {
        private fun init(
            project: Project,
            keyMax: Int?,
            resetHeaderProvider: () -> Map<String, String>,
            saveHeaderHandler: (Map<String, String>) -> Unit,
            saveNotificationKey: String,
            mode: HeaderTableMode,
        ): TableDefinition<KeyValue> {
            return object : KeyValueAutoCompletionTableDefinition(
                project,
                keyMax = keyMax,
                factory = HeaderAutoCompletionItemFactory(),
                resetHeaderProvider = resetHeaderProvider,
                saveHeaderHandler = saveHeaderHandler,
                saveNotificationKey = saveNotificationKey,
            ) {
                override fun isCellEditable(
                    row: Int,
                    column: Int,
                    tableOperator: TableOperator<KeyValue>,
                ): Boolean {
                    val source = (tableOperator as? HeaderTablePanel)?.sourceAt(row) ?: HeaderDisplaySource.METHOD
                    return if (mode == HeaderTableMode.METHOD_LAYERED && source != HeaderDisplaySource.METHOD) {
                        column == VALUE_COLUMN || column == ACTION_COLUMN
                    } else {
                        super.isCellEditable(row, column, tableOperator)
                    }
                }

                override fun getKeyCellRenderer(tableOperator: TableOperator<KeyValue>): TableCellRenderer {
                    return HeaderSourceKeyCellRenderer { table, row ->
                        val modelRow = table.convertRowIndexToModel(row)
                        (tableOperator as? HeaderTablePanel)?.sourceAt(modelRow)
                    }
                }

                override fun columnDefinitions(tableOperator: TableOperator<KeyValue>): List<TableColumnDefinition> {
                    val columns = super.columnDefinitions(tableOperator).toMutableList()
                    val panel = tableOperator as HeaderTablePanel
                    columns[ACTION_COLUMN] = DefaultColumnDefinition(
                        DebugToolsBundle.message("common.action"),
                        30,
                        actionColumnWidth(mode),
                        null,
                        HeaderActionCellRenderer(panel),
                        HeaderActionCellEditor(panel),
                    )
                    return columns
                }

                override fun actionButtons(tableOperator: TableOperator<KeyValue>): List<AnActionButton> {
                    val actions = super.actionButtons(tableOperator)
                    return when (mode) {
                        HeaderTableMode.METHOD_LAYERED -> actions.take(2)
                        HeaderTableMode.PROJECT_SETTINGS,
                        HeaderTableMode.APPLICATION_SETTINGS -> actions
                    }
                }
            }
        }

        const val ACTION_OBJECTS_PROPERTY = "debug-tools.header.row.actions"

        private const val VALUE_COLUMN = 2
        private const val ACTION_COLUMN = 3
        private const val ACTION_SLOT_SIZE = 24

        private fun actionColumnWidth(mode: HeaderTableMode): Int {
            return when (mode) {
                HeaderTableMode.PROJECT_SETTINGS -> 56
                HeaderTableMode.APPLICATION_SETTINGS -> 80
                HeaderTableMode.METHOD_LAYERED -> 104
            }
        }

        private fun actionPanel(
            source: HeaderDisplaySource,
            mode: HeaderTableMode,
            table: JTable,
            isSelected: Boolean,
            actionListener: (HeaderRowAction) -> Unit = {},
        ): JComponent {
            val actions = when (mode) {
                HeaderTableMode.PROJECT_SETTINGS -> listOf(
                    DeleteHeaderAction { actionListener(HeaderRowAction.Delete) },
                )
                HeaderTableMode.APPLICATION_SETTINGS -> listOf(
                    SyncToProjectAction { actionListener(HeaderRowAction.SyncProject) },
                    DeleteHeaderAction { actionListener(HeaderRowAction.Delete) },
                )
                HeaderTableMode.METHOD_LAYERED -> when (source) {
                    HeaderDisplaySource.GLOBAL -> listOf(
                        SyncToProjectAction { actionListener(HeaderRowAction.SyncProject) },
                        DeleteHeaderAction { actionListener(HeaderRowAction.Delete) },
                    )
                    HeaderDisplaySource.CONNECTION -> listOf(
                        SyncToApplicationAction { actionListener(HeaderRowAction.SyncApplication) },
                        SyncToProjectAction { actionListener(HeaderRowAction.SyncProject) },
                        DeleteHeaderAction { actionListener(HeaderRowAction.Delete) },
                    )
                    HeaderDisplaySource.METHOD -> listOf(
                        SyncToApplicationAction { actionListener(HeaderRowAction.SyncApplication) },
                        SyncToProjectAction { actionListener(HeaderRowAction.SyncProject) },
                        DeleteHeaderAction { actionListener(HeaderRowAction.Delete) },
                    )
                }
            }
            return HeaderActionPanel(table, actions, isSelected)
        }
    }

    fun setInheritedHeaderRows(rows: List<HeaderDisplayRow>) {
        suppressDataChangeEvents = true
        try {
            removeInheritedRows()
            rows.forEachIndexed { index, row ->
                tableModel.insertRow(index, arrayOf<Any?>(true, row.key, row.value, ""))
                rowSources.add(index, row.source)
            }
        } finally {
            suppressDataChangeEvents = false
        }
    }

    fun addRowData(key: String, value: String) {
        addRowData(
            arrayOf(
                true,
                key,
                value
            )
        )
    }

    override fun addRowData(data: Array<Any?>) {
        stopCellEditing()
        val insertRow = tableModel.rowCount
        rowSources.add(insertRow, mode.newRowSource)
        tableModel.insertRow(insertRow, data)
    }

    override fun insertRowData(row: Int, data: Array<Any?>) {
        rowSources.add(row, mode.newRowSource)
        super.insertRowData(row, data)
    }

    override fun removeSelectRow() {
        stopCellEditing()
        val selectedRow = getTable().selectedRow
        if (selectedRow == -1) {
            return
        }
        val modelRow = getTable().convertRowIndexToModel(selectedRow)
        if (!canRemoveLocally(sourceAt(modelRow))) {
            return
        }
        rowSources.removeAt(modelRow)
        tableModel.removeRow(modelRow)
    }

    override fun removeAllRow() {
        stopCellEditing()
        if (mode != HeaderTableMode.METHOD_LAYERED) {
            rowSources.clear()
            tableModel.rowCount = 0
            return
        }
        for (row in tableModel.rowCount - 1 downTo 0) {
            if (sourceAt(row) == HeaderDisplaySource.METHOD) {
                removeRow(row)
            }
        }
    }

    override fun getTableData(dataType: DataType): List<KeyValue> {
        val rows = mutableListOf<KeyValue>()
        for (row in 0 until tableModel.rowCount) {
            if (mode == HeaderTableMode.METHOD_LAYERED && sourceAt(row) != HeaderDisplaySource.METHOD) {
                continue
            }
            val selected = tableModel.getValueAt(row, 0) as? Boolean ?: true
            if (selected && dataType == DataType.UNSELECTED) {
                continue
            }
            if (!selected && dataType == DataType.SELECTED) {
                continue
            }
            rows.add(
                KeyValue(
                    selected,
                    tableModel.getValueAt(row, 1)?.toString(),
                    tableModel.getValueAt(row, 2)?.toString(),
                )
            )
        }
        return rows
    }

    fun sourceAt(row: Int): HeaderDisplaySource {
        return rowSources.getOrNull(row) ?: mode.newRowSource
    }

    private fun handleRowAction(viewRow: Int, action: HeaderRowAction) {
        stopCellEditing()
        val modelRow = getTable().convertRowIndexToModel(viewRow).takeIf { it >= 0 } ?: return
        val source = sourceAt(modelRow)
        when (action) {
            HeaderRowAction.SyncApplication -> syncRow(modelRow, source, HeaderSyncAction.APPLICATION)
            HeaderRowAction.SyncProject -> syncRow(modelRow, source, HeaderSyncAction.PROJECT)
            HeaderRowAction.Delete -> deleteRow(modelRow, source)
        }
    }

    private fun deleteRow(modelRow: Int, source: HeaderDisplaySource) {
        if (canRemoveLocally(source)) {
            removeRow(modelRow)
            return
        }
        syncRow(modelRow, source, HeaderSyncAction.DELETE)
    }

    private fun syncRow(modelRow: Int, source: HeaderDisplaySource, action: HeaderSyncAction) {
        if (source == HeaderDisplaySource.GLOBAL && action == HeaderSyncAction.APPLICATION) {
            return
        }
        val key = tableModel.getValueAt(modelRow, 1)?.toString().orEmpty()
        val value = tableModel.getValueAt(modelRow, 2)?.toString().orEmpty()
        val synced = syncHeaderHandler(action, source, key, value)
        if (synced && shouldRemoveAfterSync(source, action)) {
            removeRow(modelRow)
        } else {
            tableModel.fireTableRowsUpdated(modelRow, modelRow)
        }
    }

    private fun canRemoveLocally(source: HeaderDisplaySource): Boolean {
        return mode != HeaderTableMode.METHOD_LAYERED || source == HeaderDisplaySource.METHOD
    }

    private fun shouldRemoveAfterSync(source: HeaderDisplaySource, action: HeaderSyncAction): Boolean {
        return when (mode) {
            HeaderTableMode.APPLICATION_SETTINGS -> action == HeaderSyncAction.PROJECT
            HeaderTableMode.METHOD_LAYERED -> source == HeaderDisplaySource.METHOD
            HeaderTableMode.PROJECT_SETTINGS -> false
        }
    }

    private fun removeRow(modelRow: Int) {
        rowSources.removeAt(modelRow)
        tableModel.removeRow(modelRow)
    }

    private fun removeInheritedRows() {
        for (row in tableModel.rowCount - 1 downTo 0) {
            if (sourceAt(row) != HeaderDisplaySource.METHOD) {
                tableModel.removeRow(row)
                rowSources.removeAt(row)
            }
        }
    }

    private class HeaderActionCellRenderer(
        private val panel: HeaderTablePanel,
    ) : TableCellRenderer {

        override fun getTableCellRendererComponent(
            table: JTable,
            value: Any?,
            isSelected: Boolean,
            hasFocus: Boolean,
            row: Int,
            column: Int,
        ): Component {
            val source = panel.sourceAt(table.convertRowIndexToModel(row))
            return actionPanel(source, panel.mode, table, isSelected)
        }
    }

    private class HeaderActionCellEditor(
        private val panel: HeaderTablePanel,
    ) : DefaultCellEditor(JCheckBox()), TableCellEditor {

        override fun getTableCellEditorComponent(
            table: JTable,
            value: Any?,
            isSelected: Boolean,
            row: Int,
            column: Int,
        ): Component {
            val source = panel.sourceAt(table.convertRowIndexToModel(row))
            return actionPanel(source, panel.mode, table, isSelected) { action ->
                panel.handleRowAction(row, action)
                stopCellEditing()
            }
        }
    }

    private enum class HeaderRowAction {
        SyncApplication,
        SyncProject,
        Delete,
    }

    private class HeaderActionPanel(
        table: JTable,
        actions: List<AnAction>,
        isSelected: Boolean,
    ) : JBPanel<HeaderActionPanel>(null) {
        init {
            isOpaque = false
            background = if (isSelected) table.selectionBackground else table.background
            putClientProperty(ACTION_OBJECTS_PROPERTY, actions)
            addMouseListener(object : MouseAdapter() {
                override fun mouseReleased(event: MouseEvent) {
                    (actionAt(event.x) as? HeaderAction)?.performHeaderAction()
                }
            })
        }

        override fun getToolTipText(event: MouseEvent): String? {
            return actionAt(event.x)?.templatePresentation?.description
        }

        override fun paintComponent(graphics: Graphics) {
            super.paintComponent(graphics)
            val actions = actions()
            val slotSize = JBUI.scale(ACTION_SLOT_SIZE)
            val totalWidth = slotSize * actions.size
            val startX = ((width - totalWidth) / 2).coerceAtLeast(0)
            val startY = ((height - slotSize) / 2).coerceAtLeast(0)
            actions.forEachIndexed { index, action ->
                val icon = action.templatePresentation.icon ?: return@forEachIndexed
                paintIcon(graphics, icon, startX + index * slotSize, startY, slotSize)
            }
        }

        private fun paintIcon(graphics: Graphics, icon: Icon, slotX: Int, slotY: Int, slotSize: Int) {
            val x = slotX + ((slotSize - icon.iconWidth) / 2).coerceAtLeast(0)
            val y = slotY + ((slotSize - icon.iconHeight) / 2).coerceAtLeast(0)
            icon.paintIcon(this, graphics, x, y)
        }

        private fun actionAt(x: Int): AnAction? {
            val actions = actions()
            if (actions.isEmpty()) {
                return null
            }
            val slotSize = JBUI.scale(ACTION_SLOT_SIZE)
            val totalWidth = slotSize * actions.size
            val actionAreaWidth = if (width > 0) width else totalWidth + JBUI.scale(32)
            val startX = ((actionAreaWidth - totalWidth) / 2).coerceAtLeast(0)
            val index = (x - startX) / slotSize
            if (x < startX || index !in actions.indices) {
                return null
            }
            return actions[index]
        }

        @Suppress("UNCHECKED_CAST")
        private fun actions(): List<AnAction> {
            return getClientProperty(ACTION_OBJECTS_PROPERTY) as? List<AnAction> ?: emptyList()
        }
    }

    private abstract class HeaderAction(
        bundleKey: String,
        icon: Icon,
        private val actionListener: () -> Unit,
    ) : AnAction(
        DebugToolsBundle.message(bundleKey),
        DebugToolsBundle.message(bundleKey),
        icon,
    ) {
        override fun actionPerformed(e: AnActionEvent) {
            actionListener()
        }

        fun performHeaderAction() {
            actionListener()
        }

        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
    }

    private class SyncToApplicationAction(actionListener: () -> Unit) : HeaderAction(
        "toolwindow.invoke.header.action.sync.application",
        DebugToolsIcons.Action.SyncApplication,
        actionListener,
    )

    private class SyncToProjectAction(actionListener: () -> Unit) : HeaderAction(
        "toolwindow.invoke.header.action.sync.project",
        DebugToolsIcons.Action.SyncProject,
        actionListener,
    )

    private class DeleteHeaderAction(actionListener: () -> Unit) : HeaderAction(
        "toolwindow.invoke.header.action.delete",
        DebugToolsIcons.Action.Remove,
        actionListener,
    )

    fun getHeaderMap(dataType: DataType, stopEditing: Boolean = true): Map<String, String> {
        // HTTP 预览刷新会在编辑过程中读取 Header，允许调用方选择不结束当前单元格编辑。
        if (stopEditing) {
            stopCellEditing()
        }
        return linkedMapOf<String, String>().apply {
            getData(dataType).forEach {
                val key = it.key?.trim()?.takeIf { value -> value.isNotBlank() } ?: return@forEach
                put(key, it.value?.trim().orEmpty())
            }
        }
    }

    override fun getInstance(
        enable: Boolean,
        key: String,
        value: String,
    ): KeyValue {
        return KeyValue(enable, key, value)
    }

    private class HeaderAutoCompletionItemFactory : TableAutoCompletionItemFactory {

        override fun getKeyAutoCompletionItems(): List<AutoCompletionItem> = HEADER_KEY_ITEMS

        override fun getValueAutoCompletionItems(): List<AutoCompletionItem> = emptyList()

        companion object {
            private val HEADER_KEY_ITEMS: List<AutoCompletionItem> = listOf(
                HeaderItem("Accept", "客户端可接受的响应内容类型"),
                HeaderItem("Accept-Charset", "客户端可接受的字符集"),
                HeaderItem("Accept-Encoding", "客户端可接受的内容编码"),
                HeaderItem("Accept-Language", "客户端可接受的语言"),
                HeaderItem("Accept-Patch", "服务器支持的 PATCH 文档格式"),
                HeaderItem("Accept-Ranges", "服务器支持的范围请求类型"),
                HeaderItem("Access-Control-Allow-Credentials", "是否允许携带凭证的跨域请求"),
                HeaderItem("Access-Control-Allow-Headers", "跨域请求允许的请求头"),
                HeaderItem("Access-Control-Allow-Methods", "跨域请求允许的 HTTP 方法"),
                HeaderItem("Access-Control-Allow-Origin", "允许访问资源的源"),
                HeaderItem("Access-Control-Expose-Headers", "跨域响应可暴露的响应头"),
                HeaderItem("Access-Control-Max-Age", "预检请求结果的缓存时间"),
                HeaderItem("Access-Control-Request-Headers", "预检请求中声明的请求头"),
                HeaderItem("Access-Control-Request-Method", "预检请求中声明的 HTTP 方法"),
                HeaderItem("Age", "响应在缓存中存在的时间"),
                HeaderItem("Allow", "服务器支持的 HTTP 方法"),
                HeaderItem("Authorization", "客户端认证信息"),
                HeaderItem("Cache-Control", "缓存控制策略"),
                HeaderItem("Connection", "连接管理选项"),
                HeaderItem("Content-Disposition", "内容的展示方式"),
                HeaderItem("Content-Encoding", "响应内容的编码方式"),
                HeaderItem("Content-Language", "响应内容的语言"),
                HeaderItem("Content-Length", "响应内容长度"),
                HeaderItem("Content-Location", "资源的实际位置"),
                HeaderItem("Content-Range", "响应内容的范围信息"),
                HeaderItem("Content-Security-Policy", "内容安全策略配置"),
                HeaderItem("Content-Type", "请求或响应的内容类型"),
                HeaderItem("Cookie", "客户端携带的 Cookie"),
                HeaderItem("Date", "消息发送的时间"),
                HeaderItem("ETag", "资源的实体标签"),
                HeaderItem("Expect", "客户端期望的服务器行为"),
                HeaderItem("Expires", "响应内容的过期时间"),
                HeaderItem("Forwarded", "代理服务器转发信息"),
                HeaderItem("Host", "请求的目标主机"),
                HeaderItem("If-Match", "基于 ETag 的条件请求"),
                HeaderItem("If-Modified-Since", "基于时间的条件请求"),
                HeaderItem("If-None-Match", "资源未修改时返回 304"),
                HeaderItem("If-Range", "范围请求的条件判断"),
                HeaderItem("If-Unmodified-Since", "资源未修改的时间条件"),
                HeaderItem("Last-Modified", "资源的最后修改时间"),
                HeaderItem("Location", "重定向目标地址"),
                HeaderItem("Origin", "请求来源的源信息"),
                HeaderItem("Pragma", "兼容旧版的缓存控制"),
                HeaderItem("Proxy-Authorization", "代理服务器认证信息"),
                HeaderItem("Range", "请求资源的字节范围"),
                HeaderItem("Referer", "请求来源页面地址"),
                HeaderItem("Referrer-Policy", "Referer 发送策略"),
                HeaderItem("Server", "服务器软件信息"),
                HeaderItem("Set-Cookie", "服务器设置 Cookie"),
                HeaderItem("Strict-Transport-Security", "强制使用 HTTPS"),
                HeaderItem("TE", "传输编码偏好"),
                HeaderItem("Trailer", "分块传输的尾部字段"),
                HeaderItem("Transfer-Encoding", "消息传输编码方式"),
                HeaderItem("Upgrade", "协议升级请求"),
                HeaderItem("User-Agent", "客户端应用信息"),
                HeaderItem("Vary", "缓存区分条件"),
                HeaderItem("Via", "代理服务器信息"),
                HeaderItem("Warning", "缓存或代理的警告信息"),
                HeaderItem("X-Content-Type-Options", "禁止 MIME 类型嗅探"),
                HeaderItem("X-Frame-Options", "防止页面被嵌入 iframe"),
                HeaderItem("X-Powered-By", "后端技术标识"),
                HeaderItem("X-Real-IP", "客户端真实 IP"),
                HeaderItem("X-Requested-With", "标识 AJAX 请求"),
                HeaderItem("X-XSS-Protection", "浏览器 XSS 防护策略")
            )
        }
    }

    private data class HeaderItem(
        private val value: String,
        private val tip: String,
    ) : AutoCompletionItem {
        override fun getIcon(): Icon = IconUtil.resizeSquared(DebugToolsIcons.HttpMethod.Http, 16)
        override fun lookupString(): String = value
        override fun tailText(): String = tip
        override fun getTypeText(): String = "Http Header"
    }
}
