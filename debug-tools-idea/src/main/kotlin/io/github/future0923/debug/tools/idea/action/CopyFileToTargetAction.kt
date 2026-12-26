package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.compiler.CompilerPaths
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectRootManager
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VirtualFile
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.utils.DebugToolsDocumentUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import java.io.File
import java.io.IOException

/**
 * 将当前非 Java 文件复制到模块生产输出目录对应路径。
 */
class CopyFileToTargetAction : AnAction() {

    init {
        templatePresentation.icon = DebugToolsIcons.Hotswap.Compile
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val virtualFile = e.getData(CommonDataKeys.VIRTUAL_FILE)
            ?: e.getData(CommonDataKeys.PSI_FILE)?.virtualFile
            ?: return
        if (!isSupportedFile(virtualFile)) {
            return
        }
        val fileName = virtualFile.name
        // 先保存编辑器中的修改，再从 VirtualFile 读取，Project 视图和编辑器都能执行。
        DebugToolsDocumentUtil.saveDocumentSafely(virtualFile)
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val targetPath = DebugToolsReadAction.compute {
                    resolveTargetPath(project, virtualFile)
                } ?: run {
                    ApplicationManager.getApplication().invokeLater {
                        DebugToolsNotifierUtil.notifyError(
                            project,
                            DebugToolsBundle.message("action.copy.file.to.target.unavailable", fileName)
                        )
                    }
                    return@executeOnPooledThread
                }
                val fileContent = DebugToolsReadAction.compute {
                    virtualFile.contentsToByteArray()
                }
                // 只覆盖输出目录中的文件，不修改源码文件；新建资源时补齐父目录。
                val targetFile = File(targetPath)
                targetFile.parentFile?.mkdirs()
                FileUtil.writeToFile(targetFile, fileContent)
                ApplicationManager.getApplication().invokeLater {
                    DebugToolsNotifierUtil.notifyInfo(
                        project,
                        DebugToolsBundle.message("action.copy.file.to.target.success", fileName)
                    )
                }
            } catch (ex: IOException) {
                logger.error(DebugToolsBundle.message("action.copy.file.to.target.error", fileName), ex)
                ApplicationManager.getApplication().invokeLater {
                    DebugToolsNotifierUtil.notifyError(
                        project,
                        DebugToolsBundle.message("action.copy.file.to.target.error.detail", fileName, ex.message)
                    )
                }
            }
        }
    }

    override fun update(e: AnActionEvent) {
        val presentation = e.presentation
        if (e.project == null) {
            presentation.isEnabledAndVisible = false
            return
        }
        val virtualFile = e.getData(CommonDataKeys.VIRTUAL_FILE)
            ?: e.getData(CommonDataKeys.PSI_FILE)?.virtualFile
            ?: run {
                presentation.isEnabledAndVisible = false
                return
            }
        if (!isSupportedFile(virtualFile)) {
            presentation.isEnabledAndVisible = false
            return
        }
        val project = e.project ?: return
        val hasTargetPath = DebugToolsReadAction.compute {
            resolveTargetPath(project, virtualFile) != null
        }
        if (!hasTargetPath) {
            presentation.isEnabledAndVisible = false
            return
        }
        presentation.text = DebugToolsBundle.message("action.copy.file.to.target.text") +
            " '${virtualFile.name}' " +
            DebugToolsBundle.message("action.copy.file.to.target.description")
        presentation.isEnabledAndVisible = true
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    companion object {
        private val logger = Logger.getInstance(CopyFileToTargetAction::class.java)

        private fun isSupportedFile(file: VirtualFile): Boolean {
            return !file.isDirectory && !"JAVA".equals(file.fileType.name, ignoreCase = true)
        }

        internal fun buildTargetPath(
            sourceFilePath: String,
            sourceRootPath: String,
            outputDirectoryPath: String,
        ): String {
            val pathFromSourceRoot = sourceFilePath.substring(sourceRootPath.length + 1)
            return File(outputDirectoryPath, pathFromSourceRoot).path
        }

        private fun resolveTargetPath(project: Project, virtualFile: VirtualFile): String? {
            val moduleForFile = ModuleUtilCore.findModuleForFile(virtualFile, project) ?: return null
            val sourceRootForFile = ProjectRootManager.getInstance(project).fileIndex.getSourceRootForFile(virtualFile)
                ?: return null
            val moduleOutputDirectory = CompilerPaths.getModuleOutputDirectory(moduleForFile, false) ?: return null
            return buildTargetPath(virtualFile.path, sourceRootForFile.path, moduleOutputDirectory.path)
        }
    }
}
