package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.ui.ComboBox
import com.intellij.ui.SimpleListCellRenderer
import io.github.future0923.debug.tools.base.enums.PrintSqlType
import io.github.future0923.debug.tools.base.utils.DebugToolsThreadUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.http.HttpClientUtils
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import java.util.concurrent.TimeUnit

/**
 * ToolWindow 中用于选择 SQL 打印模式的面板。
 */
class PrintSqlPanel(
    private val project: com.intellij.openapi.project.Project,
    private val connectionId: String,
) : ComboBox<PrintSqlType>(arrayOf(PrintSqlType.NO, PrintSqlType.COMPRESS, PrintSqlType.PRETTY)), LocalizableUi {

    private val settingState: DebugToolsGlobalSettingState = DebugToolsGlobalSettingState.getInstance()
    private val projectState: ProjectState = ProjectState.getInstance(project)

    @Volatile
    private var programmaticChange = false

    init {
        renderer = SimpleListCellRenderer.create { label, value, _ ->
            if (value != null) {
                label.text = DebugToolsBundle.message(value.bundleKey)
            }
        }

        selectedItem = projectState.getPrintSqlType(connectionId) ?: settingState.printSql

        addActionListener {
            if (programmaticChange) {
                return@addActionListener
            }

            val selected = selectedItem as? PrintSqlType ?: return@addActionListener
            projectState.setPrintSqlType(connectionId, selected)

            ApplicationManager.getApplication().executeOnPooledThread {
                runCatching {
                    val changedType = HttpClientUtils.changePrintSqlType(project, connectionId, selected.type)
                    val changed = PrintSqlType.of(changedType)
                    projectState.setPrintSqlType(connectionId, changed)

                    ApplicationManager.getApplication().invokeLater {
                        DebugToolsNotifierUtil.notifyInfo(
                            project,
                            changeNotificationContent(project, connectionId, changed)
                        )
                    }
                }.onFailure { ex ->
                    ApplicationManager.getApplication().invokeLater {
                        DebugToolsNotifierUtil.notifyError(
                            project,
                            DebugToolsBundle.message("print.sql.type.change.fail", ex.message)
                        )
                    }
                }
            }
        }
    }

    fun refresh() {
        ApplicationManager.getApplication().executeOnPooledThread {
            var retryCount = 0

            while (retryCount < 20 && !Thread.currentThread().isInterrupted) {
                try {
                    val remoteType = PrintSqlType.of(HttpClientUtils.getPrintSqlType(project, connectionId))
                    ApplicationManager.getApplication().invokeLater {
                        programmaticChange = true
                        try {
                            selectedItem = remoteType
                            projectState.setPrintSqlType(connectionId, remoteType)
                        } finally {
                            programmaticChange = false
                        }
                    }
                    return@executeOnPooledThread
                } catch (_: Exception) {
                    retryCount++
                }

                if (!DebugToolsThreadUtils.sleep(1, TimeUnit.SECONDS)) {
                    return@executeOnPooledThread
                }
            }
        }
    }

    override fun refreshBundle() {
        repaint()
    }

    companion object {
        /**
         * SQL 打印模式通知展示应用短名，避免长包名挤占气泡空间。
         */
        internal fun changeNotificationContent(
            project: com.intellij.openapi.project.Project,
            connectionId: String,
            printSqlType: PrintSqlType,
        ): String {
            val applicationName = ProjectState.getInstance(project)
                .getConnectionInfo(connectionId)
                ?.applicationName
                .orEmpty()
            val shortApplicationName = AttachServerPanel.processShortName(applicationName)
                .ifBlank { applicationName.ifBlank { connectionId } }
            return DebugToolsBundle.message(
                "print.sql.type.change",
                shortApplicationName,
                DebugToolsBundle.message(printSqlType.bundleKey),
            )
        }
    }
}
