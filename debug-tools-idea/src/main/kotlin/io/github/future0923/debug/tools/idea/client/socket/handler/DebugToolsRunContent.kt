package io.github.future0923.debug.tools.idea.client.socket.handler

import com.intellij.execution.Executor
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.ui.RunContentDescriptor
import com.intellij.execution.ui.RunContentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager

/**
 * 在 Run 工具窗口中展示 DebugTools 运行内容。
 */
object DebugToolsRunContent {

    /**
     * 用同名内容替换旧 Tab，避免同一脚本或响应重复堆积。
     */
    fun showReplacing(
        project: Project,
        title: String,
        descriptorFactory: () -> RunContentDescriptor,
    ) {
        ToolWindowManager.getInstance(project).invokeLater {
            if (project.isDisposed) {
                return@invokeLater
            }
            val runContentManager = RunContentManager.getInstance(project)
            val executor: Executor = DefaultRunExecutor.getRunExecutorInstance()
            runContentManager.allDescriptors
                .firstOrNull { descriptor -> descriptor.displayName == title }
                ?.let { contentDescriptor -> runContentManager.removeRunContent(executor, contentDescriptor) }
            runContentManager.showRunContent(executor, descriptorFactory())
        }
    }
}
