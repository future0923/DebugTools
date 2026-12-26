package io.github.future0923.debug.tools.idea.toolwindow.sql

import com.intellij.openapi.util.io.FileUtilRt
import java.io.File

/**
 * SQL 历史文件索引，优先读取 ~/.debugTools/sql/<project>/<application>/<yyyy-MM-dd>.sql，并兼容旧目录。
 */
data class SqlHistoryFile(
    val projectName: String?,
    val applicationName: String,
    val date: String,
    val file: File,
) {

    constructor(
        applicationName: String,
        date: String,
        file: File,
    ) : this(null, applicationName, date, file)

    val displayName: String
        get() = projectName?.let { "$it / $applicationName" } ?: applicationName

    companion object {
        private val DATE_FILE_NAME = Regex("""\d{4}-\d{2}-\d{2}\.sql""")

        fun load(): List<SqlHistoryFile> = load(System.getProperty("user.home"))

        fun load(homeDir: String): List<SqlHistoryFile> {
            val root = File(sqlHistoryDirPath(homeDir))
            if (!root.isDirectory) {
                return emptyList()
            }
            return root.listFiles()
                .orEmpty()
                .filter { it.isDirectory }
                .flatMap { firstLevelDir ->
                    val children = firstLevelDir.listFiles().orEmpty()
                    val legacyItems = children
                        .filter { it.isFile && DATE_FILE_NAME.matches(it.name) }
                        .map {
                            SqlHistoryFile(
                                projectName = null,
                                applicationName = firstLevelDir.name,
                                date = it.name.removeSuffix(".sql"),
                                file = it,
                            )
                        }
                    val projectScopedItems = children
                        .filter { it.isDirectory }
                        .flatMap { applicationDir ->
                            applicationDir.listFiles()
                                .orEmpty()
                                .filter { it.isFile && DATE_FILE_NAME.matches(it.name) }
                                .map {
                                    SqlHistoryFile(
                                        projectName = firstLevelDir.name,
                                        applicationName = applicationDir.name,
                                        date = it.name.removeSuffix(".sql"),
                                        file = it,
                                    )
                                }
                        }
                    legacyItems + projectScopedItems
                }
                .sortedWith(
                    compareByDescending<SqlHistoryFile> { it.date }
                        .thenBy { it.projectName.orEmpty() }
                        .thenBy { it.applicationName }
                )
        }

        fun buildFilePath(homeDir: String, applicationName: String, date: String): String {
            val safeApplicationName = applicationName
                .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
                .replace(Regex("-+"), "-")
                .trim('-', '.', '_')
                .ifBlank { "application" }
            return FileUtilRt.toSystemIndependentName(
                File(File(sqlHistoryDirPath(homeDir), safeApplicationName), "$date.sql").absolutePath
            )
        }

        fun buildFilePath(
            homeDir: String,
            projectName: String?,
            projectPathHash: String?,
            applicationName: String,
            date: String,
        ): String {
            val safeApplicationName = safeName(applicationName, "application")
            if (projectName.isNullOrBlank() || projectPathHash.isNullOrBlank()) {
                return buildFilePath(homeDir, applicationName, date)
            }
            val safeProjectName = safeName("${projectName}-${projectPathHash}", "project")
            return FileUtilRt.toSystemIndependentName(
                File(File(File(sqlHistoryDirPath(homeDir), safeProjectName), safeApplicationName), "$date.sql").absolutePath
            )
        }

        fun sqlHistoryDirPath(homeDir: String = System.getProperty("user.home")): String =
            FileUtilRt.toSystemIndependentName(homeDir).removeSuffix("/") + SQL_HISTORY_DIR

        private fun safeName(value: String, defaultValue: String): String =
            value
                .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
                .replace(Regex("-+"), "-")
                .trim('-', '.', '_')
                .ifBlank { defaultValue }

        private const val SQL_HISTORY_DIR = "/.debugTools/sql"
    }
}
