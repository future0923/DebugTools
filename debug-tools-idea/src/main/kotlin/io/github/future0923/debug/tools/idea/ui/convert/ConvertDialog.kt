package io.github.future0923.debug.tools.idea.ui.convert

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.psi.PsiClassType
import io.github.future0923.debug.tools.common.enums.RunContentType
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.editor.MainJsonEditor
import io.github.future0923.debug.tools.idea.utils.DebugToolsJsonElementUtil
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import javax.swing.Action
import javax.swing.JComponent

/**
 * @author future0923
 */
class ConvertDialog(
    private val project: Project?,
    private val jsonEditor: MainJsonEditor,
    private val convertType: ConvertType,
) : DialogWrapper(project, true, IdeModalityType.IDE) {

    private lateinit var convertPanel: ConvertPanel

    init {
        setTitle(convertType.description)
        setOKButtonText(convertType.okButtonText)
        init()
    }

    override fun createCenterPanel(): JComponent {
        convertPanel = ConvertPanel(project, jsonEditor, convertType)
        return convertPanel
    }

    override fun doOKAction() {
        if (convertType == ConvertType.IMPORT) {
            val text = convertPanel.editorTextField.text
            if (convertPanel.json.isSelected) {
                val psiParameterList = jsonEditor.psiParameterList
                if (psiParameterList != null && psiParameterList.parametersCount == 1) {
                    val parameter = psiParameterList.getParameter(0)
                    if (parameter != null && parameter.type is PsiClassType) {
                        val jsonObject = DebugToolsJsonUtils.createJsonObject()
                        val argContent = DebugToolsJsonUtils.createJsonObject()
                        argContent.set("type", RunContentType.JSON_ENTITY.type)
                        argContent.set("content", DebugToolsJsonUtils.parse(text))
                        jsonObject.set(parameter.name, argContent)
                        jsonEditor.setText(DebugToolsJsonUtils.toJsonPrettyStr(jsonObject))
                        super.doOKAction()
                        return
                    }
                }
                jsonEditor.setText(DebugToolsJsonUtils.jsonConvertDebugToolsJson(text))
            } else if (convertPanel.query.isSelected) {
                jsonEditor.setText(DebugToolsJsonUtils.queryConvertDebugToolsJson(text))
            } else if (convertPanel.path.isSelected) {
                val args = jsonEditor.psiParameterList!!.parameters
                    .filter { psiParameter ->
                        RunContentType.SIMPLE.type == DebugToolsJsonElementUtil.getContentType(psiParameter.type)
                    }
                    .map { psiParameter -> psiParameter.name }
                jsonEditor.setText(DebugToolsJsonUtils.pathConvertDebugToolsJson(text, args))
            }
        } else if (convertType == ConvertType.EXPORT) {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(
                StringSelection(convertPanel.editorTextField.text),
                null,
            )
        }
        super.doOKAction()
    }

    override fun createActions(): Array<Action> {
        return arrayOf(okAction, cancelAction)
    }

    override fun getCancelAction(): Action {
        val cancelAction = super.getCancelAction()
        cancelAction.putValue(Action.NAME, DebugToolsBundle.message("action.cancel"))
        return cancelAction
    }
}
