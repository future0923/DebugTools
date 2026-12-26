package io.github.future0923.debug.tools.idea.ui.tool

import com.intellij.icons.AllIcons
import com.intellij.openapi.project.Project
import com.intellij.ui.JBColor
import com.intellij.ui.components.panels.HorizontalBox
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.listener.data.MulticasterEventPublisher
import io.github.future0923.debug.tools.idea.listener.data.event.ConvertDataEvent
import io.github.future0923.debug.tools.idea.listener.data.event.ExampleDataEvent
import io.github.future0923.debug.tools.idea.listener.data.event.PrettyDataEvent
import io.github.future0923.debug.tools.idea.setting.GenParamType
import io.github.future0923.debug.tools.idea.ui.convert.ConvertType
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.Component

/**
 * 快速调试参数编辑器工具栏。
 */
class MainToolBar(
    private val publisher: MulticasterEventPublisher,
    @Suppress("UNUSED_PARAMETER") project: Project,
) : ToolBar() {

    init {
        border = JBUI.Borders.customLine(JBColor.border(), 0, 0, 1, 0)
        initButtons()
        add(HorizontalBox())
    }

    private fun initButtons() {
        genButton({ ConvertType.IMPORT.description }, DebugToolsIcons.Action.Import, DebugToolsIcons.Action.Import) {
            publisher.multicastEvent(ConvertDataEvent(ConvertType.IMPORT))
        }
        genButton({ ConvertType.EXPORT.description }, DebugToolsIcons.Action.Export, DebugToolsIcons.Action.Export) {
            publisher.multicastEvent(ConvertDataEvent(ConvertType.EXPORT))
        }
        genButton(
            { DebugToolsBundle.message("main.toolbar.pretty.json") },
            DebugToolsIcons.Action.Pretty,
            DebugToolsIcons.Action.Pretty,
        ) {
            publisher.multicastEvent(PrettyDataEvent())
        }
        genButton(
            { DebugToolsBundle.message("main.toolbar.gen.param") },
            DebugToolsIcons.ExampleSimple,
            DebugToolsIcons.ExampleSimple,
        ) {
            publisher.multicastEvent(ExampleDataEvent(GenParamType.SIMPLE))
        }
        genButton(
            { DebugToolsBundle.message("main.toolbar.gen.param.with.default.current.entity.class") },
            DebugToolsIcons.ExampleCurrent,
            DebugToolsIcons.ExampleCurrent,
        ) {
            publisher.multicastEvent(ExampleDataEvent(GenParamType.CURRENT))
        }
        genButton(
            { DebugToolsBundle.message("main.toolbar.gen.param.with.default.all") },
            DebugToolsIcons.ExampleAll,
            DebugToolsIcons.ExampleAll,
        ) {
            publisher.multicastEvent(ExampleDataEvent(GenParamType.ALL))
        }
    }

    /**
     * 在尾部追加参数注释开关，并保留原有右侧填充组件。
     */
    fun addInlayHintsToggle(
        consumer: (Boolean) -> Unit,
        defaultSelected: Boolean,
    ) {
        addBeforeTrailingGlue {
            genToggleButton(
                { DebugToolsBundle.message("main.toolbar.show.parameter.comments") },
                AllIcons.Actions.InlayRenameInComments,
                consumer,
                defaultSelected,
            )
        }
        consumer(defaultSelected)
    }

    private fun addBeforeTrailingGlue(componentFactory: () -> Unit) {
        val trailingGlue = removeTrailingGlue()
        componentFactory()
        if (trailingGlue != null) {
            add(trailingGlue)
        }
        revalidate()
        repaint()
    }

    private fun removeTrailingGlue(): Component? {
        val count = componentCount
        if (count == 0) {
            return null
        }
        val lastComponent = getComponent(count - 1)
        if (lastComponent is HorizontalBox) {
            remove(lastComponent)
            return lastComponent
        }
        return null
    }

    companion object {
        const val EXPAND_JSON_BUTTON_NAME = "main-toolbar-expand-json-button"
    }
}
