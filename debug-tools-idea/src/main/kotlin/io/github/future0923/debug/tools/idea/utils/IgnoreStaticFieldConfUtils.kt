package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.FileUtilRt
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import java.io.File
import java.nio.file.Files

/**
 * 管理热部署忽略 static 字段的本地配置文件。
 */
object IgnoreStaticFieldConfUtils {

    private const val USER_HOME_DEBUG_TOOLS_DIR = "/.debugTools"
    private const val IGNORE_STATIC_FIELD_CONFIG_DIR = "/IgnoreStaticField/"

    fun getConfigDirPath(): String = getConfigDirPath(System.getProperty("user.home"))

    fun getConfigDirPath(homeDir: String): String =
        FileUtilRt.toSystemIndependentName(homeDir).removeSuffix("/") +
                USER_HOME_DEBUG_TOOLS_DIR +
                IGNORE_STATIC_FIELD_CONFIG_DIR

    fun buildConfigFilePath(name: String): String = buildConfigFilePath(getConfigDirPath(), name)

    fun buildConfigFilePath(dirPath: String, name: String): String {
        val normalizedDir = if (dirPath.endsWith("/")) dirPath else "$dirPath/"
        return "$normalizedDir$name.conf"
    }

    fun getLegacyProjectDirPath(project: Project): String? =
        project.basePath?.plus(IdeaPluginProjectConstants.IGNORE_STATIC_FIELD_DIR)

    fun ensureDefaultConfExists() {
        ensureDefaultConfExists(getConfigDirPath())
    }

    fun ensureDefaultConfExists(dirPath: String) {
        FileUtil.mkdir(dirPath)
        val defaultConfPath = buildConfigFilePath(dirPath, "default")
        if (!FileUtil.exist(defaultConfPath)) {
            FileUtil.touch(defaultConfPath)
        }
    }

    fun importLegacyConfigsIfMissing(project: Project) {
        importLegacyConfigsIfMissing(getLegacyProjectDirPath(project), getConfigDirPath())
    }

    fun importLegacyConfigsIfMissing(legacyDirPath: String?, configDirPath: String) {
        if (legacyDirPath.isNullOrBlank() || !FileUtil.exist(legacyDirPath)) {
            return
        }

        FileUtil.mkdir(configDirPath)
        FileUtil.loopFiles(legacyDirPath).forEach { legacyFile ->
            if (!legacyFile.isFile || !legacyFile.name.endsWith(".conf", ignoreCase = true)) {
                return@forEach
            }

            val targetPath = buildConfigFilePath(configDirPath, FileUtil.mainName(legacyFile))
            if (!FileUtil.exist(targetPath)) {
                Files.copy(legacyFile.toPath(), File(targetPath).toPath())
                FileUtil.del(legacyFile)
            }
        }
    }

    fun loadConfigPathMap(): LinkedHashMap<String, String> = loadConfigPathMap(getConfigDirPath())

    fun loadConfigPathMap(dirPath: String): LinkedHashMap<String, String> {
        FileUtil.mkdir(dirPath)
        val pathMap = LinkedHashMap<String, String>()
        FileUtil.loopFiles(dirPath).forEach { file ->
            if (file.isFile && file.name.endsWith(".conf", ignoreCase = true)) {
                pathMap[FileUtil.mainName(file)] = file.absolutePath
            }
        }
        return pathMap
    }

    fun initializeConfigContents(
        contentMap: Map<String, String>,
        pathMap: Map<String, String>,
        legacyDirPath: String?
    ): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        result.putAll(contentMap)

        pathMap.forEach { (name, path) ->
            if (!result.containsKey(name) && FileUtil.exist(path)) {
                result[name] = FileUtil.readUtf8String(path)
            }
        }

        if (!legacyDirPath.isNullOrBlank() && FileUtil.exist(legacyDirPath)) {
            FileUtil.loopFiles(legacyDirPath).forEach { legacyFile ->
                if (!legacyFile.isFile || !legacyFile.name.endsWith(".conf", ignoreCase = true)) {
                    return@forEach
                }
                val name = FileUtil.mainName(legacyFile)
                if (!result.containsKey(name)) {
                    result[name] = FileUtil.readUtf8String(legacyFile)
                }
            }
        }

        result.putIfAbsent("default", "")
        return result
    }

    fun normalizeSelectedConfigName(selectedName: String?, configNames: Set<String>): String? {
        if (selectedName != null && configNames.contains(selectedName)) {
            return selectedName
        }
        if (configNames.contains("default")) {
            return "default"
        }
        return configNames.firstOrNull()
    }

    /**
     * 解析配置规则，支持 class#field 和 class.field 两种历史格式。
     */
    fun parseRuleMap(content: String): Map<String, Set<String>> {
        val ruleMap = LinkedHashMap<String, MutableSet<String>>()
        content.lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .filterNot { it.startsWith("#") || it.startsWith(";") }
            .forEach { line ->
                when {
                    line.contains("#") -> {
                        val parts = line.split("#", limit = 2)
                        val className = parts[0].trim()
                        val fieldName = parts.getOrNull(1)?.trim().orEmpty()
                        if (className.isNotBlank() && fieldName.isNotBlank()) {
                            ruleMap.getOrPut(className) { linkedSetOf() }.add(fieldName)
                        }
                    }

                    "." in line -> {
                        val index = line.lastIndexOf('.')
                        if (index > 0 && index < line.lastIndex) {
                            val className = line.substring(0, index).trim()
                            val fieldName = line.substring(index + 1).trim()
                            if (className.isNotBlank() && fieldName.isNotBlank()) {
                                ruleMap.getOrPut(className) { linkedSetOf() }.add(fieldName)
                            }
                        }
                    }
                }
            }
        return ruleMap
    }

    /**
     * 删除指定字段规则，同时兼容通配写法。
     */
    fun removeEntry(content: String, className: String, fieldName: String): String {
        val removableRules = setOf(
            "$className#$fieldName",
            "$className#*",
            "$className.$fieldName",
            "$className.*"
        )
        return content.lineSequence()
            .filterNot { removableRules.contains(it.trim()) }
            .joinToString("\n")
            .trim()
    }
}
