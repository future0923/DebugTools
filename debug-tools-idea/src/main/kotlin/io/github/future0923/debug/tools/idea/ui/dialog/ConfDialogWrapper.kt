package io.github.future0923.debug.tools.idea.ui.dialog

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.ex.util.EditorUtil
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.ui.EditorTextField
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.ui.combobox.IgnoreStaticFieldComboBox
import io.github.future0923.debug.tools.idea.utils.IgnoreStaticFieldConfUtils
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.Action
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.border.CompoundBorder

/**
 * 配置文件保存对话框
 */
class ConfDialogWrapper(
    private val project: Project,
    private val comboBox: IgnoreStaticFieldComboBox,
    private val initName: String?
) : DialogWrapper(project, true, IdeModalityType.MODELESS) {

    private val nameTextField = JBTextField(initName, 20)

    private val settingState = DebugToolsGlobalSettingState.getInstance()

    private lateinit var editorField: EditorTextField

    init {
        title = DebugToolsBundle.message("action.hotswap.ignore.static.field.conf")
        setOKButtonText(DebugToolsBundle.message("action.save"))
        setCancelButtonText(DebugToolsBundle.message("action.cancel"))
        init()
    }

    override fun createCenterPanel(): JComponent {

        var content = ""
        if (StrUtil.isNotBlank(initName)) {
            val filePath = settingState.ignoreStaticFieldPathMap[initName]
            if (StrUtil.isNotBlank(filePath) && FileUtil.exist(filePath)) {
                content = FileUtil.readUtf8String(filePath)
            }
        }

        editorField = object : EditorTextField(content, project, PlainTextFileType.INSTANCE) {
            override fun createEditor(): EditorEx {
                val editor = super.createEditor()
                editor.isViewer = false
                editor.setHorizontalScrollbarVisible(true)
                editor.setVerticalScrollbarVisible(true)

                // 关闭软换行
                editor.settings.isUseSoftWraps = false
                editor.settings.lineCursorWidth = EditorUtil.getDefaultCaretWidth()
                editor.settings.isLineNumbersShown = true
                editor.settings.isFoldingOutlineShown = true

                editor.contentComponent.border = CompoundBorder(
                    editor.contentComponent.border,
                    JBUI.Borders.emptyLeft(2)
                )

                editor.backgroundColor = JBColor.PanelBackground
                editor.highlighter = LexerEditorHighlighter(
                    DebugConfSyntaxHighlighter(),
                    EditorColorsManager.getInstance().globalScheme
                )
                return editor
            }
        }.apply {
            preferredSize = JBUI.size(900, 600)
            setOneLineMode(false)
        }

        val root = JBPanel<JBPanel<*>>(BorderLayout()).apply {
            add(initToolBar(), BorderLayout.NORTH)
            add(editorField, BorderLayout.CENTER)
            preferredSize = JBUI.size(900, 640)
        }
        return root
    }

    private fun initToolBar(): JPanel {
        val toolbar = JPanel(FlowLayout(FlowLayout.LEFT, 8, 6))
        val namePanel = JPanel(FlowLayout(FlowLayout.LEFT, 5, 5)).apply {
            add(JBLabel("Name"))
            add(nameTextField)
        }
        toolbar.add(namePanel)
        return toolbar
    }

    fun getFullText(): String = editorField.text

    override fun doOKAction() {
        val name = nameTextField.text
        if (StrUtil.isBlank(name)) {
            Messages.showErrorDialog(
                DebugToolsBundle.message("method.around.name.error"),
                DebugToolsBundle.message("common.error")
            )
            return
        }

        WriteCommandAction.runWriteCommandAction(project) {
            val oldFilePath = initName?.let(settingState.ignoreStaticFieldPathMap::get)
            val filePath = IgnoreStaticFieldConfUtils.buildConfigFilePath(name)
            FileUtil.writeUtf8String(getFullText(), filePath)
            if (!StrUtil.equals(initName, name) && StrUtil.isNotBlank(initName)) {
                settingState.ignoreStaticFieldPathMap.remove(initName)
            }
            settingState.ignoreStaticFieldPathMap[name] = filePath
            if (!oldFilePath.isNullOrBlank() && !StrUtil.equals(oldFilePath, filePath) && FileUtil.exist(oldFilePath)) {
                FileUtil.del(oldFilePath)
            }
            if (!StrUtil.equals(initName, name)) {
                comboBox.refreshItems()
                comboBox.setSelectedIdentity(name)
            }
            if (StrUtil.equals(settingState.ignoreStaticFieldConfName, name)) {
                settingState.reloadIgnoreStaticFieldByPath(project)
            }
        }

        super.doOKAction()
    }

    override fun createActions(): Array<Action> {
        return arrayOf(okAction, cancelAction)
    }
}
