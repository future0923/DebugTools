package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.FileUtilRt
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import java.io.File
import java.nio.file.Files

/**
 * SQL 忽略规则配置文件的路径、迁移和初始化工具。
 */
object IgnoreSqlConfUtils {

    private const val DEFAULT_CONFIG_NAME = "default"
    private const val FILE_SUFFIX = ".conf"
    private const val USER_HOME_DEBUG_TOOLS_DIR = "/.debugTools"
    private const val IGNORE_SQL_CONFIG_DIR = "/IgnoreSqlConfig/"

    fun getConfigDirPath(): String = getConfigDirPath(System.getProperty("user.home"))

    fun getConfigDirPath(homeDir: String): String =
        FileUtilRt.toSystemIndependentName(homeDir).removeSuffix("/") +
                USER_HOME_DEBUG_TOOLS_DIR +
                IGNORE_SQL_CONFIG_DIR

    fun getConfigFilePath(): String = buildConfigFilePath(getConfigDirPath())

    fun buildConfigFilePath(dirPath: String): String {
        val normalizedDir = if (dirPath.endsWith("/")) dirPath else "$dirPath/"
        return normalizedDir + DEFAULT_CONFIG_NAME + FILE_SUFFIX
    }

    fun getLegacyConfigFilePath(project: Project): String? =
        project.basePath?.plus(IdeaPluginProjectConstants.IGNORE_SQL_CONFIG_DIR)
            ?.let(::buildConfigFilePath)

    fun importLegacyConfigIfMissing(project: Project) {
        importLegacyConfigIfMissing(getLegacyConfigFilePath(project), getConfigFilePath())
    }

    fun importLegacyConfigIfMissing(legacyConfigPath: String?, configFilePath: String) {
        if (legacyConfigPath.isNullOrBlank() || !FileUtil.exist(legacyConfigPath) || FileUtil.exist(configFilePath)) {
            return
        }

        FileUtil.mkdir(File(configFilePath).parent)
        Files.copy(File(legacyConfigPath).toPath(), File(configFilePath).toPath())
        FileUtil.del(legacyConfigPath)
    }
}
