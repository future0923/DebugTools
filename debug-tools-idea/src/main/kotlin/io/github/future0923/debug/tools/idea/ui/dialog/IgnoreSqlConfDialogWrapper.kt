package io.github.future0923.debug.tools.idea.ui.dialog

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.ex.util.EditorUtil
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.EditorTextField
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBPanel
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.IgnoreSqlConfUtils
import java.awt.BorderLayout
import javax.swing.Action
import javax.swing.JComponent
import javax.swing.border.CompoundBorder

/**
 * SQL 忽略配置编辑对话框
 */
class IgnoreSqlConfDialogWrapper(
    private val project: Project
) : DialogWrapper(project, true, IdeModalityType.MODELESS) {

    private val configFilePath: String by lazy { buildConfigFilePath() }

    private lateinit var editorField: EditorTextField

    init {
        title = DebugToolsBundle.message("setting.filter.config")
        setOKButtonText(DebugToolsBundle.message("action.save"))
        setCancelButtonText(DebugToolsBundle.message("action.cancel"))
        init()
    }

    override fun createCenterPanel(): JComponent {
        editorField = createEditorField(loadInitialContent())
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.empty()
            preferredSize = JBUI.size(DIALOG_WIDTH, DIALOG_HEIGHT)
            add(editorField, BorderLayout.CENTER)
        }
    }

    fun getFullText(): String = editorField.text

    override fun doOKAction() {
        WriteCommandAction.runWriteCommandAction(project) {
            FileUtil.writeUtf8String(getFullText(), configFilePath)
            DebugToolsGlobalSettingState.getInstance().ignoreSqlConfigPath = configFilePath
        }
        super.doOKAction()
    }

    override fun createActions(): Array<Action> = arrayOf(okAction, cancelAction)

    private fun createEditorField(content: String): EditorTextField {
        return object : EditorTextField(content, project, PlainTextFileType.INSTANCE) {
            override fun createEditor(): EditorEx {
                return super.createEditor().also(::configureEditor)
            }
        }.apply {
            setOneLineMode(false)
            preferredSize = JBUI.size(EDITOR_WIDTH, EDITOR_HEIGHT)
        }
    }

    private fun configureEditor(editor: EditorEx) {
        editor.isViewer = false
        editor.setHorizontalScrollbarVisible(true)
        editor.setVerticalScrollbarVisible(true)
        editor.backgroundColor = JBColor.PanelBackground

        editor.settings.apply {
            isUseSoftWraps = false
            isLineNumbersShown = true
            isFoldingOutlineShown = true
            lineCursorWidth = EditorUtil.getDefaultCaretWidth()
        }

        val font = editor.contentComponent.font

        editor.colorsScheme.apply {
            editorFontName = font.fontName
            editorFontSize = font.size
        }

        editor.contentComponent.border = CompoundBorder(
            editor.contentComponent.border,
            JBUI.Borders.emptyLeft(2)
        )

        editor.highlighter = LexerEditorHighlighter(
            DebugConfSyntaxHighlighter(),
            EditorColorsManager.getInstance().globalScheme
        )
    }

    private fun loadInitialContent(): String {
        IgnoreSqlConfUtils.importLegacyConfigIfMissing(project)
        if (!FileUtil.exist(configFilePath)) {
            return DEFAULT_TEMPLATE
        }
        val fileContent = FileUtil.readUtf8String(configFilePath)
        return if (StrUtil.isNotBlank(fileContent)) fileContent else DEFAULT_TEMPLATE
    }

    private fun buildConfigFilePath(): String {
        val configDir = IgnoreSqlConfUtils.getConfigDirPath()
        FileUtil.mkdir(configDir)
        return IgnoreSqlConfUtils.buildConfigFilePath(configDir)
    }

    companion object {
        private const val EDITOR_WIDTH = 900
        private const val EDITOR_HEIGHT = 600
        private const val DIALOG_WIDTH = 900
        private const val DIALOG_HEIGHT = 640

        private val DEFAULT_TEMPLATE = """
            [[sql.print.packages]]

            [[sql.print.ignore-packages]]

            [[sql.print.statement]]

            [[sql.print.ignore-statement]]

        """.trimIndent()
    }
}
