package io.github.future0923.debug.tools.idea.state

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState

/**
 * 校验 Groovy 控制台文件和连接的绑定只保存在当前 Project 运行态。
 */
class ProjectStateGroovyConsoleTest : BasePlatformTestCase() {

    fun testBindAndResolveGroovyConsoleConnection() {
        val projectState = ProjectState.getInstance(project)
        val filePath = "/scratch/debug-tools-plugins/groovy/SpringBootMybatis.groovy"

        projectState.bindGroovyConsoleConnection(filePath, "connection-a")

        assertEquals("connection-a", projectState.getGroovyConsoleConnectionId(filePath))
    }

    fun testSetRunContextNotifiesRunContextListeners() {
        val projectState = ProjectState.getInstance(project)
        var notifyCount = 0
        val disposable = projectState.addRunContextListener {
            notifyCount++
        }

        try {
            projectState.setRunContext(
                "80292",
                ProjectState.RunContext(
                    mainClassName = "com.estate.biz.kingdee.KingdeeApplication",
                    configurationName = "KingdeeApplication",
                    configurationModuleName = null,
                    mainClassModuleName = "business-kingdee",
                    projectName = "platform4",
                )
            )

            assertEquals(1, notifyCount)
        } finally {
            disposable.dispose()
            projectState.removeRunContext("80292")
        }
    }

    fun testNewConnectionDoesNotCopyGlobalHeaders() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val previousGlobalHeaders = settingState.globalHeader.toMap()
        settingState.globalHeader.clear()
        settingState.globalHeader["satoken"] = "global-token"

        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "demo.DemoApplication",
            pid = "12345",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )

        try {
            assertTrue(info.headerMap.isEmpty())
        } finally {
            info.client.stop()
            settingState.globalHeader.clear()
            settingState.globalHeader.putAll(previousGlobalHeaders)
        }
    }
}
