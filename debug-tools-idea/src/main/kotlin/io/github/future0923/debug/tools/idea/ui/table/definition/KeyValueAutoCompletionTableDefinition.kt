package io.github.future0923.debug.tools.idea.ui.table.definition

import com.intellij.openapi.project.Project
import com.intellij.ui.LanguageTextField
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.notifyHeaderSettingsChanged
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.AutoCompletionTextField
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.AutoCompletionTextFieldProvider
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.TableAutoCompletionItemFactory

/**
 * @author future0923
 */

open class KeyValueAutoCompletionTableDefinition(
    project: Project,
    keyMax: Int? = null,
    private val factory: TableAutoCompletionItemFactory,
    resetHeaderProvider: () -> Map<String, String> = { DebugToolsGlobalSettingState.getInstance().globalHeader },
    saveHeaderHandler: (Map<String, String>) -> Unit = { headers ->
        val setting = DebugToolsGlobalSettingState.getInstance()
        setting.clearGlobalHeaderCache()
        headers.forEach { (key, value) -> setting.putGlobalHeader(key, value) }
        notifyHeaderSettingsChanged()
    },
    saveNotificationKey: String = "global.param.panel.notification.header.save",
) : KeyValueTableDefinition(project, keyMax, resetHeaderProvider, saveHeaderHandler, saveNotificationKey) {

    override fun getKeyTextField(): LanguageTextField {
        return AutoCompletionTextField(project, AutoCompletionTextFieldProvider(factory.getKeyAutoCompletionItems()))
    }

    override fun getValueTextField(): LanguageTextField {
        return AutoCompletionTextField(project, AutoCompletionTextFieldProvider(factory.getValueAutoCompletionItems()))
    }
}
