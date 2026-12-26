package io.github.future0923.debug.tools.idea.ui.dialog

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.ex.util.EditorUtil
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.codeStyle.CodeStyleManager
import com.intellij.psi.codeStyle.JavaCodeStyleManager
import com.intellij.testFramework.LightVirtualFile
import com.intellij.ui.EditorTextField
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.ui.combobox.MethodScriptComboBox
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.Action
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.border.CompoundBorder

/**
 * Method Around Java 脚本编辑对话框。
 */
class JavaEditorDialogWrapper(
    private val project: Project,
    private val methodScriptComboBox: MethodScriptComboBox,
    private val initName: String?,
) : DialogWrapper(project, true, IdeModalityType.MODELESS) {

    private val nameTextField = JBTextField(initName, 20)

    private lateinit var psiJavaFile: PsiJavaFile
    private lateinit var document: Document
    private var editorField: EditorTextField? = null

    init {
        title = DebugToolsBundle.message("method.around")
        setOKButtonText(DebugToolsBundle.message("action.save"))
        setCancelButtonText(DebugToolsBundle.message("action.cancel"))
        init()
    }

    override fun createCenterPanel(): JComponent {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        var content = INIT_TEMPLATE
        if (StrUtil.isNotBlank(initName)) {
            val filePath = settingState.methodAroundMap[initName]
            if (StrUtil.isNotBlank(filePath) && FileUtil.exist(filePath)) {
                content = FileUtil.readUtf8String(filePath)
            }
        }

        val vFile = LightVirtualFile("RunMethodAround.java", JavaFileType.INSTANCE, content).apply {
            isWritable = true
        }
        val editorContext = DebugToolsReadAction.compute {
            val fdm = FileDocumentManager.getInstance()
            val readDocument = fdm.getDocument(vFile) ?: EditorFactory.getInstance().createDocument(INIT_TEMPLATE)
            val readPsiJavaFile = PsiManager.getInstance(project).findFile(vFile) as? PsiJavaFile
                ?: PsiFileFactory.getInstance(project)
                    .createFileFromText("RunMethodAround.java", JavaFileType.INSTANCE, INIT_TEMPLATE) as PsiJavaFile
            readDocument to readPsiJavaFile
        }
        document = editorContext.first
        psiJavaFile = editorContext.second
        PsiDocumentManager.getInstance(project).commitDocument(document)

        val editor = object : EditorTextField(document, project, JavaFileType.INSTANCE, false, true) {
            override fun createEditor(): EditorEx {
                return super.createEditor().apply {
                    setHorizontalScrollbarVisible(true)
                    setVerticalScrollbarVisible(true)
                    settings.isUseSoftWraps = false
                    settings.lineCursorWidth = EditorUtil.getDefaultCaretWidth()
                    colorsScheme.editorFontName = font.fontName
                    colorsScheme.editorFontSize = font.size
                    contentComponent.border = CompoundBorder(
                        contentComponent.border,
                        JBUI.Borders.emptyLeft(2)
                    )
                    settings.isLineNumbersShown = true
                    settings.isFoldingOutlineShown = true
                    backgroundColor = JBColor.PanelBackground
                }
            }
        }
        editorField = editor
        editor.setNewDocumentAndFileType(JavaFileType.INSTANCE, document)
        editor.preferredSize = JBUI.size(900, 600)
        editor.setOneLineMode(false)
        editor.addNotify()
        registerNavActions(editor.editor as EditorEx)

        val root = JBPanel<JBPanel<*>>(BorderLayout())
        root.add(initToolBar(), BorderLayout.NORTH)
        root.add(editor, BorderLayout.CENTER)
        root.preferredSize = JBUI.size(900, 640)
        return root
    }

    private fun initToolBar(): JPanel {
        val toolbar = JPanel(FlowLayout(FlowLayout.LEFT, 8, 6))

        val optimizeImportsBtn = JButton(DebugToolsBundle.message("method.around.optimize"))
        optimizeImportsBtn.addActionListener {
            runWrite {
                JavaCodeStyleManager.getInstance(project).optimizeImports(psiJavaFile)
            }
        }

        val reformatBtn = JButton(DebugToolsBundle.message("method.around.format"))
        reformatBtn.addActionListener {
            runWrite {
                CodeStyleManager.getInstance(project).reformat(psiJavaFile)
            }
        }

        val shortenRefsBtn = JButton(DebugToolsBundle.message("method.around.short.class"))
        shortenRefsBtn.addActionListener {
            runWrite {
                JavaCodeStyleManager.getInstance(project).shortenClassReferences(psiJavaFile)
            }
        }

        val namePanel = JPanel(FlowLayout(FlowLayout.LEFT, 5, 5))
        namePanel.add(JBLabel(DebugToolsBundle.message("method.around.name")))
        namePanel.add(nameTextField)
        toolbar.add(namePanel)
        toolbar.add(optimizeImportsBtn)
        toolbar.add(reformatBtn)
        toolbar.add(shortenRefsBtn)
        return toolbar
    }

    private fun runWrite(action: () -> Unit) {
        WriteCommandAction.runWriteCommandAction(project) {
            PsiDocumentManager.getInstance(project).commitDocument(document)
            action()
            PsiDocumentManager.getInstance(project).doPostponedOperationsAndUnblockDocument(document)
        }
    }

    fun getFullJavaText(): String {
        return editorField?.text.orEmpty()
    }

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
            val filePath = project.basePath + IdeaPluginProjectConstants.METHOD_AROUND_DIR + name + ".java"
            FileUtil.writeUtf8String(getFullJavaText(), filePath)
            val settingState = DebugToolsGlobalSettingState.getInstance()
            settingState.methodAroundMap[name] = filePath
            if (!StrUtil.equals(initName, name)) {
                FileUtil.del(project.basePath + IdeaPluginProjectConstants.METHOD_AROUND_DIR + initName + ".java")
                methodScriptComboBox.setPreferredSelection(name)
                methodScriptComboBox.reloadAsync(false)
            }
        }
        super.doOKAction()
    }

    override fun createActions(): Array<Action> {
        return arrayOf(okAction, cancelAction)
    }

    companion object {
        private val INIT_TEMPLATE = """
            package io.github.future0923.debug.tools.base.around;

            import java.util.List;
            import java.util.Map;

            public class RunMethodAround {

                public void onBefore(Map<String, String> headers, String xxlJobParam, String className, String methodName, List<String> methodParameterTypes, Object[] methodParameters) {

                }

                public void onAfter(Map<String, String> headers, String xxlJobParam, String className, String methodName, List<String> methodParameterTypes, Object[] methodParameters, Object result) {

                }

                public void onException(Map<String, String> headers, String xxlJobParam, String className, String methodName, List<String> methodParameterTypes, Object[] methodParameters, Throwable throwable) {

                }

                public void onFinally(Map<String, String> headers, String xxlJobParam, String className, String methodName, List<String> methodParameterTypes, Object[] methodParameters, Object result, Throwable throwable) {

                }
            }

        """.trimIndent()

        private fun registerNavActions(editor: EditorEx) {
            val actionManager = ActionManager.getInstance()
            register(editor, IdeActions.ACTION_GOTO_DECLARATION, actionManager)
            register(editor, IdeActions.ACTION_GOTO_IMPLEMENTATION, actionManager)
            register(editor, IdeActions.ACTION_GOTO_TYPE_DECLARATION, actionManager)
            register(editor, IdeActions.ACTION_FIND_USAGES, actionManager)
        }

        private fun register(editor: EditorEx, actionId: String, actionManager: ActionManager) {
            val action = actionManager.getAction(actionId) ?: return
            action.registerCustomShortcutSet(action.shortcutSet, editor.contentComponent)
        }
    }
}
