package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vcs.changes.ChangeListManager
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileVisitor
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.base.hutool.core.util.ObjectUtil
import io.github.future0923.debug.tools.idea.state.ProjectState
import org.jetbrains.concurrency.CancellablePromise
import org.jetbrains.jps.model.java.JavaResourceRootType
import org.jetbrains.jps.model.java.JavaSourceRootType
import org.jetbrains.jps.model.module.JpsModuleSourceRootType

/**
 * 记录项目打开后或上次清理后的 Java/资源文件变化。
 */
class FileChangedService private constructor() {

    private lateinit var project: Project
    private var lastJavaScanTime: Long = 0
    private var lastResourceScanTime: Long = 0

    var isSelectResource: Boolean = false
    var isCheckVCS: Boolean = false

    /**
     * 将当前时间作为 Java 文件扫描基线。
     */
    fun clearModifiedJavaFile() {
        lastJavaScanTime = System.currentTimeMillis()
    }

    /**
     * 将当前时间作为资源文件扫描基线。
     */
    fun clearModifiedResourceFile() {
        lastResourceScanTime = System.currentTimeMillis()
    }

    private fun vcsChangedFiles(): CancellablePromise<Set<String>> =
        ReadAction.nonBlocking<Set<String>> {
            val changeListManager = ChangeListManager.getInstance(project)
            val changes = changeListManager.allChanges
            val allChangedFiles = HashSet<String>()
            for (change in changes) {
                val virtualFile = change.virtualFile
                if (virtualFile == null || !virtualFile.isValid) {
                    continue
                }
                val sourceRootType = ProjectFileIndex.getInstance(project).getContainingSourceRootType(virtualFile)
                if (isSelectResource) {
                    if (ObjectUtil.equal(sourceRootType, JavaResourceRootType.RESOURCE)) {
                        allChangedFiles.add(virtualFile.path)
                    }
                } else {
                    if (ObjectUtil.equal(sourceRootType, JavaSourceRootType.SOURCE) && "java" == virtualFile.extension) {
                        allChangedFiles.add(virtualFile.path)
                    }
                }
            }
            allChangedFiles
        }.submit(AppExecutorUtil.getAppExecutorService())

    val modifiedJavaFiles: CancellablePromise<Set<String>>
        get() = if (isCheckVCS) vcsChangedFiles() else scanModifiedJavaFiles()

    /**
     * 在后台读动作中遍历源码根，返回基线时间之后修改过的 Java 文件。
     */
    fun scanModifiedJavaFiles(): CancellablePromise<Set<String>> =
        ReadAction.nonBlocking<Set<String>> {
            val modules = ModuleManager.getInstance(project).modules
            val modifiedFiles = HashSet<String>()
            for (module in modules) {
                val sourceRoots = ModuleRootManager.getInstance(module).getSourceRoots(JavaSourceRootType.SOURCE)
                for (contentRoot in sourceRoots) {
                    if (contentRoot.isDirectory) {
                        VfsUtilCore.visitChildrenRecursively(
                            contentRoot,
                            object : VirtualFileVisitor<Unit>() {
                                override fun visitFile(virtualFile: VirtualFile): Boolean {
                                    val sourceRootType: JpsModuleSourceRootType<*>? =
                                        ProjectFileIndex.getInstance(project).getContainingSourceRootType(virtualFile)
                                    if (virtualFile.isValid &&
                                        virtualFile.timeStamp > lastJavaScanTime &&
                                        ObjectUtil.equal(sourceRootType, JavaSourceRootType.SOURCE) &&
                                        "java" == virtualFile.extension
                                    ) {
                                        modifiedFiles.add(virtualFile.path)
                                    }
                                    return true
                                }
                            }
                        )
                    }
                }
            }
            modifiedFiles
        }.submit(AppExecutorUtil.getAppExecutorService())

    val modifiedResourceFiles: CancellablePromise<Set<String>>
        get() = if (isCheckVCS) vcsChangedFiles() else scanModifiedResourceFiles()

    /**
     * 在后台读动作中遍历资源根，返回基线时间之后修改过的资源文件。
     */
    fun scanModifiedResourceFiles(): CancellablePromise<Set<String>> =
        ReadAction.nonBlocking<Set<String>> {
            val modules = ModuleManager.getInstance(project).modules
            val modifiedFiles = HashSet<String>()
            for (module in modules) {
                val sourceRoots = ModuleRootManager.getInstance(module).getSourceRoots(JavaResourceRootType.RESOURCE)
                for (contentRoot in sourceRoots) {
                    if (contentRoot.isDirectory) {
                        VfsUtilCore.visitChildrenRecursively(
                            contentRoot,
                            object : VirtualFileVisitor<Unit>() {
                                override fun visitFile(virtualFile: VirtualFile): Boolean {
                                    val sourceRootType: JpsModuleSourceRootType<*>? =
                                        ProjectFileIndex.getInstance(project).getContainingSourceRootType(virtualFile)
                                    if (virtualFile.isValid &&
                                        virtualFile.timeStamp > lastResourceScanTime &&
                                        ObjectUtil.equal(sourceRootType, JavaResourceRootType.RESOURCE)
                                    ) {
                                        modifiedFiles.add(virtualFile.path)
                                    }
                                    return true
                                }
                            }
                        )
                    }
                }
            }
            modifiedFiles
        }.submit(AppExecutorUtil.getAppExecutorService())

    companion object {
        /**
         * 项目级服务入口，同时把项目打开时间设为首次扫描基线。
         */
        fun getInstance(project: Project): FileChangedService {
            val service = project.getService(FileChangedService::class.java)
            if (service != null) {
                service.project = project
                val projectOpenTime = ProjectState.getInstance(project).projectOpenTime
                service.lastJavaScanTime = projectOpenTime
                service.lastResourceScanTime = projectOpenTime
            }
            return service
        }
    }
}
