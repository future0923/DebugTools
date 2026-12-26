package io.github.future0923.debug.tools.idea.ui.combobox

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.ui.dialog.ConfDialogWrapper
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import io.github.future0923.debug.tools.idea.utils.IgnoreStaticFieldConfUtils
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Hot Swap - Ignore static field setting component
 */
class IgnoreStaticFieldComboBox(
    private val project: Project,
    comboWidth: Int = 260
) {

    private val state = DebugToolsGlobalSettingState.getInstance()
    private val comboBox = ComboBox<String>(comboWidth)
    private val reloadButton = JButton(DebugToolsBundle.message("action.reload"))
    private val detailButton = JButton(DebugToolsBundle.message("action.detail"))
    private val deleteButton = JButton(DebugToolsBundle.message("action.delete"))
    private val addButton = JButton(DebugToolsBundle.message("action.add"))
    private val rootPanel = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0))
    val component: JComponent get() = rootPanel

    init {
        initLayout()
        initActions()
        reloadConfigs()
        reset()
    }

    private fun initLayout() {
        rootPanel.add(comboBox)
        rootPanel.add(reloadButton)
        rootPanel.add(detailButton)
        rootPanel.add(deleteButton)
        rootPanel.add(addButton)
    }

    private fun initActions() {
        comboBox.addActionListener {
            updateButtonState()
        }

        reloadButton.addActionListener {
            reloadConfigs()
            reset()
            DebugToolsNotifierUtil.notifyInfo(
                project,
                DebugToolsBundle.message("reload.successful")
            )
        }

        detailButton.addActionListener {
            val selected = getSelectedIdentity() ?: return@addActionListener
            ConfDialogWrapper(project, this, selected).show()
            setSelectedIdentity(selected)
        }

        deleteButton.addActionListener {
            val selected = getSelectedIdentity() ?: return@addActionListener
            if (selected == "default") {
                return@addActionListener
            }

            val filePath = state.ignoreStaticFieldPathMap.remove(selected)
            if (!filePath.isNullOrBlank() && FileUtil.exist(filePath)) {
                FileUtil.del(filePath)
            }

            refreshItems()
            updateButtonState()
        }

        addButton.addActionListener {
            ConfDialogWrapper(project, this, "").show()
            updateButtonState()
        }
    }

    fun reset() {
        reloadConfigs()
        setSelectedIdentity(state.ignoreStaticFieldConfName)
    }

    fun apply() {
        state.ignoreStaticFieldConfName = getSelectedIdentity()
    }

    fun isModified(): Boolean {
        return normalizeIdentity(state.ignoreStaticFieldConfName) != normalizeIdentity(getSelectedIdentity())
    }

    fun reloadConfigs() {
        IgnoreStaticFieldConfUtils.ensureDefaultConfExists()
        IgnoreStaticFieldConfUtils.importLegacyConfigsIfMissing(project)
        state.ignoreStaticFieldPathMap.clear()
        state.ignoreStaticFieldPathMap.putAll(IgnoreStaticFieldConfUtils.loadConfigPathMap())
        refreshItems()
    }

    fun refreshItems() {
        val oldSelected = getSelectedIdentity()

        comboBox.removeAllItems()
        state.ignoreStaticFieldPathMap.keys
            .sorted()
            .forEach(comboBox::addItem)

        when {
            !oldSelected.isNullOrBlank() && state.ignoreStaticFieldPathMap.containsKey(oldSelected) -> {
                comboBox.selectedItem = oldSelected
            }
            state.ignoreStaticFieldPathMap.containsKey("default") -> {
                comboBox.selectedItem = "default"
            }
            comboBox.itemCount > 0 -> {
                comboBox.selectedIndex = 0
            }
            else -> {
                comboBox.selectedItem = null
            }
        }

        updateButtonState()
    }

    fun setSelectedIdentity(identity: String?) {
        val target = if (identity.isNullOrBlank()) "default" else identity
        if (containsItem(target)) {
            comboBox.selectedItem = target
        } else if (containsItem("default")) {
            comboBox.selectedItem = "default"
        } else if (comboBox.itemCount > 0) {
            comboBox.selectedIndex = 0
        } else {
            comboBox.selectedItem = null
        }
        updateButtonState()
    }

    fun getSelectedIdentity(): String? = comboBox.selectedItem as? String

    private fun containsItem(value: String): Boolean {
        for (i in 0 until comboBox.itemCount) {
            if (comboBox.getItemAt(i) == value) {
                return true
            }
        }
        return false
    }

    private fun updateButtonState() {
        val selected = getSelectedIdentity()
        val hasSelection = !selected.isNullOrBlank()
        detailButton.isVisible = hasSelection
        deleteButton.isVisible = hasSelection && selected != "default"
    }

    private fun normalizeIdentity(identity: String?): String {
        return if (identity.isNullOrBlank()) "default" else identity
    }
}
