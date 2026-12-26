package io.github.future0923.debug.tools.idea.toolwindow.sql

import com.intellij.icons.AllIcons
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.*
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBLabel
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.button.AbstractButton
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import io.github.future0923.debug.tools.idea.ui.table.panel.ActionTablePanel
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.BorderLayout
import java.awt.Desktop
import java.awt.FlowLayout
import java.awt.event.MouseAdapter
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.RowFilter
import javax.swing.JScrollPane
import javax.swing.JTable
import javax.swing.event.DocumentEvent
import javax.swing.table.AbstractTableModel
import javax.swing.table.DefaultTableCellRenderer
import javax.swing.table.TableCellRenderer
import javax.swing.table.TableRowSorter

/**
 * SQL 历史列表页面，只展示应用和日期，行内动作负责打开和删除文件。
 */
const val SQL_HISTORY_ACTION_CLASSES_PROPERTY = "debug-tools-sql-history-action-classes"
const val SQL_HISTORY_TOOLBAR_ACTION_CLASSES_PROPERTY = "debug-tools-sql-history-toolbar-action-classes"
const val SQL_HISTORY_TOOLBAR_NAME = "debug-tools-sql-history-toolbar"
const val SQL_HISTORY_STATUS_LABEL_NAME = "debug-tools-sql-history-status-label"
const val SQL_HISTORY_LOAD_MORE_BUTTON_NAME = "debug-tools-sql-history-load-more-button"

class SqlHistoryPanel(
    internal val project: Project,
) : JPanel(BorderLayout()), Disposable, LocalizableUi {

    private val allItems = mutableListOf<SqlHistoryFile>()
    private val tableModel = SqlHistoryTableModel()
    private val table = JBTable(tableModel)
    private val rowSorter = TableRowSorter(tableModel)
    private val searchField = SearchTextField()
    private val statusLabel = JBLabel().apply {
        name = SQL_HISTORY_STATUS_LABEL_NAME
    }
    private val loadMoreButton = JButton(DebugToolsBundle.message("toolwindow.sql.history.load.more")).apply {
        name = SQL_HISTORY_LOAD_MORE_BUTTON_NAME
        addActionListener {
            loadMore()
        }
    }
    private val reloadCountForTest = AtomicInteger()
    private val reloadGeneration = AtomicInteger()
    private var visibleItemCount = 0

    init {
        border = JBUI.Borders.empty()
        setupTable()
        add(createSearchPanel(), BorderLayout.NORTH)
        add(JScrollPane(table), BorderLayout.CENTER)
        add(createStatusPanel(), BorderLayout.SOUTH)
        reload()
    }

    fun reload() {
        reloadCountForTest.incrementAndGet()
        val generation = reloadGeneration.incrementAndGet()
        ApplicationManager.getApplication().executeOnPooledThread {
            val items = SqlHistoryFile.load()
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed && generation == reloadGeneration.get()) {
                    allItems.clear()
                    allItems.addAll(items)
                    visibleItemCount = minOf(PAGE_SIZE, allItems.size)
                    updateVisibleItems()
                }
            }
        }
    }

    fun refreshActionForTest() {
        reload()
    }

    fun showApplicationHistory(applicationName: String) {
        searchField.text = applicationName
        updateFilter()
    }

    private fun setupTable() {
        table.apply {
            autoResizeMode = JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS
            rowSorter = this@SqlHistoryPanel.rowSorter
            setShowGrid(false)
            showVerticalLines = true
            showHorizontalLines = true
            putClientProperty("Table.paintOutsideAlternateRows", true)
            putClientProperty("Table.focusCellHighlightBorder", JBUI.Borders.empty())
            rowHeight = JBUI.scale(30)
            setDefaultRenderer(Any::class.java, NoFocusTextCellRenderer())
            columnModel.getColumn(1).apply {
                minWidth = JBUI.scale(96)
                preferredWidth = JBUI.scale(104)
                maxWidth = JBUI.scale(116)
            }
            columnModel.getColumn(2).apply {
                minWidth = JBUI.scale(72)
                preferredWidth = JBUI.scale(80)
                maxWidth = JBUI.scale(80)
            }
            columnModel.getColumn(2).cellRenderer = SqlHistoryActionCell(this@SqlHistoryPanel)
            columnModel.getColumn(2).cellEditor = SqlHistoryActionCell(this@SqlHistoryPanel)
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: java.awt.event.MouseEvent) {
                    if (e.clickCount == 2) {
                        selectedItem()?.let(::openSqlFile)
                    }
                }
            })
        }
    }

    private fun createStatusPanel(): JPanel {
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.emptyTop(6)
            add(statusLabel, BorderLayout.WEST)
            add(JPanel(FlowLayout(FlowLayout.RIGHT, 0, 0)).apply {
                add(loadMoreButton)
            }, BorderLayout.EAST)
            updateStatus()
        }
    }

    private fun createSearchPanel(): JPanel {
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.emptyBottom(6)
            searchField.textEditor.emptyText.text = DebugToolsBundle.message("toolwindow.sql.history.search.placeholder")
            searchField.textEditor.document.addDocumentListener(object : DocumentAdapter() {
                override fun textChanged(e: DocumentEvent) {
                    updateFilter()
                }
            })
            add(searchField, BorderLayout.CENTER)
            add(createToolbar(), BorderLayout.EAST)
        }
    }

    private fun createToolbar(): JComponent {
        val group = DefaultActionGroup().apply {
            add(RefreshSqlHistoryAction(::reload))
        }
        val toolbar = ActionManager.getInstance().createActionToolbar(
            "DebugToolsSqlHistoryToolbar",
            group,
            true
        ).apply {
            targetComponent = this@SqlHistoryPanel
            minimumButtonSize = JBUI.size(24, 24)
        }
        return toolbar.component.apply {
            name = SQL_HISTORY_TOOLBAR_NAME
            putClientProperty(
                SQL_HISTORY_TOOLBAR_ACTION_CLASSES_PROPERTY,
                listOf(RefreshSqlHistoryAction::class.java.name)
            )
        }
    }

    private fun updateFilter() {
        val text = searchField.text.trim()
        rowSorter.rowFilter = if (text.isBlank()) {
            null
        } else {
            RowFilter.regexFilter("(?i)${Regex.escape(text)}", 0, 1)
        }
    }

    private fun loadMore() {
        visibleItemCount = minOf(visibleItemCount + PAGE_SIZE, allItems.size)
        updateVisibleItems()
    }

    private fun updateVisibleItems() {
        cancelTableEditing()
        tableModel.setItems(allItems.take(visibleItemCount))
        updateFilter()
        table.clearSelection()
        updateStatus()
    }

    private fun cancelTableEditing() {
        if (table.isEditing) {
            table.cellEditor?.cancelCellEditing()
        }
    }

    private fun updateStatus() {
        statusLabel.text = DebugToolsBundle.message(
            "toolwindow.sql.history.page.status",
            visibleItemCount,
            allItems.size
        )
        loadMoreButton.isVisible = visibleItemCount < allItems.size
    }

    override fun refreshBundle() {
        searchField.textEditor.emptyText.text = DebugToolsBundle.message("toolwindow.sql.history.search.placeholder")
        loadMoreButton.text = DebugToolsBundle.message("toolwindow.sql.history.load.more")
        for (column in 0 until table.columnModel.columnCount) {
            val modelIndex = table.columnModel.getColumn(column).modelIndex
            table.columnModel.getColumn(column).headerValue = tableModel.getColumnName(modelIndex)
        }
        table.tableHeader.revalidate()
        table.tableHeader.repaint()
        updateStatus()
        revalidate()
        repaint()
    }

    private fun selectedItem(): SqlHistoryFile? {
        val row = table.selectedRow
        if (row < 0) {
            return null
        }
        return tableModel.itemAt(table.convertRowIndexToModel(row))
    }

    internal fun openSqlFile(item: SqlHistoryFile) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(item.file) ?: return@executeOnPooledThread
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) {
                    FileEditorManager.getInstance(project).openFile(virtualFile, true)
                }
            }
        }
    }

    internal fun revealSqlFile(item: SqlHistoryFile) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else return@executeOnPooledThread
            if (desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR)) {
                desktop.browseFileDirectory(item.file)
            } else if (desktop.isSupported(Desktop.Action.OPEN)) {
                desktop.open(item.file.parentFile)
            }
        }
    }

    internal fun deleteSqlFile(item: SqlHistoryFile) {
        val confirmed = Messages.showYesNoDialog(
            project,
            DebugToolsBundle.message("toolwindow.sql.history.delete.confirm", item.file.name),
            DebugToolsBundle.message("toolwindow.sql.history.delete"),
            Messages.getQuestionIcon()
        )
        if (confirmed == Messages.YES) {
            ApplicationManager.getApplication().executeOnPooledThread {
                FileUtil.delete(item.file)
                ApplicationManager.getApplication().invokeLater {
                    if (!project.isDisposed) {
                        reload()
                    }
                }
            }
        }
    }

    override fun dispose() = Unit

    private companion object {
        private const val PAGE_SIZE = 50
    }

    private class SqlHistoryTableModel : AbstractTableModel() {
        private val items = mutableListOf<SqlHistoryFile>()

        fun setItems(newItems: List<SqlHistoryFile>) {
            items.clear()
            items.addAll(newItems)
            fireTableDataChanged()
        }

        fun itemAt(row: Int): SqlHistoryFile? = items.getOrNull(row)

        override fun getRowCount(): Int = items.size

        override fun getColumnCount(): Int = 3

        override fun getColumnName(column: Int): String = when (column) {
            0 -> DebugToolsBundle.message("toolwindow.sql.history.column.application")
            1 -> DebugToolsBundle.message("toolwindow.sql.history.column.date")
            else -> DebugToolsBundle.message("toolwindow.sql.history.column.action")
        }

        override fun getValueAt(rowIndex: Int, columnIndex: Int): Any {
            val item = items[rowIndex]
            return when (columnIndex) {
                0 -> item.displayName
                1 -> item.date
                else -> item
            }
        }

        override fun isCellEditable(rowIndex: Int, columnIndex: Int): Boolean = columnIndex == 2
    }
}

private class NoFocusTextCellRenderer : DefaultTableCellRenderer() {

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): java.awt.Component {
        val component = super.getTableCellRendererComponent(table, value, isSelected, false, row, column)
        border = JBUI.Borders.empty(0, 8)
        toolTipText = if (table.convertColumnIndexToModel(column) == 0) value?.toString() else null
        return component
    }
}

private class RefreshSqlHistoryAction(
    private val onRefresh: () -> Unit,
) : AnAction(
    DebugToolsBundle.message("toolwindow.sql.history.refresh"),
    DebugToolsBundle.message("toolwindow.sql.history.refresh"),
    AllIcons.Actions.Refresh,
) {
    override fun actionPerformed(e: AnActionEvent) {
        onRefresh()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

private class SqlHistoryActionCell(
    private val owner: SqlHistoryPanel,
) : javax.swing.AbstractCellEditor(), TableCellRenderer, javax.swing.table.TableCellEditor {

    private val rendererPanel = ActionTablePanel(OpenSqlFileButton(), RevealSqlFileButton(), DeleteSqlFileButton()).apply {
        putClientProperty(
            SQL_HISTORY_ACTION_CLASSES_PROPERTY,
            listOf(
                OpenSqlFileButton::class.java.name,
                RevealSqlFileButton::class.java.name,
                DeleteSqlFileButton::class.java.name
            )
        )
    }

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): java.awt.Component {
        rendererPanel.background = if (isSelected) table.selectionBackground else table.background
        rendererPanel.isOpaque = true
        rendererPanel.preferredSize = JBUI.size(table.columnModel.getColumn(column).preferredWidth, table.rowHeight)
        return rendererPanel
    }

    override fun getTableCellEditorComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        row: Int,
        column: Int
    ): java.awt.Component {
        val item = value as? SqlHistoryFile
        return ActionTablePanel(
            OpenSqlFileButton { item?.let(owner::openSqlFile) },
            RevealSqlFileButton { item?.let(owner::revealSqlFile) },
            DeleteSqlFileButton { item?.let(owner::deleteSqlFile) },
        ).apply {
            background = table.selectionBackground
            isOpaque = true
            preferredSize = JBUI.size(table.columnModel.getColumn(column).preferredWidth, table.rowHeight)
            putClientProperty(
                SQL_HISTORY_ACTION_CLASSES_PROPERTY,
                listOf(
                    OpenSqlFileButton::class.java.name,
                    RevealSqlFileButton::class.java.name,
                    DeleteSqlFileButton::class.java.name
                )
            )
        }
    }

    override fun getCellEditorValue(): Any? = null
}

private class OpenSqlFileButton(
    action: (() -> Unit)? = null,
) : AbstractButton() {

    init {
        icon = DebugToolsIcons.File
        toolTipText = DebugToolsBundle.message("toolwindow.sql.history.open")
        action?.let {
            addActionListener {
                it()
            }
        }
    }
}

private class RevealSqlFileButton(
    action: (() -> Unit)? = null,
) : AbstractButton() {

    init {
        icon = DebugToolsIcons.Folder
        toolTipText = DebugToolsBundle.message("toolwindow.sql.history.reveal")
        action?.let {
            addActionListener {
                it()
            }
        }
    }
}

private class DeleteSqlFileButton(
    action: (() -> Unit)? = null,
) : AbstractButton() {

    init {
        icon = DebugToolsIcons.Clear
        toolTipText = DebugToolsBundle.message("toolwindow.sql.history.delete")
        action?.let {
            addActionListener {
                it()
            }
        }
    }
}
