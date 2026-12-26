package io.github.future0923.debug.tools.idea.ui.console

import com.intellij.execution.filters.TextConsoleBuilderFactory
import com.intellij.execution.ui.ConsoleView
import com.intellij.execution.ui.ConsoleViewContentType
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import java.awt.BorderLayout
import java.text.SimpleDateFormat
import java.util.Date
import javax.swing.JPanel

/**
 * @author future0923
 */
class MyConsolePanel(
    private val consoleView: ConsoleView,
    toolbarActions: DefaultActionGroup?
) : JPanel(BorderLayout()), Disposable {

    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss")
    @Volatile
    private var disposed = false

    constructor(project: Project) : this(
        TextConsoleBuilderFactory.getInstance().createBuilder(project).console,
        null
    )

    init {
        // 先调用getComponent方法确保组建被正确的初始化（editor对象），这样调用createConsoleActions方法才不会报错
        val component = consoleView.component
        val toolbarPanel = JPanel(BorderLayout())
        val actions = toolbarActions ?: DefaultActionGroup().apply {
            // createConsoleActions方法必须保证有editor对象
            addAll(*consoleView.createConsoleActions())
        }
        Disposer.register(consoleView, object : Disposable {
            override fun dispose() {
                disposed = true
            }
        })
        val actionToolbar = ActionManager.getInstance()
            .createActionToolbar(IdeaPluginProjectConstants.ROOT_TYPE_ID, actions, false)
        actionToolbar.targetComponent = this
        toolbarPanel.add(actionToolbar.component)
        add(toolbarPanel, BorderLayout.WEST)
        add(component, BorderLayout.CENTER)
    }

    fun print(text: String) {
        consoleView.print(text, ConsoleViewContentType.NORMAL_OUTPUT)
    }

    fun print(text: String, contentType: ConsoleViewContentType) {
        consoleView.print(text, contentType)
    }

    fun printWithTime(text: String, contentType: ConsoleViewContentType) {
        consoleView.print(getTime() + text, contentType)
    }

    fun println() {
        consoleView.print("\n", ConsoleViewContentType.NORMAL_OUTPUT)
    }

    fun isDisposed(): Boolean {
        return disposed
    }

    private fun getTime(): String {
        return timeFormat.format(Date()) + " "
    }

    override fun dispose() {
        if (!disposed) {
            Disposer.dispose(consoleView)
            disposed = true
        }
    }
}
