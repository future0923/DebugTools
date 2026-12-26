package io.github.future0923.debug.tools.idea.ui.main

import com.intellij.openapi.project.Project
import com.intellij.util.ui.UIUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.AutoCompletionItem
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.AutoCompletionTextField
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.AutoCompletionTextFieldProvider
import java.awt.BorderLayout
import java.awt.event.ActionEvent
import java.awt.event.ActionListener
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.KeyStroke

/**
 * Reactive 提取路径输入框，复用 Header 表格同款 IDEA completion 弹窗并按响应数据刷新候选。
 */
class StreamAggregatePathField(
    project: Project,
    initialPath: String = StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH,
) : JPanel(BorderLayout()) {

    private var initialText: String = initialPath.ifBlank { StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH }
    private val suggestionPaths = sortedSetOf(StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH)
    private val textField = AutoCompletionTextField(
        project,
        AutoCompletionTextFieldProvider(defaultItems()),
    )

    init {
        name = QuickDebugRequestPanel.STREAM_AGGREGATE_PATH_FIELD_NAME
        border = UIUtil.getTextFieldBorder()
        isOpaque = false
        textField.text = initialText
        textField.setAutoPopupPredicate(::shouldAutoPopup)
        add(textField, BorderLayout.CENTER)
    }

    fun selectedPath(): String {
        return textField.text.takeIf { it.isNotBlank() } ?: StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH
    }

    fun setPath(path: String) {
        textField.text = path.ifBlank { StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH }
    }

    fun refreshSuggestions(rawJson: String?, eventType: String? = null) {
        if (StreamAggregatePathSuggester.mergePathsFrom(rawJson, suggestionPaths, eventType)) {
            textField.replaceAutoCompletionItems(suggestionPaths.map(::PathItem))
        }
    }

    fun addActionListener(listener: ActionListener) {
        val actionKey = "debug.tools.stream.aggregate.confirm"
        textField.registerKeyboardAction(
            { event -> listener.actionPerformed(ActionEvent(this, event.id, actionKey)) },
            actionKey,
            KeyStroke.getKeyStroke("ENTER"),
            JComponent.WHEN_FOCUSED,
        )
    }

    private data class PathItem(private val value: String) : AutoCompletionItem {
        override fun getIcon(): Icon? = null
        override fun lookupString(): String = value
        override fun tailText(): String? = null
        override fun getTypeText(): String = DebugToolsBundle.message("main.panel.stream.aggregate.path.type")
    }

    companion object {
        private val EVENT_SCOPE_PREFIX = Regex("""\$\[[^\]]*$""")
        private val EVENT_SCOPE_PATH_PREFIX = Regex("""\$\[[^\]]+]\.$""")

        private fun shouldAutoPopup(text: String): Boolean {
            return EVENT_SCOPE_PREFIX.containsMatchIn(text) || EVENT_SCOPE_PATH_PREFIX.containsMatchIn(text)
        }

        private fun defaultItems(): List<AutoCompletionItem> {
            return listOf(PathItem(StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH))
        }
    }
}
