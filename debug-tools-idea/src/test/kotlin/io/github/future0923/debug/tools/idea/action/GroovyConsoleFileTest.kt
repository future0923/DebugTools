package io.github.future0923.debug.tools.idea.action

import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * 校验 Groovy 控制台文件名只承载可读服务名，不混入连接路由数据。
 */
class GroovyConsoleFileTest : BasePlatformTestCase() {

    fun testConnectionFileNameUsesOnlyApplicationShortName() {
        val fileName = GroovyConsoleFile.fileName("Demo Application")

        assertEquals("Demo-Application.groovy", fileName)
    }

    fun testConnectionFileNameUsesAttachPanelShortName() {
        val fileName = GroovyConsoleFile.fileName("SpringBootMybatis")

        assertEquals("SpringBootMybatis.groovy", fileName)
    }

    fun testConnectionFileNameKeepsChineseServiceNameReadable() {
        val fileName = GroovyConsoleFile.fileName("订单服务/order-service")

        assertEquals("订单服务-order-service.groovy", fileName)
    }

    fun testConnectionRelativePathUsesApplicationShortNameOnly() {
        val relativePath = GroovyConsoleFile.relativePath(
            "groovy/console.groovy",
            "order-service"
        )

        assertEquals("groovy/order-service.groovy", relativePath)
    }

    fun testDisplayHeaderShowsConnectionOnly() {
        val content = GroovyConsoleFile.contentWithDisplayHeader("return 1", "connection-a")

        assertTrue(content.startsWith("// DebugTools-Connection-Id: connection-a"))
        assertTrue(content.endsWith("return 1"))
    }

    fun testDisplayHeaderShowsRemarkWhenPresent() {
        val content = GroovyConsoleFile.contentWithDisplayHeader("return 1", "connection-a", "本地订单服务")

        assertTrue(content.contains("// DebugTools-Connection-Remark: 本地订单服务"))
    }

    fun testParseConnectionIdFromDisplayHeader() {
        val content = GroovyConsoleFile.contentWithDisplayHeader("return 1", "connection-a", "本地订单服务")

        assertEquals("connection-a", GroovyConsoleFile.parseConnectionId(content))
    }

    fun testParseConnectionIdIgnoresBlankHeader() {
        val content = "// DebugTools-Connection-Id:   \n\nreturn 1"

        assertNull(GroovyConsoleFile.parseConnectionId(content))
    }

}
