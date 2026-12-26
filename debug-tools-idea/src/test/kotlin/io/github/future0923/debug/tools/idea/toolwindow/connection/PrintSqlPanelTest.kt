package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.base.enums.PrintSqlType
import io.github.future0923.debug.tools.idea.state.ProjectState

/**
 * 校验 SQL 打印模式切换通知中展示连接应用短名。
 */
class PrintSqlPanelTest : BasePlatformTestCase() {

    fun testChangeNotificationContentContainsShortApplicationName() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "io.github.demo.order.OrderApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )
        projectState.upsertConnectionInfo(info)

        try {
            assertEquals(
                "OrderApplication change print sql type to Pretty",
                PrintSqlPanel.changeNotificationContent(project, "demo-connection", PrintSqlType.PRETTY),
            )
        } finally {
            projectState.removeConnectionInfo(info.connectionId)
        }
    }
}
