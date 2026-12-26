package io.github.future0923.debug.tools.idea.ui.dialog

import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil

/**
 * 热部署变更树的数据模型，负责把文件路径组织成类似 Commit Changes 的模块/目录/文件层级。
 */
class HotDeployChangeTreeModel(
    private val projectBasePath: String?,
    private val fileCountTextProvider: (Int) -> String,
) {

    private val entries = linkedMapOf<String, FileEntry>()
    private val selectedFiles = linkedSetOf<String>()

    fun replaceFiles(files: Collection<FileEntry>) {
        entries.clear()
        selectedFiles.clear()
        files.sortedBy { it.relativePath }.forEach { file ->
            entries[file.fullPath] = file
            selectedFiles.add(file.fullPath)
        }
    }

    fun addFile(file: FileEntry) {
        entries[file.fullPath] = file
        selectedFiles.add(file.fullPath)
    }

    fun removeFile(fullPath: String) {
        entries.remove(fullPath)
        selectedFiles.remove(fullPath)
    }

    fun clear() {
        entries.clear()
        selectedFiles.clear()
    }

    fun setFileSelected(fullPath: String, selected: Boolean) {
        if (!entries.containsKey(fullPath)) {
            return
        }
        if (selected) {
            selectedFiles.add(fullPath)
        } else {
            selectedFiles.remove(fullPath)
        }
    }

    fun selectedFiles(): List<String> = entries.keys.filter { selectedFiles.contains(it) }

    fun allFiles(): List<FileEntry> = entries.values.toList()

    fun contains(fullPath: String): Boolean = entries.containsKey(fullPath)

    fun groups(): List<ModuleGroup> {
        val modules = linkedMapOf<ModuleKey, LinkedHashMap<String, MutableList<FileEntry>>>()
        entries.values.forEach { file ->
            val hasModuleContext = file.moduleName != null || file.modulePath != null
            val modulePath = file.modulePath ?: file.moduleName ?: fallbackModuleName(file.relativePath)
            val moduleKey = ModuleKey(
                name = file.moduleName ?: fallbackModuleName(file.relativePath),
                locationText = modulePath,
            )
            val parts = pathParts(if (hasModuleContext) file.moduleRelativePath else file.relativePath)
            val directoryName = when {
                hasModuleContext && parts.size > 1 -> parts.dropLast(1).joinToString(StrUtil.SLASH)
                !hasModuleContext && parts.size > 2 -> parts.drop(1).dropLast(1).joinToString(StrUtil.SLASH)
                !hasModuleContext && parts.size == 2 -> parts.first()
                else -> DebugToolsChangeTreeLabels.rootDirectoryName
            }
            modules.computeIfAbsent(moduleKey) { linkedMapOf() }
                .computeIfAbsent(directoryName) { mutableListOf() }
                .add(file)
        }
        return modules.map { (moduleKey, directories) ->
            ModuleGroup(
                name = moduleKey.name,
                locationText = moduleKey.locationText,
                children = directories.map { (directoryName, files) ->
                    DirectoryGroup(directoryName, files.sortedBy { it.name })
                },
                fileCountTextProvider = fileCountTextProvider,
            )
        }
    }

    fun toRelativePath(fullPath: String): String {
        var basePath = projectBasePath
        if (basePath != null && !basePath.endsWith(StrUtil.SLASH)) {
            basePath += StrUtil.SLASH
        }
        return if (basePath != null && fullPath.startsWith(basePath)) {
            fullPath.removePrefix(basePath)
        } else {
            fullPath
        }
    }

    data class FileEntry(
        val fullPath: String,
        val relativePath: String,
        val moduleName: String? = null,
        val modulePath: String? = null,
        val moduleRelativePath: String = relativePath,
        val status: FileStatus,
    ) {
        val name: String = moduleRelativePath.substringAfterLast(StrUtil.SLASH)
    }

    data class ModuleGroup(
        val name: String,
        val locationText: String,
        val children: List<DirectoryGroup>,
        private val fileCountTextProvider: (Int) -> String,
    ) {
        val fileCount: Int = children.sumOf { it.files.size }
        val countText: String = fileCountTextProvider(fileCount)
    }

    data class DirectoryGroup(
        val name: String,
        val files: List<FileEntry>,
    ) {
        fun countText(fileCountTextProvider: (Int) -> String): String = fileCountTextProvider(files.size)
    }

    enum class FileStatus {
        MODIFIED,
        ADDED,
        DELETED,
    }

    private object DebugToolsChangeTreeLabels {
        const val rootModuleName: String = "Project"
        const val rootDirectoryName: String = "."
    }

    private data class ModuleKey(
        val name: String,
        val locationText: String,
    )

    private fun fallbackModuleName(relativePath: String): String {
        return pathParts(relativePath).firstOrNull() ?: DebugToolsChangeTreeLabels.rootModuleName
    }

    private fun pathParts(path: String): List<String> {
        return path.split(StrUtil.SLASH).filter { it.isNotBlank() }
    }
}
