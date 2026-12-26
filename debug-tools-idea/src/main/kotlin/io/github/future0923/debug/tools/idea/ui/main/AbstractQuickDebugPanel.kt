package io.github.future0923.debug.tools.idea.ui.main

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiParameterList
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBDimension
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.combobox.ClassLoaderComboBox
import java.awt.BorderLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * 快速调试完整窗口骨架。
 *
 * 在通用请求编辑区上方追加 Attach Application、ClassLoader、当前类和当前方法信息；
 * 只需要请求编辑 Tab 的场景应直接复用 QuickDebugRequestPanel。
 */
abstract class AbstractQuickDebugPanel(
    project: Project,
    initialEditorText: String?,
    initialParamList: PsiParameterList? = null,
) : QuickDebugRequestPanel(project, initialEditorText, initialParamList) {

    protected companion object {
        val ROOT_SIZE = JBDimension(820, 720)
        val SECTION_INSETS = JBUI.Borders.empty(8, 12)
        const val NO_CONNECTION_ID = "__debug_tools_no_connection__"
    }

    protected val applicationNameField = JBTextField()
    val classLoaderComboBox = ClassLoaderComboBox(project, NO_CONNECTION_ID, isDefault = false).apply {
        isEnabled = false
    }
    protected val refreshButton = JButton(DebugToolsBundle.message("action.refresh"))
    protected val classNameField = JBTextField()
    protected val methodNameField = JBTextField()

    init {
        preferredSize = ROOT_SIZE
        initReadonlyFields()
        add(createBasicInfoPanel(), BorderLayout.NORTH)
    }

    /**
     * 子类构造完成后先回填基础信息，再恢复请求编辑区缓存。
     */
    protected final override fun initAfterSubclassReady() {
        initBasicFields()
        super.initAfterSubclassReady()
    }

    protected open fun initReadonlyFields() {
        applicationNameField.isEditable = false
        classNameField.isEditable = false
        methodNameField.isEditable = false
        applicationNameField.text = ""
    }

    /**
     * 完整快速调试面板使用自身基础信息区里的 ClassLoader。
     */
    protected override fun selectedClassLoader(): AllClassLoaderRes.Item? {
        return classLoaderComboBox.selectedItem as? AllClassLoaderRes.Item
    }

    protected fun createBasicInfoPanel(): JComponent {
        val classLoaderPanel = JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
            isOpaque = false
            add(classLoaderComboBox, BorderLayout.CENTER)
            add(refreshButton, BorderLayout.EAST)
        }

        refreshClassLoader()
        refreshButton.addActionListener { reloadClassLoader() }

        return JPanel(BorderLayout()).apply {
            border = SECTION_INSETS
            add(
                FormBuilder.createFormBuilder()
                    .addLabeledComponent(
                        JBLabel(DebugToolsBundle.message("main.panel.application.name")),
                        applicationNameField
                    )
                    .addLabeledComponent(
                        JBLabel(DebugToolsBundle.message("main.panel.class.loader")),
                        classLoaderPanel
                    )
                    .addLabeledComponent(
                        JBLabel(DebugToolsBundle.message("main.panel.current.class")),
                        classNameField
                    )
                    .addLabeledComponent(
                        JBLabel(DebugToolsBundle.message("main.panel.current.method")),
                        methodNameField
                    )
                    .panel,
                BorderLayout.CENTER
            )
        }
    }

    protected fun refreshClassLoader() {
        classLoaderComboBox.removeAllItems()
    }

    protected fun reloadClassLoader() {
        classLoaderComboBox.removeAllItems()
    }

    protected abstract fun initBasicFields()
}
