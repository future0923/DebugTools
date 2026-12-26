package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.SearchTextField
import io.github.future0923.debug.tools.common.protocal.packet.request.ServerCloseRequestPacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.socket.ClientConnectState
import io.github.future0923.debug.tools.idea.client.socket.DebugToolsTcpClient
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.DebugToolsLanguageListener
import io.github.future0923.debug.tools.idea.setting.LanguageSetting
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.DebugToolsToolWindowPanel
import io.netty.channel.embedded.EmbeddedChannel
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.Box
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTabbedPane

/**
 * 校验连接管理页工具栏的动作组织，避免后续入口调整时退回零散 Swing 按钮。
 */
class ConnectionManagementPanelTest : BasePlatformTestCase() {

    fun testToolWindowNavigationAndContentStartNearTop() {
        val panel = DebugToolsToolWindowPanel(project)
        try {
            val navigationPanel = findComponentByName(panel, "debug-tools-page-navigation-panel")
            val contentPanel = findComponentByName(panel, "debug-tools-content-panel")

            assertEquals(4, navigationPanel.border.getBorderInsets(navigationPanel).top)
            assertEquals(4, contentPanel.border.getBorderInsets(contentPanel).top)
            assertEquals(4, contentPanel.border.getBorderInsets(contentPanel).left)
        } finally {
            panel.dispose()
        }
    }

    fun testToolWindowNavigationRefreshesAfterLanguageChange() {
        val state = DebugToolsGlobalSettingState.getInstance()
        val originalLanguage = state.language
        state.language = LanguageSetting.ENGLISH
        val panel = DebugToolsToolWindowPanel(project)
        try {
            val toolbar = findComponentByName(panel, "debug-tools-page-toolbar")
            assertEquals("Connection", pageActionText(toolbar, "connect"))

            state.language = LanguageSetting.CHINESE
            com.intellij.openapi.application.ApplicationManager.getApplication().messageBus
                .syncPublisher(DebugToolsLanguageListener.TOPIC)
                .languageChanged()

            val refreshedToolbar = findComponentByName(panel, "debug-tools-page-toolbar")
            assertEquals("连接管理", pageActionText(refreshedToolbar, "connect"))
        } finally {
            state.language = originalLanguage
            panel.dispose()
        }
    }

    fun testToolbarAndSearchUseCompactVerticalSpacing() {
        val panel = ConnectionManagementPanel(project)
        try {
            val toolbarPanel = findComponentByName(panel, "connection-toolbar-panel")
            val searchRow = findComponentByName(toolbarPanel, "connection-search-row")
            val searchField = findComponentByType(toolbarPanel, SearchTextField::class.java)
            toolbarPanel.size = Dimension(600, 120)
            toolbarPanel.doLayout()

            val searchGap = toolbarPanel.components
                .filterIsInstance<Box.Filler>()
                .first()
                .preferredSize
                .height

            assertEquals(4, searchGap)
            assertEquals(searchField.preferredSize.height, searchRow.maximumSize.height)
        } finally {
            panel.dispose()
        }
    }

    fun testSearchRowCanExpandWithToolWindowWidth() {
        val panel = ConnectionManagementPanel(project)
        try {
            val toolbarPanel = findComponentByName(panel, "connection-toolbar-panel")
            val searchRow = findComponentByName(toolbarPanel, "connection-search-row")
            val searchField = findComponentByType(toolbarPanel, SearchTextField::class.java)

            assertTrue(searchField.preferredSize.width < searchRow.maximumSize.width)
            assertEquals(searchField.preferredSize.height, searchRow.maximumSize.height)
        } finally {
            panel.dispose()
        }
    }

    fun testToolbarAndSearchStartAtSameLeftEdge() {
        val panel = ConnectionManagementPanel(project)
        try {
            val toolbarPanel = findComponentByName(panel, "connection-toolbar-panel")
            val toolbarRow = findComponentByName(toolbarPanel, "connection-toolbar-row")
            val searchRow = findComponentByName(toolbarPanel, "connection-search-row")
            val topActionToolbar = findComponentByName(toolbarPanel, "connection-top-action-toolbar")

            assertSame(toolbarRow, toolbarPanel.components[0])
            assertEquals(0, toolbarRow.border.getBorderInsets(toolbarRow).left)
            assertEquals(0, searchRow.border?.getBorderInsets(searchRow)?.left ?: 0)
            toolbarRow.size = Dimension(600, 28)
            layoutRecursively(toolbarRow)
            assertEquals(0, toolbarRow.x)
            assertEquals(0, searchRow.x)
            assertTrue(topActionToolbar.x <= 0)
        } finally {
            panel.dispose()
        }
    }

    fun testTopToolbarPlacesClearCacheHelpJoinGroupAndAppreciationInOrder() {
        val panel = ConnectionManagementPanel(project)
        try {
            val toolbar = findComponentByName(panel, "connection-top-action-toolbar")
            val actionNames = (toolbar.getClientProperty("connection-top-action-classes") as List<*>)
                .map { it.toString().substringAfterLast('.').substringAfterLast('$') }

            assertEquals(
                listOf(
                    "AttachAction",
                    "ConnectAction",
                    "K8sConnectAction",
                    "GlobalHeaderAction",
                    "ClearCacheAction",
                    "HelpAction",
                    "JoinGroupAction",
                    "AppreciationAction",
                ),
                actionNames
            )
        } finally {
            panel.dispose()
        }
    }

    fun testJoinGroupDialogShowsWechatDocumentEntryAndQqQrCode() {
        assertNotNull(JoinGroupDialog::class.java.getResource("/icon/group/qq_group.png"))
        val dialog = JoinGroupDialog(project)
        try {
            // 无窗口的测试环境不创建 rootPane，沿用弹窗测试直接构建中心面板的方式。
            val centerPanel = dialog.javaClass.getDeclaredMethod("createCenterPanel").run {
                isAccessible = true
                invoke(dialog) as JComponent
            }
            val tabs = findComponentByName(centerPanel, JoinGroupDialog.GROUP_TABS_NAME) as JTabbedPane
            assertEquals(2, tabs.tabCount)
            assertEquals(DebugToolsBundle.message("toolwindow.connection.join.group.wechat"), tabs.getTitleAt(0))
            assertEquals(DebugToolsBundle.message("toolwindow.connection.join.group.qq"), tabs.getTitleAt(1))
            val wechatPanel = tabs.getComponentAt(0) as JComponent
            val openDocumentButton = findComponentByType(wechatPanel, javax.swing.JButton::class.java)
            assertEquals(DebugToolsBundle.message("toolwindow.connection.join.group.wechat.open"), openDocumentButton.text)
            assertTrue(allLabels(wechatPanel).any {
                it.text == DebugToolsBundle.message("toolwindow.connection.join.group.wechat.description")
            })
            assertTrue(allLabels(tabs.getComponentAt(1) as JComponent).any { it.icon != null })
        } finally {
            dialog.close(DialogWrapper.CANCEL_EXIT_CODE)
        }
    }

    fun testTopToolbarActionsUpdateOnBackgroundThread() {
        val panel = ConnectionManagementPanel(project)
        try {
            topToolbarActions(panel).forEach { action ->
                assertEquals(ActionUpdateThread.BGT, action.actionUpdateThread)
            }
        } finally {
            panel.dispose()
        }
    }

    fun testTopToolbarActionsRefreshAfterLanguageChange() {
        val state = DebugToolsGlobalSettingState.getInstance()
        val originalLanguage = state.language
        state.language = LanguageSetting.ENGLISH
        val panel = ConnectionManagementPanel(project)
        try {
            assertEquals("Attach", topToolbarActionTexts(panel).first())

            state.language = LanguageSetting.CHINESE
            panel.refreshBundle()

            val refreshedTexts = topToolbarActionTexts(panel)
            assertEquals("附着", refreshedTexts[0])
            assertEquals(DebugToolsBundle.message("action.connect"), refreshedTexts[1])
            assertEquals(DebugToolsBundle.message("action.tool.clear.cache.text"), refreshedTexts[4])
        } finally {
            state.language = originalLanguage
            panel.dispose()
        }
    }

    fun testConnectActionCreatesResizablePopupLikeAttachPopup() {
        val source = java.io.File(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/toolwindow/connection/ConnectAction.kt"
        ).readText()

        assertTrue(source.contains("createComponentPopupBuilder(connectServerMenu, connectServerMenu.searchField)"))
        assertTrue(source.contains(".setResizable(true)"))
    }

    fun testConnectServerMenuAppliesDefaultEndpointWhenFieldsAreEmpty() {
        var capturedHost: String? = null
        var capturedTcpPort: Int? = null
        var capturedHttpPort: Int? = null
        var capturedRemark: String? = "unchanged"
        val menu = ConnectServerMenu(
            project = project,
            attachRemote = { host, tcpPort, httpPort, remark ->
                capturedHost = host
                capturedTcpPort = tcpPort
                capturedHttpPort = httpPort
                capturedRemark = remark
            },
        )

        menu.newButton.doClick()
        menu.applyButton.doClick()

        assertEquals("127.0.0.1", capturedHost)
        assertEquals(12345, capturedTcpPort)
        assertEquals(22222, capturedHttpPort)
        assertNull(capturedRemark)
    }

    fun testAppreciationDialogShowsBundleMessageAndPaymentTabs() {
        val dialog = AppreciationDialog(project)
        val centerPanel = dialog.javaClass.getDeclaredMethod("createCenterPanel").run {
            isAccessible = true
            invoke(dialog) as JComponent
        }
        try {
            assertEquals(DebugToolsBundle.message("toolwindow.connection.appreciation.title"), dialog.title)
            assertTrue(
                allLabels(centerPanel).any {
                    it.text == DebugToolsBundle.message("toolwindow.connection.appreciation.message")
                }
            )

            val tabs = findComponentByType(centerPanel, JTabbedPane::class.java)
            assertEquals(DebugToolsBundle.message("toolwindow.connection.appreciation.wechat"), tabs.getTitleAt(0))
            assertEquals(DebugToolsBundle.message("toolwindow.connection.appreciation.alipay"), tabs.getTitleAt(1))
            assertNotNull(AppreciationDialog::class.java.getResource("/icon/reward/wechat.jpg"))
            assertNotNull(AppreciationDialog::class.java.getResource("/icon/reward/alipay.jpg"))
        } finally {
            dialog.close(DialogWrapper.CANCEL_EXIT_CODE)
        }
    }

    fun testAppreciationDialogKeepsPaymentImagePanelTightAroundImage() {
        val dialog = AppreciationDialog(project)
        val centerPanel = dialog.javaClass.getDeclaredMethod("createCenterPanel").run {
            isAccessible = true
            invoke(dialog) as JComponent
        }
        try {
            val tabs = findComponentByType(centerPanel, JTabbedPane::class.java)
            val qrPanel = tabs.getComponentAt(0) as JPanel
            val qrLabel = findComponentByType(qrPanel, JLabel::class.java)

            assertEquals(309, qrLabel.preferredSize.width)
            assertEquals(420, qrLabel.preferredSize.height)
            assertEquals(333, qrPanel.preferredSize.width)
            assertEquals(444, qrPanel.preferredSize.height)
        } finally {
            dialog.close(DialogWrapper.CANCEL_EXIT_CODE)
        }
    }

    fun testConnectionCardActionsUseActionToolbar() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "DemoApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )
        projectState.upsertConnectionInfo(info)

        val panel = ConnectionManagementPanel(project)
        try {
            val toolbar = findComponentByName(panel, "connection-card-action-toolbar")
            val actionNames = (toolbar.getClientProperty("connection-card-action-classes") as List<*>)
                .map { it.toString().substringAfterLast('.').substringAfterLast('$') }

            assertEquals(
                listOf(
                    "RemarkEditAction",
                    "ProjectHeaderAction",
                    "ReconnectSessionAction",
                    "MoreConnectionActions",
                ),
                actionNames
            )
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(info.connectionId)
        }
    }

    fun testMoreConnectionActionsContainSqlHistoryHotDeploymentAndDeleteLast() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "DemoApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )
        projectState.upsertConnectionInfo(info)
        val openedSqlHistory = mutableListOf<String>()

        val panel = ConnectionManagementPanel(project) { applicationName ->
            openedSqlHistory.add(applicationName)
        }
        try {
            val moreAction = activeCardActions(panel)
                .first { it::class.java.simpleName == "MoreConnectionActions" }
            val children = moreAction.javaClass.getDeclaredField("childActionsForTest").run {
                isAccessible = true
                @Suppress("UNCHECKED_CAST")
                get(moreAction) as List<com.intellij.openapi.actionSystem.AnAction>
            }
            val childNames = children.map { it::class.java.simpleName }

            assertEquals(
                listOf("SqlHistoryAction", "GroovyConsoleAction", "HotDeploymentAction", "DeleteConnectionAction"),
                childNames,
            )

            children.first().actionPerformed(
                com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
                    children.first(),
                    null,
                    "test",
                    com.intellij.openapi.actionSystem.DataContext.EMPTY_CONTEXT,
                )
            )

            assertEquals(listOf("DemoApplication"), openedSqlHistory)
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(info.connectionId)
        }
    }

    fun testDeleteConnectionActionRemovesCurrentConnection() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "DemoApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )
        projectState.upsertConnectionInfo(info)

        val deleteAction = DeleteConnectionAction(
            project = project,
            connectionId = info.connectionId,
            title = "DemoApplication",
            confirmDelete = { _, _ -> true },
        )
        try {
            deleteAction.actionPerformed(
                com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
                    deleteAction,
                    null,
                    "test",
                    com.intellij.openapi.actionSystem.DataContext.EMPTY_CONTEXT,
                )
            )

            assertNull(projectState.getConnectionInfo(info.connectionId))
        } finally {
            projectState.removeConnectionInfo(info.connectionId)
        }
    }

    fun testDeleteActiveConnectionSendsServerCloseBeforeRemovingConnection() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "DemoApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )
        val channel = EmbeddedChannel()
        setClientChannel(info.client, channel)
        setClientState(info.client, ClientConnectState.CONNECTED)
        projectState.upsertConnectionInfo(info)

        val deleteAction = DeleteConnectionAction(
            project = project,
            connectionId = info.connectionId,
            title = "DemoApplication",
            confirmDelete = { _, _ -> true },
        )
        try {
            deleteAction.actionPerformed(
                com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
                    deleteAction,
                    null,
                    "test",
                    com.intellij.openapi.actionSystem.DataContext.EMPTY_CONTEXT,
                )
            )

            assertTrue(channel.readOutbound<Any>() is ServerCloseRequestPacket)
            assertNull(projectState.getConnectionInfo(info.connectionId))
        } finally {
            projectState.removeConnectionInfo(info.connectionId)
            info.client.stop()
        }
    }

    fun testConnectionCardTitleUsesAttachShortName() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )
        projectState.upsertConnectionInfo(info)

        val panel = ConnectionManagementPanel(project)
        try {
            val titleLabel = findComponentByName(panel, "connection-title-label") as javax.swing.JLabel

            assertEquals("SpringBootMybatis", titleLabel.text)
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(info.connectionId)
        }
    }

    fun testConnectionCardTitleTooltipShowsApplicationModuleAndProject() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )
        projectState.setRunContext(
            "1001",
            ProjectState.RunContext(
                mainClassName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
                configurationName = "SpringBootMybatis",
                configurationModuleName = "debug-tools-test-spring-boot-mybatis",
                mainClassModuleName = null,
                projectName = "debug-tools",
            )
        )
        projectState.upsertConnectionInfo(info)

        val panel = ConnectionManagementPanel(project)
        try {
            val titleLabel = findComponentByName(panel, "connection-title-label") as javax.swing.JLabel
            val tooltip = titleLabel.toolTipText

            assertTrue(tooltip.startsWith("<html>"))
            assertTrue(tooltip.contains("io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis"))
            assertTrue(tooltip.contains(DebugToolsBundle.message("attach.server.module")))
            assertTrue(tooltip.contains("debug-tools-test-spring-boot-mybatis"))
            assertTrue(tooltip.contains(DebugToolsBundle.message("attach.server.project")))
            assertTrue(tooltip.contains("debug-tools"))
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(info.connectionId)
            projectState.removeRunContext("1001")
        }
    }

    fun testAttachShortNameKeepsJarFileName() {
        val displayName =
            "/Users/developer/Documents/debug-tools/debug-tools-test/debug-tools-test-spring-boot-mybatis-plus/target/debug-tools-test-spring-boot-mybatis-plus-5.0.0-alpha4.jar"

        assertEquals(
            "debug-tools-test-spring-boot-mybatis-plus-5.0.0-alpha4.jar",
            AttachServerPanel.processShortName(displayName),
        )
    }

    fun testAttachPresentableNameUsesShortNameWithoutDiagnosticSuffix() {
        val state = DebugToolsGlobalSettingState.getInstance()
        val originalLanguage = state.language
        state.language = LanguageSetting.CHINESE
        val descriptor = io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO(
            pid = "1001",
            displayName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            attachName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            configurationName = "SpringBootMybatis",
            moduleName = "debug-tools-test-spring-boot-mybatis",
            projectName = "debug-tools-test-spring-boot-mybatis",
        )

        try {
            assertEquals("SpringBootMybatis", AttachServerPanel.processPresentableName(descriptor))
            assertEquals(
                listOf("模块: debug-tools-test-spring-boot-mybatis", "项目: debug-tools-test-spring-boot-mybatis"),
                AttachServerPanel.processMetaItems(descriptor),
            )
            assertNull(AttachServerPanel.processConfigurationBadge(descriptor))
        } finally {
            state.language = originalLanguage
        }
    }

    fun testAttachConfigurationBadgeShowsOnlyWhenDifferentFromApplicationName() {
        val state = DebugToolsGlobalSettingState.getInstance()
        val originalLanguage = state.language
        state.language = LanguageSetting.CHINESE
        val descriptor = io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO(
            pid = "1001",
            displayName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            attachName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            configurationName = "Local Debug",
        )

        try {
            assertEquals("启动配置: Local Debug", AttachServerPanel.processConfigurationBadge(descriptor))
        } finally {
            state.language = originalLanguage
        }
    }

    fun testAttachDetailsWrapFullNameButKeepModuleAndProjectOnSingleRows() {
        val panel = AttachServerPanel(
            onRefresh = {},
            onAttach = {},
        )
        try {
            panel.showServers(
                listOf(
                    io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO(
                        pid = "1001",
                        displayName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
                        attachName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
                        configurationName = "Local Debug",
                        moduleName = "debug-tools-test-spring-boot-mybatis",
                        projectName = "debug-tools-test-spring-boot-mybatis",
                    )
                )
            )

            assertTrue(panel.detailPanel.layout is java.awt.GridBagLayout)
            assertEquals(
                "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
                panel.fullNameValue.text,
            )
            assertEquals("Local Debug", panel.configurationValue.text)
            assertEquals("debug-tools-test-spring-boot-mybatis", panel.moduleValue.text)
            assertEquals("debug-tools-test-spring-boot-mybatis", panel.projectValue.text)
            assertTrue(panel.fullNameValue.lineWrap)
            assertEquals(listOf(panel.fullNameValue), allTextAreas(panel.detailPanel))
            assertTrue(
                allLabels(panel.detailPanel)
                    .filter { it.foreground == com.intellij.ui.JBColor.GRAY }
                    .filter { it.text.endsWith(":") || it.text.endsWith("\uFF1A") }
                    .all { it.horizontalAlignment == JLabel.LEFT }
            )
        } finally {
            panel.removeAll()
        }
    }

    fun testAttachDetailsUseSingleLineHeightWhenFullNameFitsOneLine() {
        val panel = AttachServerPanel(
            onRefresh = {},
            onAttach = {},
        )
        try {
            panel.showServers(
                listOf(
                    io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO(
                        pid = "1001",
                        displayName = "com.estate.biz.kingdee.KingdeeApplication",
                        attachName = "com.estate.biz.kingdee.KingdeeApplication",
                        configurationName = "KingdeeApplication (1)",
                        moduleName = "business-kingdee",
                        projectName = "platform4",
                    )
                )
            )
            panel.size = Dimension(548, 430)
            layoutRecursively(panel)

            assertEquals("com.estate.biz.kingdee.KingdeeApplication", panel.fullNameValue.text)
            assertEquals(1, panel.fullNameValue.rows)
            assertTrue(
                "Single-line full name should not keep the old two-row text area height",
                panel.fullNameValue.height <= panel.configurationValue.height + 4,
            )
        } finally {
            panel.removeAll()
        }
    }

    fun testAttachDetailsHideEmptyModuleAndProjectRows() {
        val panel = AttachServerPanel(
            onRefresh = {},
            onAttach = {},
        )
        try {
            panel.showServers(
                listOf(
                    io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO(
                        pid = "1001",
                        displayName = "KingdeeApplication",
                        attachName = "KingdeeApplication",
                    )
                )
            )

            assertTrue(panel.detailPanel.isVisible)
            assertTrue(panel.fullNameValue.isVisible)
            assertFalse(panel.configurationValue.isVisible)
            assertFalse(panel.moduleValue.isVisible)
            assertFalse(panel.projectValue.isVisible)
            assertTrue(panel.preferredSize.height > 360)
        } finally {
            panel.removeAll()
        }
    }

    fun testAttachListRendererShowsTitleAndMetaBeforeHover() {
        val panel = AttachServerPanel(
            onRefresh = {},
            onAttach = {},
        )
        val descriptor = io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO(
            pid = "1001",
            displayName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            attachName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            moduleName = "debug-tools-test-spring-boot-mybatis",
            projectName = "debug-tools-test-spring-boot-mybatis",
        )
        try {
            panel.showServers(listOf(descriptor))
            val rendererComponent = panel.jvmList.cellRenderer.getListCellRendererComponent(
                panel.jvmList,
                descriptor,
                0,
                true,
                false,
            ) as JComponent
            val titleRow = findComponentByName(rendererComponent, "attach-server-title-row")
            val titleTexts = allLabels(titleRow).map { it.text }
            val rendererTexts = allLabels(rendererComponent).map { it.text }

            assertTrue(titleTexts.any { it == "1001" })
            assertTrue(titleTexts.any { it == "SpringBootMybatis" })
            assertTrue(rendererTexts.any { it.contains("debug-tools-test-spring-boot-mybatis") })
        } finally {
            panel.removeAll()
        }
    }

    fun testAttachListRendererShowsRunConfigurationAsGrayTagInTitleRow() {
        val state = DebugToolsGlobalSettingState.getInstance()
        val originalLanguage = state.language
        state.language = LanguageSetting.CHINESE
        val panel = AttachServerPanel(
            onRefresh = {},
            onAttach = {},
        )
        val descriptor = io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO(
            pid = "1001",
            displayName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            attachName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            configurationName = "Local Debug",
            moduleName = "debug-tools-test-spring-boot-mybatis",
            projectName = "debug-tools-test-spring-boot-mybatis",
        )
        try {
            panel.showServers(listOf(descriptor))
            val rendererComponent = panel.jvmList.cellRenderer.getListCellRendererComponent(
                panel.jvmList,
                descriptor,
                0,
                true,
                false,
            ) as JComponent
            val titleRow = findComponentByName(rendererComponent, "attach-server-title-row")
            val configTag = findComponentByName(titleRow, "attach-server-configuration-tag") as JLabel

            assertEquals("启动配置: Local Debug", configTag.text)
            assertTrue(configTag.isOpaque)
            assertTrue(configTag.background != rendererComponent.background)
            assertTrue(allLabels(titleRow).any { it.text == "1001" })
            assertTrue(allLabels(titleRow).any { it.text == "SpringBootMybatis" })
            assertFalse(allLabels(rendererComponent).any { it.text.contains("模块") && it.text.contains("启动配置") })
        } finally {
            state.language = originalLanguage
            panel.removeAll()
        }
    }

    fun testAttachListRendererCentersSingleLineWhenMetaIsMissing() {
        val panel = AttachServerPanel(
            onRefresh = {},
            onAttach = {},
        )
        val descriptor = io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO(
            pid = "1001",
            displayName = "org.codehaus.plexus.classworlds.launcher.Launcher",
            attachName = "org.codehaus.plexus.classworlds.launcher.Launcher",
        )
        val descriptorWithMeta = io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO(
            pid = "1002",
            displayName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            attachName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            moduleName = "debug-tools-test-spring-boot-mybatis",
            projectName = "debug-tools",
        )
        try {
            panel.showServers(listOf(descriptor))
            val rendererComponent = panel.jvmList.cellRenderer.getListCellRendererComponent(
                panel.jvmList,
                descriptor,
                0,
                true,
                false,
            ) as JPanel
            rendererComponent.size = Dimension(360, panel.jvmList.fixedCellHeight)
            layoutRecursively(rendererComponent)
            val titleRow = findComponentByName(rendererComponent, "attach-server-title-row")
            val titleTexts = allLabels(titleRow).map { it.text }
            val titleLabel = allLabels(titleRow).first { it.text == "Launcher" }

            assertSame(titleRow, (rendererComponent.layout as BorderLayout).getLayoutComponent(BorderLayout.CENTER))
            assertTrue(titleTexts.any { it == "1001" })
            assertTrue(titleTexts.any { it == "Launcher" })
            assertEquals(JLabel.CENTER, titleLabel.verticalAlignment)
            assertFalse(allLabels(rendererComponent).any { it.text.contains("Module") || it.text.contains("模块") })

            val singleLineTitleX = titleRow.x
            val rendererComponentWithMeta = panel.jvmList.cellRenderer.getListCellRendererComponent(
                panel.jvmList,
                descriptorWithMeta,
                1,
                true,
                false,
            ) as JPanel
            rendererComponentWithMeta.size = Dimension(360, panel.jvmList.fixedCellHeight)
            layoutRecursively(rendererComponentWithMeta)
            val titleRowWithMeta = findComponentByName(rendererComponentWithMeta, "attach-server-title-row")

            assertSame(
                titleRowWithMeta,
                (rendererComponentWithMeta.layout as BorderLayout).getLayoutComponent(BorderLayout.NORTH),
            )
            assertEquals(
                "Single-line PID should start at the same x as rows that show metadata below",
                singleLineTitleX,
                titleRowWithMeta.x,
            )
        } finally {
            panel.removeAll()
        }
    }

    fun testAttachPopupRunContextRefreshEntersEdtBeforeReloadingList() {
        val source = java.io.File(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/toolwindow/connection/AttachServerPopup.kt"
        ).readText()
        val subscribeBody = source.substringAfter("private fun subscribeRunContextUpdates()")
            .substringBefore("private fun disposeRunContextListener()")

        assertTrue(subscribeBody.contains("addRunContextListener"))
        assertTrue(subscribeBody.contains("ApplicationManager.getApplication().invokeLater"))
        assertTrue(subscribeBody.indexOf("invokeLater") < subscribeBody.indexOf("loadVmAsync(project)"))
    }

    fun testConnectionCardTitleTooltipUsesFullApplicationName() {
        val projectState = ProjectState.getInstance(project)
        val fullApplicationName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis"
        val info = projectState.createConnectionInfo(
            applicationName = fullApplicationName,
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        ).apply {
            remark = "本地"
        }
        projectState.upsertConnectionInfo(info)

        val panel = ConnectionManagementPanel(project)
        try {
            val titleLabel = findComponentByName(panel, "connection-title-label") as javax.swing.JLabel

            assertEquals("本地 (SpringBootMybatis)", titleLabel.text)
            assertEquals("<html>$fullApplicationName</html>", titleLabel.toolTipText)
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(info.connectionId)
        }
    }

    fun testConnectionDetailLabelsUseBundleTextAndFitPreferredWidth() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "DemoApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )
        projectState.upsertConnectionInfo(info)

        val panel = ConnectionManagementPanel(project)
        try {
            val labels = allLabels(panel)
                .filter { it.foreground == com.intellij.ui.JBColor.GRAY }
                .associateBy { it.text }

            listOf(
                DebugToolsBundle.message("toolwindow.connection.detail.classloader"),
                DebugToolsBundle.message("toolwindow.connection.detail.sql"),
                DebugToolsBundle.message("toolwindow.connection.detail.method.script"),
                DebugToolsBundle.message("toolwindow.connection.detail.header"),
            ).forEach { text ->
                val label = labels[text] ?: error("Label `$text` not found")
                assertTrue(
                    "Label `$text` preferred width should fit its text",
                    label.preferredSize.width >= label.getFontMetrics(label.font).stringWidth(text),
                )
            }
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(info.connectionId)
        }
    }

    fun testRemarkEditorShowsSaveAndCancelButtons() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "DemoApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
            connectionId = "demo-connection",
        )
        projectState.upsertConnectionInfo(info)

        val panel = ConnectionManagementPanel(project)
        try {
            val titlePanel = findComponentByName(panel, "connection-title-panel")
            clickAction(activeCardActions(panel).single { it.javaClass.simpleName == "RemarkEditAction" })
            val editor = findComponentByName(titlePanel, "connection-remark-editor") as javax.swing.JTextField
            val toolbar = findComponentByName(titlePanel, "connection-remark-action-toolbar")
            val actionNames = (toolbar.getClientProperty("connection-remark-action-classes") as List<*>)
                .map { it.toString().substringAfterLast('.').substringAfterLast('$') }

            editor.text = "local"
            clickRemarkAction(panel, "SaveRemarkAction")

            assertEquals(listOf("SaveRemarkAction", "CancelRemarkAction"), actionNames)
            assertEquals("local", projectState.getConnectionInfo(info.connectionId)?.remark)
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(info.connectionId)
        }
    }

    /**
     * 递归查找 Swing 组件，测试只关心连接页对外打出的稳定 name。
     */
    private fun findComponentByName(component: JComponent, name: String): JComponent {
        if (component.name == name) {
            return component
        }
        for (child in component.components) {
            if (child is JComponent) {
                val found = runCatching { findComponentByName(child, name) }.getOrNull()
                if (found != null) {
                    return found
                }
            }
        }
        error("Component `$name` not found")
    }

    private fun <T : JComponent> findComponentByType(component: JComponent, type: Class<T>): T {
        if (type.isInstance(component)) {
            return type.cast(component)
        }
        for (child in component.components) {
            if (child is JComponent) {
                val found = runCatching { findComponentByType(child, type) }.getOrNull()
                if (found != null) {
                    return found
                }
            }
        }
        error("Component of type `${type.simpleName}` not found")
    }

    private fun layoutRecursively(component: java.awt.Component) {
        component.doLayout()
        if (component is java.awt.Container) {
            component.components.forEach(::layoutRecursively)
        }
    }

    private fun allLabels(component: JComponent): List<JLabel> {
        val labels = mutableListOf<JLabel>()
        if (component is JLabel) {
            labels.add(component)
        }
        for (child in component.components) {
            if (child is JComponent) {
                labels.addAll(allLabels(child))
            }
        }
        return labels
    }

    private fun allTextAreas(component: JComponent): List<javax.swing.JTextArea> {
        val textAreas = mutableListOf<javax.swing.JTextArea>()
        if (component is javax.swing.JTextArea) {
            textAreas.add(component)
        }
        for (child in component.components) {
            if (child is JComponent) {
                textAreas.addAll(allTextAreas(child))
            }
        }
        return textAreas
    }

    private fun clickRemarkAction(panel: ConnectionManagementPanel, simpleName: String) {
        val field = ConnectionManagementPanel::class.java.getDeclaredField("activeRemarkActions").apply {
            isAccessible = true
        }
        val actions = field.get(panel) as List<*>
        val action = actions.first { it!!::class.java.simpleName == simpleName }
            as com.intellij.openapi.actionSystem.AnAction
        clickAction(action)
    }

    private fun clickAction(action: com.intellij.openapi.actionSystem.AnAction) {
        action.actionPerformed(
            com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
                action,
                null,
                "test",
                com.intellij.openapi.actionSystem.DataContext.EMPTY_CONTEXT,
            )
        )
    }

    private fun activeCardActions(panel: ConnectionManagementPanel): List<com.intellij.openapi.actionSystem.AnAction> {
        val field = ConnectionManagementPanel::class.java.getDeclaredField("activeCardActions").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        return field.get(panel) as List<com.intellij.openapi.actionSystem.AnAction>
    }

    private fun topToolbarActions(panel: ConnectionManagementPanel): List<com.intellij.openapi.actionSystem.AnAction> {
        val toolbar = findComponentByName(panel, "connection-top-action-toolbar")
        @Suppress("UNCHECKED_CAST")
        return toolbar.getClientProperty("connection-top-action-objects") as List<com.intellij.openapi.actionSystem.AnAction>
    }

    private fun topToolbarActionTexts(panel: ConnectionManagementPanel): List<String?> {
        return topToolbarActions(panel).map { it.templatePresentation.text }
    }

    private fun moreChildActions(panel: ConnectionManagementPanel): List<com.intellij.openapi.actionSystem.AnAction> {
        val moreAction = activeCardActions(panel)
            .first { it::class.java.simpleName == "MoreConnectionActions" }
        val children = moreAction.javaClass.getDeclaredField("childActionsForTest").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        return children.get(moreAction) as List<com.intellij.openapi.actionSystem.AnAction>
    }

    private fun pageActionText(toolbar: JComponent, pageId: String): String {
        val actions = toolbar.getClientProperty("debug-tools-page-actions") as List<*>
        val action = actions.first { it!!::class.java.getDeclaredField("pageType").run {
            isAccessible = true
            get(it).toString().lowercase().replace("_", "-") == pageId
        } } as com.intellij.openapi.actionSystem.AnAction
        return action.templatePresentation.text
    }

    private fun setClientChannel(client: DebugToolsTcpClient, channel: EmbeddedChannel) {
        val field = client.javaClass.getDeclaredField("channel").apply {
            isAccessible = true
        }
        field.set(client, channel)
    }

    private fun setClientState(client: DebugToolsTcpClient, state: ClientConnectState) {
        val field = client.javaClass.getDeclaredField("state").apply {
            isAccessible = true
        }
        field.set(client, state)
    }
}
