package io.github.future0923.debug.tools.idea.ui.convert

import com.intellij.openapi.project.Project
import com.intellij.ui.EditorTextField
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBRadioButton
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBDimension
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.editor.MainJsonEditor
import io.github.future0923.debug.tools.idea.ui.tool.ToolBar
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.FlowLayout
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import javax.swing.ButtonGroup
import javax.swing.JPanel

/**
 * @author future0923
 */
class ConvertPanel(
    @Suppress("UNUSED_PARAMETER") project: Project?,
    val jsonEditor: MainJsonEditor,
    private val convertType: ConvertType,
) : JBPanel<ConvertPanel>(GridBagLayout()) {

    val json = JBRadioButton(ConvertDataType.Json.name, true)

    val query = JBRadioButton(ConvertDataType.Query.name)

    val path = JBRadioButton(ConvertDataType.Path.name)

    private val toolBar = ToolBar()

    val editorTextField = EditorTextField()

    init {
        preferredSize = JBDimension(670, 500)
        editorTextField.addSettingsProvider { editor ->
            editor.setVerticalScrollbarVisible(true)
            editor.setHorizontalScrollbarVisible(true)
        }
        toolBar.genButton(
            DebugToolsBundle.message("main.toolbar.pretty.json"),
            DebugToolsIcons.Action.Pretty,
            DebugToolsIcons.Action.Pretty,
        ) {
            if (json.isSelected) {
                editorTextField.text = DebugToolsJsonUtils.pretty(editorTextField.text)
            }
        }
        toolBar.genButton(
            DebugToolsBundle.message("convert.panel.compress.json"),
            DebugToolsIcons.Action.Compress,
            DebugToolsIcons.Action.Compress,
        ) {
            if (json.isSelected) {
                editorTextField.text = DebugToolsJsonUtils.compress(editorTextField.text)
            }
        }
        json.addActionListener { changeText(convertType) }
        query.addActionListener { changeText(convertType) }
        path.addActionListener { changeText(convertType) }
        changeText(convertType)
        initLayout()
    }

    private fun changeText(convertType: ConvertType) {
        if (json.isSelected) {
            if (convertType == ConvertType.EXPORT) {
                editorTextField.text = DebugToolsJsonUtils.debugToolsJsonConvertJson(jsonEditor.text)
            }
        } else if (query.isSelected) {
            if (convertType == ConvertType.EXPORT) {
                editorTextField.text = DebugToolsJsonUtils.debugToolsJsonConvertQuery(jsonEditor.text)
            }
        } else if (path.isSelected) {
            if (convertType == ConvertType.EXPORT) {
                val psiParameterList = jsonEditor.psiParameterList
                if (psiParameterList != null) {
                    editorTextField.text = DebugToolsJsonUtils.debugToolsJsonConvertPath(jsonEditor.text)
                }
            }
        }
    }

    private fun initLayout() {
        ButtonGroup().apply {
            add(json)
            add(query)
            add(path)
        }

        val panel = JPanel(FlowLayout(FlowLayout.LEFT, 5, 5)).apply {
            add(json)
            add(query)
            add(path)
        }

        val jPanel = FormBuilder.createFormBuilder()
            .addLabeledComponent(
                JBLabel(DebugToolsBundle.message("convert.panel.data.type")),
                panel,
            )
            .addComponentFillVertically(JPanel(), 0)
            .panel

        add(jPanel, GridBagConstraints().apply {
            fill = GridBagConstraints.HORIZONTAL
            anchor = GridBagConstraints.NORTH
            weightx = 0.0
            weighty = 0.0
            gridx = 0
            gridy = 0
        })

        add(toolBar, GridBagConstraints().apply {
            fill = GridBagConstraints.LINE_START
            anchor = GridBagConstraints.WEST
            weightx = 0.0
            weighty = 0.0
            gridx = 0
            gridy = 1
        })

        add(editorTextField, GridBagConstraints().apply {
            fill = GridBagConstraints.BOTH
            weightx = 1.0
            weighty = 1.0
            gridx = 0
            gridy = 2
            gridwidth = 0
            gridheight = -1
        })
    }
}
