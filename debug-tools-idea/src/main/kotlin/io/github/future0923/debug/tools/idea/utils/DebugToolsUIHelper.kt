package io.github.future0923.debug.tools.idea.utils

import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBDimension
import java.awt.FlowLayout
import java.awt.GridBagConstraints
import javax.swing.JButton
import javax.swing.JPanel

/**
 * 复用的 Swing/FormBuilder UI 辅助方法。
 */
object DebugToolsUIHelper {

    fun addHeaderComponentItem(
        jPanel: JPanel,
        formBuilder: FormBuilder,
        keyWidth: Int,
        valueWidth: Int,
        k: String?,
        v: String?,
        headerItemMap: MutableMap<JBTextField, JBTextField>
    ): JPanel = addHeaderItem(false, jPanel, formBuilder, keyWidth, valueWidth, k, v, headerItemMap)

    fun addHeaderLabelItem(
        jPanel: JPanel,
        formBuilder: FormBuilder,
        keyWidth: Int,
        valueWidth: Int,
        k: String?,
        v: String?,
        headerItemMap: MutableMap<JBTextField, JBTextField>
    ): JPanel = addHeaderItem(true, jPanel, formBuilder, keyWidth, valueWidth, k, v, headerItemMap)

    fun addHeaderItem(
        label: Boolean,
        jPanel: JPanel,
        formBuilder: FormBuilder,
        keyWidth: Int,
        valueWidth: Int,
        k: String?,
        v: String?,
        headerItemMap: MutableMap<JBTextField, JBTextField>
    ): JPanel {
        val headerItem = JPanel(FlowLayout(FlowLayout.LEFT, 5, 5))
        val headerKeyField = JBTextField()
        if (k != null) {
            headerKeyField.text = k
        }
        headerKeyField.toolTipText = "Header Key"
        headerKeyField.emptyText.text = "Key"
        headerKeyField.preferredSize = JBDimension(keyWidth, headerKeyField.preferredSize.height)
        val headerValueField = JBTextField()
        if (v != null) {
            headerValueField.text = v
        }
        headerValueField.toolTipText = "Header Value"
        headerValueField.emptyText.text = "Value"
        headerValueField.preferredSize = JBDimension(valueWidth, headerValueField.preferredSize.height)
        headerItemMap[headerKeyField] = headerValueField
        val removeButton = JButton("Remove")
        removeButton.addActionListener {
            jPanel.remove(headerItem)
            jPanel.revalidate()
            jPanel.repaint()
            headerItemMap.remove(headerKeyField, headerValueField)
        }
        headerItem.add(headerKeyField)
        headerItem.add(headerValueField, FlowLayout.CENTER)
        headerItem.add(removeButton)
        if (label) {
            formBuilder.addLabeledComponent(JBLabel(), headerItem)
        } else {
            formBuilder.addComponent(headerItem)
        }
        return headerItem
    }

    fun refreshUI(formBuilder: FormBuilder) {
        val formBuilderPanel = formBuilder.panel
        formBuilderPanel.revalidate()
        formBuilderPanel.repaint()
    }

    fun northGridBagConstraints(): GridBagConstraints {
        val gbc = GridBagConstraints()
        gbc.fill = GridBagConstraints.HORIZONTAL
        gbc.anchor = GridBagConstraints.NORTH
        gbc.weightx = 0.0
        gbc.weighty = 0.0
        gbc.gridx = 0
        gbc.gridy = 0
        return gbc
    }
}
