package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.util.io.FileUtilRt
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.util.ThrowableRunnable
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.io.IOException

/**
 * 打开 DebugTools 的 Groovy Scratch 控制台。
 */
class GroovyConsoleAction : AnAction {

    private val connectionId: String?
    private val applicationName: String?
    private val remark: String?

    constructor(connectionId: String, applicationName: String, remark: String?) : super(
        DebugToolsBundle.message("action.run.groovy.console"),
        applicationName,
        DebugToolsIcons.Groovy,
    ) {
        this.connectionId = connectionId
        this.applicationName = applicationName
        this.remark = remark
    }

    init {
        templatePresentation.text = DebugToolsBundle.message("action.run.groovy.console")
        templatePresentation.icon = DebugToolsIcons.Groovy
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val relativeFilePath = IdeaPluginProjectConstants.GROOVY_CONSOLE_FILE
        val targetRelativeFilePath = connectionId
            ?.let { GroovyConsoleFile.relativePath(relativeFilePath, applicationName ?: it) }
            ?: relativeFilePath
        var text = ""
        try {
            GroovyConsoleAction::class.java.classLoader.getResourceAsStream(relativeFilePath)?.let { inputStream ->
                text = FileUtil.loadTextAndClose(inputStream)
            }
        } catch (ex: IOException) {
            log.error("读取{}失败", ex, relativeFilePath)
        }
        val fileContent = text
        val filePath = FileUtilRt.toSystemIndependentName(PathManager.getScratchPath()) +
            IdeaPluginProjectConstants.SCRATCH_PATH +
            StrUtil.SLASH +
            targetRelativeFilePath
        val index = filePath.lastIndexOf(StrUtil.SLASH)
        val parentPath = if (index == -1) "" else filePath.substring(0, index)
        val fileName = if (index == -1) filePath else filePath.substring(index + 1)
        try {
            // Scratch 文件不存在时从模板创建，存在时直接打开以保留用户编辑内容。
            WriteAction.run(ThrowableRunnable<Throwable> {
                val parentFolder = VfsUtil.createDirectoryIfMissing(parentPath) ?: return@ThrowableRunnable
                val child = parentFolder.findChild(fileName)
                val virtualFile = if (child == null) {
                    val virtualFile = parentFolder.createChildData(IdeaPluginProjectConstants.ROOT_TYPE_ID, fileName)
                    VfsUtil.saveText(
                        virtualFile,
                        connectionId?.let { GroovyConsoleFile.contentWithDisplayHeader(fileContent, it, remark) }
                            ?: fileContent
                    )
                    virtualFile
                } else {
                    child
                }
                connectionId?.let { ProjectState.getInstance(project).bindGroovyConsoleConnection(virtualFile.path, it) }
                FileEditorManager.getInstance(project).openFile(virtualFile, true)
            })
        } catch (ex: Throwable) {
            throw RuntimeException(ex)
        }
    }

    companion object {
        private val log = Logger.getInstance(GroovyConsoleAction::class.java)
    }
}
