package io.github.future0923.debug.tools.idea.runner

import com.intellij.execution.Executor
import com.intellij.execution.ExecutorRegistry
import com.intellij.execution.executors.DefaultDebugExecutor
import com.intellij.icons.AllIcons
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.util.NlsActions
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.util.text.TextWithMnemonic
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import org.jetbrains.annotations.Nls
import org.jetbrains.annotations.NonNls
import javax.swing.Icon

/**
 * DebugTools 自定义执行器，复用 Debug ToolWindow 启动带 hotswap 参数的运行配置。
 */
class HotswapDebugExecutor : Executor() {

    override fun getToolWindowId(): String = DefaultDebugExecutor.EXECUTOR_ID

    override fun getToolWindowIcon(): Icon = icon

    override fun getIcon(): Icon = DebugToolsIcons.Hotswap.Off

    override fun getRerunIcon(): Icon = AllIcons.Actions.RestartDebugger

    override fun getDisabledIcon(): Icon = IconLoader.getDisabledIcon(icon)

    override fun getDescription(): @NlsActions.ActionDescription String = "Hotswap debug with DebugTools"

    override fun getActionName(): @NlsActions.ActionText String = EXECUTOR_ID

    override fun getId(): @NonNls String = EXECUTOR_ID

    override fun getStartActionText(): @Nls(capitalization = Nls.Capitalization.Title) String {
        return "Hotswap with DebugTools"
    }

    override fun getStartActionText(configurationName: String): @Nls(capitalization = Nls.Capitalization.Title) String {
        val configName =
            if (StringUtil.isEmpty(configurationName)) "" else " '" + shortenNameIfNeeded(configurationName) + "'"
        return TextWithMnemonic.parse("Hotswap").append(configName).append(" with DebugTools").toString()
    }

    override fun getContextActionId(): @NonNls String = "$id-no-context-action-id"

    override fun getHelpId(): @NonNls String? = null

    companion object {
        const val EXECUTOR_ID: String = "DebugTools Debug Executor"

        /**
         * 从 IDEA 执行器注册表取回当前执行器实例。
         */
        fun getRunExecutorInstance(): Executor? {
            return ExecutorRegistry.getInstance().getExecutorById(EXECUTOR_ID)
        }
    }
}
