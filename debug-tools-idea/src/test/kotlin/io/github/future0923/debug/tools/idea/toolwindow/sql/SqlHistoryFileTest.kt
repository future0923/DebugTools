package io.github.future0923.debug.tools.idea.toolwindow.sql

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.io.File
import java.nio.file.Files

/**
 * 校验 SQL 历史文件按应用和日期组织，并能被 ToolWindow 列表识别。
 */
class SqlHistoryFileTest : BasePlatformTestCase() {

    fun testLoadsApplicationAndDateFromSqlHistoryDirectory() {
        val homeDir = Files.createTempDirectory("debug-tools-home").toString()
        val sqlFile = File(homeDir, ".debugTools/sql/order-service/2026-05-14.sql")
        sqlFile.parentFile.mkdirs()
        sqlFile.writeText("select 1;", Charsets.UTF_8)

        val items = SqlHistoryFile.load(homeDir)

        assertEquals(listOf("order-service"), items.map { it.applicationName })
        assertEquals(listOf("2026-05-14"), items.map { it.date })
        assertEquals(sqlFile.absolutePath, items.single().file.absolutePath)
    }

    fun testLoadsProjectScopedMainClassHistoryDirectory() {
        val homeDir = Files.createTempDirectory("debug-tools-home").toString()
        val sqlFile = File(homeDir, ".debugTools/sql/order-service-a8f31c2b/com.foo.OrderApplication/2026-05-14.sql")
        sqlFile.parentFile.mkdirs()
        sqlFile.writeText("select 1;", Charsets.UTF_8)

        val items = SqlHistoryFile.load(homeDir)

        assertEquals(listOf("order-service-a8f31c2b"), items.map { it.projectName })
        assertEquals(listOf("com.foo.OrderApplication"), items.map { it.applicationName })
        assertEquals(listOf("2026-05-14"), items.map { it.date })
        assertEquals(sqlFile.absolutePath, items.single().file.absolutePath)
    }

    fun testIgnoresFilesThatAreNotDatedSqlFiles() {
        val homeDir = Files.createTempDirectory("debug-tools-home").toString()
        File(homeDir, ".debugTools/sql/order-service/readme.txt").apply {
            parentFile.mkdirs()
            writeText("ignore", Charsets.UTF_8)
        }
        File(homeDir, ".debugTools/sql/order-service/latest.sql").apply {
            parentFile.mkdirs()
            writeText("ignore", Charsets.UTF_8)
        }

        val items = SqlHistoryFile.load(homeDir)

        assertTrue(items.isEmpty())
    }

    fun testBuildsSqlHistoryPathFromApplicationAndDate() {
        val homeDir = Files.createTempDirectory("debug-tools-home").toString()
        val path = SqlHistoryFile.buildFilePath(homeDir, "order service", "2026-05-14")

        assertTrue(path.endsWith("/.debugTools/sql/order-service/2026-05-14.sql"))
    }

    fun testBuildsProjectScopedSqlHistoryPathFromProjectAndMainClass() {
        val homeDir = Files.createTempDirectory("debug-tools-home").toString()
        val path = SqlHistoryFile.buildFilePath(
            homeDir = homeDir,
            projectName = "order service",
            projectPathHash = "a8f31c2b",
            applicationName = "com.foo.OrderApplication",
            date = "2026-05-14",
        )

        assertTrue(path.endsWith("/.debugTools/sql/order-service-a8f31c2b/com.foo.OrderApplication/2026-05-14.sql"))
    }
}
