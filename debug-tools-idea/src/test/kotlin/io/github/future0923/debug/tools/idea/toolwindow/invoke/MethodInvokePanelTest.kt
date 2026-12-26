package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.icons.AllIcons
import com.intellij.notification.Notification
import com.intellij.notification.NotificationsManager
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.ui.LanguageTextField
import com.intellij.ui.JBSplitter
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextArea
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.JBColor
import com.intellij.util.ui.UIUtil
import io.github.future0923.debug.tools.common.enums.PrintResultType
import io.github.future0923.debug.tools.common.enums.ResultClassType
import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.protocal.packet.Packet
import io.github.future0923.debug.tools.common.protocal.packet.request.RecoverRunTargetMethodResponseRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.request.RunTargetMethodRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamEventType
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.socket.ClientConnectState
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.RunStatus
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.HeaderSettingsChangedListener
import io.github.future0923.debug.tools.idea.setting.LanguageSetting
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpRequest
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpResponse
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpSender
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpFormDataTablePanel
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpFormDataValueType
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpParameterTablePanel
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpResponseBodyFormat
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpResponseBodyViewerMode
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpResponsePanel
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpRequestPanel
import io.github.future0923.debug.tools.idea.ui.combobox.ClassLoaderComboBox
import io.github.future0923.debug.tools.idea.ui.editor.JsonEditor
import io.github.future0923.debug.tools.idea.ui.editor.TextEditor
import io.github.future0923.debug.tools.idea.ui.editor.XmlBodyEditor
import io.github.future0923.debug.tools.idea.ui.main.MethodContextRunTargetSource
import io.github.future0923.debug.tools.idea.ui.main.QuickDebugRequestPanel
import io.github.future0923.debug.tools.idea.ui.main.ClassDataContext
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import io.github.future0923.debug.tools.idea.ui.main.StreamAggregatePathField
import io.github.future0923.debug.tools.idea.ui.main.StreamDefaultView
import io.github.future0923.debug.tools.idea.ui.tab.RunResult
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderDisplaySource
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTablePanel
import io.github.future0923.debug.tools.idea.ui.text.ExpandTextFieldPanel
import io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordStorageService
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.netty.channel.embedded.EmbeddedChannel
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Container
import java.awt.FlowLayout
import java.awt.GridLayout
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.JButton
import javax.swing.JRadioButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.JTabbedPane
import javax.swing.JTable
import javax.swing.SwingUtilities
import kotlin.io.path.readText

/**
 * 校验方法调用页的页内工具栏使用 IntelliJ ActionToolbar，避免退回到零散 Swing 按钮。
 */
class MethodInvokePanelTest : BasePlatformTestCase() {

    private lateinit var oldUserHome: String

    override fun setUp() {
        super.setUp()
        oldUserHome = System.getProperty("user.home")
        System.setProperty("user.home", Files.createTempDirectory("debug-tools-home").toString())
        DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled = true
        DebugToolsGlobalSettingState.getInstance().invokeRecordDeduplicateSameMethod = false
        DebugToolsGlobalSettingState.getInstance().invokeRecordDeduplicateSameParameter = false
    }

    override fun tearDown() {
        try {
            System.setProperty("user.home", oldUserHome)
        } finally {
            super.tearDown()
        }
    }

    fun testPageToolbarUsesActionGroupMetadata() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val toolbar = findComponentByName(panel, "method-page-toolbar")
            val actionClasses = toolbar.getClientProperty("method-page-action-classes") as List<*>

            assertEquals(
                listOf(
                    "io.github.future0923.debug.tools.idea.toolwindow.connection.AttachAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.invoke.LocateMethodAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.invoke.RefreshApplicationsAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.invoke.CopyRequestAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.invoke.CopyCurlAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.invoke.SaveRequestAction",
                ),
                actionClasses
            )
        } finally {
            panel.dispose()
        }
    }

    fun testPageToolbarIsPinnedToLeftSide() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val toolbar = findComponentByName(panel, "method-page-toolbar")
            val toolbarRow = toolbar.parent as JComponent

            assertTrue(toolbarRow.layout is BorderLayout)
            assertSame(toolbar, (toolbarRow.layout as BorderLayout).getLayoutComponent(BorderLayout.WEST))
        } finally {
            panel.dispose()
        }
    }

    fun testSessionToolbarActionTracksCurrentHostAndTransferState() {
        val service = MethodInvokeSessionService.getInstance(project)
        val session = service.createSession(createMethodDataContext(), MethodInvokeHostType.DIALOG)
        try {
            val transferAction = methodToolbarActions(session.panel).last()
            assertTrue(transferAction.javaClass.name.endsWith("TransferMethodInvokeHostAction"))

            var event = AnActionEvent.createFromAnAction(
                transferAction,
                null,
                "MethodInvokePanelTest",
                DataContext { null },
            )
            transferAction.update(event)
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.action.dock"), event.presentation.text)
            assertTrue(event.presentation.isEnabled)

            session.hostType = MethodInvokeHostType.TOOL_WINDOW
            session.transferring = true
            event = AnActionEvent.createFromAnAction(
                transferAction,
                null,
                "MethodInvokePanelTest",
                DataContext { null },
            )
            transferAction.update(event)
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.action.pop.out"), event.presentation.text)
            assertFalse(event.presentation.isEnabled)
        } finally {
            service.closeSession(session)
        }
    }

    fun testPageToolbarActionsRefreshAfterLanguageChange() {
        val state = DebugToolsGlobalSettingState.getInstance()
        val originalLanguage = state.language
        state.language = LanguageSetting.ENGLISH
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            assertEquals("Attach", methodToolbarActionTexts(panel).first())

            state.language = LanguageSetting.CHINESE
            panel.refreshBundle()

            val refreshedTexts = methodToolbarActionTexts(panel)
            assertEquals("附着", refreshedTexts[0])
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.action.locate"), refreshedTexts[1])
            assertEquals(DebugToolsBundle.message("action.refresh"), refreshedTexts[2])
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.action.copy"), refreshedTexts[3])
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.action.copy.curl"), refreshedTexts[4])
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.action.save"), refreshedTexts[5])
        } finally {
            state.language = originalLanguage
            panel.dispose()
        }
    }

    fun testCopyCurlActionIsOnlyVisibleForControllerMethod() {
        val plainPanel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val plainEvent = actionEvent(copyCurlAction(plainPanel))
            copyCurlAction(plainPanel).update(plainEvent)
            assertFalse(plainEvent.presentation.isVisible)
        } finally {
            plainPanel.dispose()
        }

        val controllerPanel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            waitForConvertButton(controllerPanel)
            val action = copyCurlAction(controllerPanel)
            val controllerEvent = actionEvent(action)
            action.update(controllerEvent)
            assertTrue(controllerEvent.presentation.isVisible)
            assertTrue(controllerEvent.presentation.isEnabled)
            assertEquals(16, action.templatePresentation.icon?.iconWidth)
            assertEquals(16, action.templatePresentation.icon?.iconHeight)
        } finally {
            controllerPanel.dispose()
        }
    }

    fun testCopyCurlActionBuildsCurrentControllerMethodRequest() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            waitForConvertButton(panel)
            val headerPanel = methodHeaderPanel(panel)
            headerPanel.addRowData("Authorization", "123")
            headerPanel.addRowData("X-Trace-Id", "header-tab-trace")
            setClipboardText("before-copy")
            val action = copyCurlAction(panel)
            action.actionPerformed(actionEvent(action))

            waitForCondition({ "cURL was not copied to clipboard" }) {
                clipboardText()?.contains("--url 'http://localhost:8080/demo/1001?dryRun=true'") == true
            }
            val curl = clipboardText().orEmpty()
            assertTrue(curl.contains("--request 'GET'"))
            assertTrue(curl.contains("--url 'http://localhost:8080/demo/1001?dryRun=true'"))
            assertTrue(curl.contains("--header 'Authorization: 123'"))
            assertTrue(curl.contains("--header 'X-Trace-Id: header-tab-trace'"))
            assertFalse(curl.contains("--header 'X-Trace-Id: trace-1'"))
            assertFalse(curl.contains("--data-raw"))
            assertTrue(
                projectNotifications().any {
                    it.content == DebugToolsBundle.message("toolwindow.invoke.action.copy.curl.success")
                }
            )
        } finally {
            panel.dispose()
        }
    }

    fun testCopyCurlActionUsesCurrentHttpViewTarget() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_HOST_FIELD_NAME) != null
            }
            val hostField = findComponentByName(panel, MethodInvokePanel.HTTP_HOST_FIELD_NAME) as LanguageTextField
            val portSpinner = findComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) as JSpinner
            setLanguageText(hostField, "api.example.test")
            portSpinner.value = 9443

            setClipboardText("before-http-copy")
            val action = copyCurlAction(panel)
            action.actionPerformed(actionEvent(action))

            waitForCondition({ "HTTP view cURL did not use current target" }) {
                clipboardText()?.contains("--url 'http://api.example.test:9443/demo/1001?dryRun=true'") == true
            }
        } finally {
            panel.dispose()
        }
    }

    fun testInvalidMethodJsonKeepsPreviousResultAndAllowsImmediateRetry() {
        val state = ProjectState.getInstance(project)
        val info = state.createConnectionInfo("demo.App", "pid", "127.0.0.1", 12345)
        val channel = EmbeddedChannel()
        setClientChannel(info.client, channel)
        state.upsertConnectionInfo(info)
        val method = createMethodDataContext()
        val panel = MethodInvokePanel(project, method)
        try {
            info.client.javaClass.getDeclaredField("state").apply {
                isAccessible = true
                set(info.client, ClientConnectState.CONNECTED)
            }
            val form = findComponentByType(panel, QuickDebugRequestPanel::class.java)
            val button = findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton
            panel.showResponse(createResponsePacket(), info.connectionId)
            val previous = findComponentByName(panel, "method-response-result-panel")
            val settings = DebugToolsGlobalSettingState.getInstance()
            val cached = settings.getMethodParamCache(method.cacheKey).paramContent
            val invalid = """{"name":{"content":{"criteria":{8}}}}"""
            form.editor.setRawText(invalid)
            button.doClick()

            assertTrue(button.isEnabled)
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.request.run"), button.toolTipText)
            assertSame(previous, findComponentByName(panel, "method-response-result-panel"))
            assertEquals(invalid, form.editor.text)
            assertEquals(cached, settings.getMethodParamCache(method.cacheKey).paramContent)
            assertTrue(projectNotifications().any { it.content.contains("JSON") && it.content.contains("line 1") })
            assertTrue(channel.outboundMessages().isEmpty())

            form.editor.setRawText("""{"name":{"type":"simple","content":"fixed"}}""")
            button.doClick()
            assertFalse(button.isEnabled)
            assertTrue(waitForOutboundPacket(channel) is RunTargetMethodRequestPacket)
        } finally {
            panel.dispose()
            state.removeConnectionInfo(info.connectionId)
            info.closeStateListener()
            info.client.stop()
        }
    }

    fun testParameterJsonRequiresOneCompleteObjectAndSupportsNestedArrays() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val form = findComponentByType(panel, QuickDebugRequestPanel::class.java)
            for (invalid in listOf("[]", "{} trailing", """{"name":"\uZZZZ"}""")) {
                form.editor.setRawText(invalid)
                assertNull(form.getFormDataOrNotify())
            }
            val valid = """{"req":{"type":"json_entity","content":{"ids":[1,2]}}}"""
            form.editor.setRawText("  $valid\n")
            assertEquals(valid, form.getFormDataOrNotify()?.paramText)
            form.editor.setRawText("{}")
            assertEquals("{}", form.getFormDataOrNotify()?.paramText)
        } finally {
            panel.dispose()
        }
    }

    fun testRunButtonReturnsToReadyStateWhenResponseArrives() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val runButton = findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton

            assertTrue(runButton.isEnabled)
            panel.showRequestRunningForTest()

            assertFalse(runButton.isEnabled)
            assertEquals(
                DebugToolsBundle.message("toolwindow.invoke.request.running"),
                runButton.toolTipText,
            )

            panel.showResponse(createResponsePacket(), "test-connection")

            assertTrue(runButton.isEnabled)
            assertEquals(
                DebugToolsBundle.message("toolwindow.invoke.request.run"),
                runButton.toolTipText,
            )
        } finally {
            panel.dispose()
        }
    }

    fun testRunButtonUsesEnlargedIcon() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val runButton = findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton

            assertTrue(runButton.icon.iconWidth > AllIcons.Actions.Execute.iconWidth)
            assertTrue(runButton.icon.iconHeight > AllIcons.Actions.Execute.iconHeight)
        } finally {
            panel.dispose()
        }
    }

    fun testControllerMethodShowsConvertToHttpButton() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            val convertButton = waitForConvertButton(panel)
            val toolbar = findComponentByName(panel, MethodInvokePanel.PAGE_TOOLBAR_NAME)
            val toolbarRow = toolbar.parent as JComponent
            val signatureRow = findComponentByName(panel, MethodInvokePanel.SIGNATURE_ROW_NAME)

            assertTrue(convertButton.isVisible)
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.http.convert"), convertButton.toolTipText)
            assertNotNull(convertButton.getClientProperty(MethodInvokePanel.HTTP_SWITCH_ACTION_PROPERTY))
            assertSame(convertButton, (toolbarRow.layout as BorderLayout).getLayoutComponent(BorderLayout.EAST))
            assertFalse(isDescendantOf(convertButton, signatureRow))
        } finally {
            panel.dispose()
        }
    }

    fun testPlainMethodDoesNotShowConvertToHttpButton() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            waitForEdtEvents()
            assertNull(findOptionalComponentByName(panel, MethodInvokePanel.CONVERT_HTTP_BUTTON_NAME))
        } finally {
            panel.dispose()
        }
    }

    fun testConvertToHttpReplacesTargetAreaInCurrentPanel() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            val convertButton = waitForConvertButton(panel)

            clickHttpSwitch(convertButton)
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            assertNull(findOptionalComponentByName(panel, MethodInvokePanel.APPLICATION_COMBO_NAME))
            assertNotNull(findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME))
            assertNotNull(findOptionalComponentByName(panel, MethodInvokePanel.HTTP_CONTEXT_PATH_FIELD_NAME))
            val urlField = findComponentByName(panel, MethodInvokePanel.HTTP_URL_FIELD_NAME) as com.intellij.ui.components.JBTextField
            assertEquals("GET http://localhost:8080/demo/:id?dryRun=true", urlField.text)
            assertNull(findOptionalComponentByName(panel, MethodInvokePanel.HTTP_REQUEST_PREVIEW_NAME))
            assertNotNull(findOptionalComponentByName(panel, MethodInvokePanel.RESPONSE_PLACEHOLDER_NAME))
        } finally {
            panel.dispose()
        }
    }

    fun testHttpConvertUsesPostmanStyleParamsHeadersBodyTabs() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            val tabs = findComponentByName(panel, HttpRequestPanel.TABS_NAME) as JTabbedPane
            val paramsPanel = tabs.getComponentAt(0) as JComponent
            val pathTable = findComponentByName(panel, HttpRequestPanel.PATH_TABLE_NAME) as HttpParameterTablePanel
            val queryTable = findComponentByName(panel, HttpRequestPanel.QUERY_TABLE_NAME) as HttpParameterTablePanel
            val headerTable = findComponentByName(panel, HttpRequestPanel.HEADER_TABLE_NAME) as HeaderTablePanel
            val bodyEditor = findComponentByName(panel, HttpRequestPanel.BODY_JSON_EDITOR_NAME) as JsonEditor

            assertTrue(tabs.isOpaque)
            assertEquals(3, tabs.tabCount)
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.http.params"), tabs.getTitleAt(0))
            assertEquals(DebugToolsBundle.message("main.panel.header"), tabs.getTitleAt(1))
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.http.body"), tabs.getTitleAt(2))
            assertEquals(0, tabs.selectedIndex)
            assertNull(findOptionalComponentByType(panel, QuickDebugRequestPanel::class.java))
            assertTrue(paramsPanel.components.indexOf(queryTable.parent) < paramsPanel.components.indexOf(pathTable.parent))
            assertEquals(mapOf("id" to "1001"), pathTable.getSelectedMap())
            assertEquals(mapOf("dryRun" to "true"), queryTable.getSelectedMap())
            assertEquals(mapOf("X-Trace-Id" to "trace-1"), headerTable.getHeaderMap(DataType.SELECTED))
            assertTrue(bodyEditor.text.contains("\"name\""))
            assertTrue(bodyEditor.text.contains("\"debug\""))
        } finally {
            panel.dispose()
        }
    }

    fun testDisposeRemovesCurrentHttpRequestPanel() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())

        clickHttpSwitch(waitForConvertButton(panel))
        waitForCondition {
            findOptionalComponentByName(panel, HttpRequestPanel.TABS_NAME) != null
        }

        panel.dispose()

        assertNull(findOptionalComponentByName(panel, HttpRequestPanel.TABS_NAME))
    }

    fun testHttpBodyModeUsesSingleSelectionControls() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            val jsonMode = findComponentByName(panel, HttpRequestPanel.BODY_JSON_MODE_NAME) as JRadioButton
            val textMode = findComponentByName(panel, HttpRequestPanel.BODY_TEXT_MODE_NAME) as JRadioButton
            val xmlMode = findComponentByName(panel, HttpRequestPanel.BODY_XML_MODE_NAME) as JRadioButton
            val noneMode = findComponentByName(panel, HttpRequestPanel.BODY_NONE_MODE_NAME) as JRadioButton
            val formMode = findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_MODE_NAME) as JRadioButton
            val urlencodedMode = findComponentByName(panel, HttpRequestPanel.BODY_URLENCODED_MODE_NAME) as JRadioButton
            val binaryMode = findComponentByName(panel, HttpRequestPanel.BODY_BINARY_MODE_NAME) as JRadioButton

            assertTrue(jsonMode.isSelected)
            noneMode.doClick()
            assertTrue(noneMode.isSelected)
            assertFalse(jsonMode.isSelected)
            formMode.doClick()
            assertTrue(formMode.isSelected)
            assertFalse(noneMode.isSelected)
            urlencodedMode.doClick()
            assertTrue(urlencodedMode.isSelected)
            textMode.doClick()
            assertTrue(textMode.isSelected)
            assertFalse(urlencodedMode.isSelected)
            xmlMode.doClick()
            assertTrue(xmlMode.isSelected)
            assertFalse(textMode.isSelected)
            binaryMode.doClick()
            assertTrue(binaryMode.isSelected)
            assertFalse(xmlMode.isSelected)
        } finally {
            panel.dispose()
        }
    }

    fun testRunButtonSendsSelectedUrlencodedBodyInHttpConvertView() {
        val senderStarted = CountDownLatch(1)
        val releaseSender = CountDownLatch(1)
        var sentRequest: ControllerHttpRequest? = null
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                sentRequest = request
                senderStarted.countDown()
                releaseSender.await(2, TimeUnit.SECONDS)
                return ControllerHttpResponse(
                    statusCode = 200,
                    headers = emptyMap(),
                    body = "",
                    durationMillis = 1,
                    errorMessage = null,
                )
            }
        }
        val panel = MethodInvokePanel(project, createControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val urlencodedMode = findComponentByName(panel, HttpRequestPanel.BODY_URLENCODED_MODE_NAME) as JRadioButton
            val urlencodedTable = findComponentByName(panel, HttpRequestPanel.BODY_URLENCODED_TABLE_NAME) as HttpParameterTablePanel
            val runButton = findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton

            urlencodedMode.doClick()
            urlencodedTable.addRowData("sku id", "A 001")
            urlencodedTable.addRowData("count", "2")
            runButton.doClick()

            assertTrue(senderStarted.await(2, TimeUnit.SECONDS))
            assertEquals("http://localhost:8080/demo/1001?dryRun=true", sentRequest?.url)
            assertEquals("http://localhost:8080/demo/:id?dryRun=true", sentRequest?.displayUrl)
            assertEquals("sku%20id=A%20001&count=2", sentRequest?.body)
            assertEquals(
                "application/x-www-form-urlencoded; charset=UTF-8",
                sentRequest?.headers?.get("Content-Type"),
            )
        } finally {
            releaseSender.countDown()
            waitForCondition { findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME).isEnabled }
            panel.dispose()
        }
    }

    fun testConvertToHttpPrefillsUrlencodedRequestParamsInBody() {
        val panel = MethodInvokePanel(project, createUrlencodedControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val tabs = findComponentByName(panel, HttpRequestPanel.TABS_NAME) as JTabbedPane
            val urlencodedMode = findComponentByName(panel, HttpRequestPanel.BODY_URLENCODED_MODE_NAME) as JRadioButton
            val urlencodedTable = findComponentByName(panel, HttpRequestPanel.BODY_URLENCODED_TABLE_NAME) as HttpParameterTablePanel

            assertEquals(HttpRequestPanel.BODY_TAB_INDEX, tabs.selectedIndex)
            assertTrue(urlencodedMode.isSelected)
            assertEquals(
                mapOf("username" to "future", "password" to "secret"),
                urlencodedTable.getSelectedMap(stopEditing = true),
            )
        } finally {
            panel.dispose()
        }
    }

    fun testConvertToHttpKeepsPlainPostRequestParamsInParamsQuery() {
        val panel = MethodInvokePanel(project, createPlainPostRequestParamControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val tabs = findComponentByName(panel, HttpRequestPanel.TABS_NAME) as JTabbedPane
            val queryTable = findComponentByName(panel, HttpRequestPanel.QUERY_TABLE_NAME) as HttpParameterTablePanel
            val noneMode = findComponentByName(panel, HttpRequestPanel.BODY_NONE_MODE_NAME) as JRadioButton

            assertEquals(HttpRequestPanel.PARAMS_TAB_INDEX, tabs.selectedIndex)
            assertTrue(noneMode.isSelected)
            assertEquals(
                mapOf("keyword" to "debug", "page" to "2"),
                queryTable.getSelectedMap(stopEditing = true),
            )
        } finally {
            panel.dispose()
        }
    }

    fun testHttpConvertKeepsPlainRequestBodyWithoutJsonParseFailure() {
        val panel = MethodInvokePanel(project, createPlainBodyControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            val bodyEditor = findComponentByName(panel, HttpRequestPanel.BODY_TEXT_EDITOR_NAME) as TextEditor
            val textMode = findComponentByName(panel, HttpRequestPanel.BODY_TEXT_MODE_NAME) as JRadioButton

            assertEquals("plain text body", bodyEditor.text)
            assertTrue(textMode.isSelected)
        } finally {
            panel.dispose()
        }
    }

    fun testConvertToHttpUsesSpringBootServerConfigAsDefaults() {
        myFixture.addFileToProject(
            "src/main/resources/bootstrap.yml",
            """
                server:
                  port: 8091
                  servlet:
                    context-path: "api"
            """.trimIndent(),
        )
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            val portField = findComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) as JSpinner
            val contextPathField =
                findComponentByName(panel, MethodInvokePanel.HTTP_CONTEXT_PATH_FIELD_NAME) as LanguageTextField
            val urlField = findComponentByName(panel, MethodInvokePanel.HTTP_URL_FIELD_NAME) as com.intellij.ui.components.JBTextField

            assertEquals(8091, portField.value)
            assertEquals("/api", contextPathField.text)
            assertEquals("GET http://localhost:8091/api/demo/:id?dryRun=true", urlField.text)
        } finally {
            panel.dispose()
        }
    }

    fun testConvertToHttpPrefersAttachedRuntimeSpringConfig() {
        myFixture.addFileToProject(
            "src/main/resources/bootstrap.yml",
            """
                server:
                  port: 8091
                  servlet:
                    context-path: "local"
            """.trimIndent(),
        )
        val server = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.createContext("/spring/config") { exchange ->
            val requestBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val responseBody = if (requestBody.contains("server.port") &&
                requestBody.contains("server.servlet.context-path")
            ) {
                """{"server.port":"3041","server.servlet.context-path":"/data-broker"}"""
            } else {
                "{}"
            }
            val responseBytes = responseBody.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.set("Content-Type", "application/json; charset=UTF-8")
            exchange.sendResponseHeaders(200, responseBytes.size.toLong())
            exchange.responseBody.use { it.write(responseBytes) }
        }
        server.start()
        val projectState = ProjectState.getInstance(project)
        val connectionId = "runtime-config-connection"
        projectState.connectApplication(
            applicationName = "RuntimeConfigApplication",
            pid = "3041",
            host = "127.0.0.1",
            port = 10001,
            httpPort = server.address.port,
            connectionId = connectionId,
        )
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            val portField = findComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) as JSpinner
            val contextPathField =
                findComponentByName(panel, MethodInvokePanel.HTTP_CONTEXT_PATH_FIELD_NAME) as LanguageTextField
            val urlField = findComponentByName(panel, MethodInvokePanel.HTTP_URL_FIELD_NAME) as com.intellij.ui.components.JBTextField

            assertEquals(3041, portField.value)
            assertEquals("/data-broker", contextPathField.text)
            assertEquals("GET http://localhost:3041/data-broker/demo/:id?dryRun=true", urlField.text)
        } finally {
            panel.dispose()
            projectState.closeConnection(connectionId)
            server.stop(0)
            executor.shutdownNow()
        }
    }

    fun testConvertToHttpFallsBackToLocalConfigWhenRuntimeSpringConfigFails() {
        myFixture.addFileToProject(
            "src/main/resources/bootstrap.yml",
            """
                server:
                  port: 8091
                  servlet:
                    context-path: "local"
            """.trimIndent(),
        )
        val projectState = ProjectState.getInstance(project)
        val connectionId = "missing-runtime-config-connection"
        projectState.connectApplication(
            applicationName = "MissingRuntimeConfigApplication",
            pid = "8091",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 1,
            connectionId = connectionId,
        )
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            val portField = findComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) as JSpinner
            val contextPathField =
                findComponentByName(panel, MethodInvokePanel.HTTP_CONTEXT_PATH_FIELD_NAME) as LanguageTextField
            val urlField = findComponentByName(panel, MethodInvokePanel.HTTP_URL_FIELD_NAME) as com.intellij.ui.components.JBTextField

            assertEquals(8091, portField.value)
            assertEquals("/local", contextPathField.text)
            assertEquals("GET http://localhost:8091/local/demo/:id?dryRun=true", urlField.text)
        } finally {
            panel.dispose()
            projectState.closeConnection(connectionId)
        }
    }

    fun testConvertToHttpKeepsLocalConfigWhenRuntimeSpringConfigValueIsNull() {
        myFixture.addFileToProject(
            "src/main/resources/bootstrap.yml",
            """
                server:
                  port: 8091
                  servlet:
                    context-path: "local"
            """.trimIndent(),
        )
        val server = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.createContext("/spring/config") { exchange ->
            val responseBody = """{"server.port":"3041","server.servlet.context-path":null}"""
            val responseBytes = responseBody.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.set("Content-Type", "application/json; charset=UTF-8")
            exchange.sendResponseHeaders(200, responseBytes.size.toLong())
            exchange.responseBody.use { it.write(responseBytes) }
        }
        server.start()
        val projectState = ProjectState.getInstance(project)
        val connectionId = "partial-runtime-config-connection"
        projectState.connectApplication(
            applicationName = "PartialRuntimeConfigApplication",
            pid = "3041",
            host = "127.0.0.1",
            port = 10001,
            httpPort = server.address.port,
            connectionId = connectionId,
        )
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            val portField = findComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) as JSpinner
            val contextPathField =
                findComponentByName(panel, MethodInvokePanel.HTTP_CONTEXT_PATH_FIELD_NAME) as LanguageTextField
            val urlField = findComponentByName(panel, MethodInvokePanel.HTTP_URL_FIELD_NAME) as com.intellij.ui.components.JBTextField

            assertEquals(3041, portField.value)
            assertEquals("/local", contextPathField.text)
            assertEquals("GET http://localhost:3041/local/demo/:id?dryRun=true", urlField.text)
        } finally {
            panel.dispose()
            projectState.closeConnection(connectionId)
            server.stop(0)
            executor.shutdownNow()
        }
    }

    fun testReturnFromHttpRestoresMethodInvokeTargetArea() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_BACK_BUTTON_NAME) != null
            }
            val backButton = findComponentByName(panel, MethodInvokePanel.HTTP_BACK_BUTTON_NAME)
            val toolbar = findComponentByName(panel, MethodInvokePanel.PAGE_TOOLBAR_NAME)
            val toolbarRow = toolbar.parent as JComponent
            val httpUrlRow = findComponentByName(panel, MethodInvokePanel.HTTP_URL_ROW_NAME)

            assertEquals(DebugToolsBundle.message("toolwindow.invoke.http.back"), backButton.toolTipText)
            assertNotNull(backButton.getClientProperty(MethodInvokePanel.HTTP_SWITCH_ACTION_PROPERTY))
            assertSame(backButton, (toolbarRow.layout as BorderLayout).getLayoutComponent(BorderLayout.EAST))
            assertFalse(isDescendantOf(backButton, httpUrlRow))

            clickHttpSwitch(backButton)

            assertNotNull(findOptionalComponentByName(panel, MethodInvokePanel.APPLICATION_COMBO_NAME))
            assertNotNull(findOptionalComponentByName(panel, MethodInvokePanel.CONVERT_HTTP_BUTTON_NAME))
            assertNull(findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME))
            assertNull(findOptionalComponentByName(panel, MethodInvokePanel.HTTP_REQUEST_PREVIEW_NAME))
        } finally {
            panel.dispose()
        }
    }

    fun testReturnFromHttpDoesNotReadPsiOnEdt() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_BACK_BUTTON_NAME) != null
            }

            clickHttpSwitch(findComponentByName(panel, MethodInvokePanel.HTTP_BACK_BUTTON_NAME))

            assertNotNull(findOptionalComponentByName(panel, MethodInvokePanel.CONVERT_HTTP_BUTTON_NAME))
        } finally {
            panel.dispose()
        }
    }

    fun testHttpPreviewUpdatesWhenPortAndContextPathChange() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val portField = findComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) as JSpinner
            val contextPathField =
                findComponentByName(panel, MethodInvokePanel.HTTP_CONTEXT_PATH_FIELD_NAME) as LanguageTextField
            val urlField = findComponentByName(panel, MethodInvokePanel.HTTP_URL_FIELD_NAME) as com.intellij.ui.components.JBTextField

            portField.value = 9090
            setLanguageText(contextPathField, "/capital")

            waitForCondition(
                failureMessage = {
                    "url=${urlField.text}, portValue=${portField.value}, " +
                            "contextDocument=${contextPathField.document.text}, " +
                            "contextText=${contextPathField.text}"
                },
                condition = {
                    urlField.text == "GET http://localhost:9090/capital/demo/:id?dryRun=true"
                },
            )
        } finally {
            panel.dispose()
        }
    }

    fun testHttpPreviewUpdatesWhenSchemeAndHostChange() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val schemeCombo =
                findComponentByName(panel, MethodInvokePanel.HTTP_SCHEME_COMBO_NAME) as JComboBox<*>
            val hostField =
                findComponentByName(panel, MethodInvokePanel.HTTP_HOST_FIELD_NAME) as LanguageTextField
            val urlField = findComponentByName(panel, MethodInvokePanel.HTTP_URL_FIELD_NAME) as com.intellij.ui.components.JBTextField

            schemeCombo.selectedItem = "https"
            setLanguageText(hostField, "debug.example.com")

            waitForCondition(
                failureMessage = {
                    "url=${urlField.text}, scheme=${schemeCombo.selectedItem}, " +
                            "hostDocument=${hostField.document.text}, hostText=${hostField.text}"
                },
                condition = {
                    urlField.text == "GET https://debug.example.com:8080/demo/:id?dryRun=true"
                },
            )
        } finally {
            panel.dispose()
        }
    }

    fun testHttpPreviewUpdatesWhenRequestParametersChange() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val queryTable = findComponentByName(panel, HttpRequestPanel.QUERY_TABLE_NAME) as HttpParameterTablePanel
            val urlField = findComponentByName(panel, MethodInvokePanel.HTTP_URL_FIELD_NAME) as com.intellij.ui.components.JBTextField

            queryTable.setValueAt(0, 2, "false")

            waitForCondition(
                failureMessage = { "url=${urlField.text}, query=${queryTable.getSelectedMap()}" },
                condition = {
                    urlField.text == "GET http://localhost:8080/demo/:id?dryRun=false"
                },
            )
        } finally {
            panel.dispose()
        }
    }

    fun testHttpRequestTableFinishesEditingWithoutRecursivePreviewRefresh() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val queryTable = findComponentByName(panel, HttpRequestPanel.QUERY_TABLE_NAME) as HttpParameterTablePanel
            val table = queryTable.getTable()

            assertTrue(table.editCellAt(0, 2))
            assertTrue(table.isEditing)
            queryTable.stopCellEditing()

            assertFalse(table.isEditing)
        } finally {
            panel.dispose()
        }
    }

    fun testHttpRequestTableCommitsEditingWhenFocusMovesOutsideTable() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val queryTable = findComponentByName(panel, HttpRequestPanel.QUERY_TABLE_NAME) as HttpParameterTablePanel
            val table = queryTable.getTable()

            assertTrue(table.editCellAt(0, 2))
            assertTrue(table.isEditing)
            assertEquals(true, table.getClientProperty("terminateEditOnFocusLost"))
        } finally {
            panel.dispose()
        }
    }

    fun testConvertToHttpDoesNotResolveControllerParametersOnEdt() {
        val source = Path.of(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/toolwindow/invoke/MethodInvokePanel.kt"
        ).readText()
        val convertBody = source.substringAfter("private fun convertCurrentRequestToHttp()")
            .substringBefore("private fun showHttpConvertView(")
        val edtPrefix = convertBody.substringBefore("ApplicationManager.getApplication().executeOnPooledThread")
        val httpPanelSource = Path.of(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/toolwindow/invoke/http/HttpRequestPanel.kt"
        ).readText()

        assertFalse(
            "convertCurrentRequestToHttp runs from a Swing button callback and must not read PsiMethod directly on EDT",
            edtPrefix.contains("ControllerHttpParameterResolver"),
        )
        assertTrue(
            "Controller parameter resolution must happen inside a read action",
            convertBody.contains("DebugToolsReadAction.compute") &&
                convertBody.contains("ControllerHttpParameterResolver.inputFromDebugToolsParamJson"),
        )
        assertFalse(
            "HttpRequestPanel is created on EDT and must only consume precomputed HTTP input snapshots",
            httpPanelSource.contains("PsiMethod") || httpPanelSource.contains("ControllerHttpParameterResolver"),
        )
    }

    fun testHttpTargetAreaKeepsSameRowMetricsAsMethodInvokeView() {
        val panel = MethodInvokePanel(project, createControllerMethodDataContext())
        try {
            val methodTargetControls = findComponentByName(panel, MethodInvokePanel.TARGET_CONTROLS_NAME)
            val methodSignatureRow = findComponentByName(panel, MethodInvokePanel.SIGNATURE_ROW_NAME)
            val methodActionColumn =
                (methodSignatureRow.layout as BorderLayout).getLayoutComponent(BorderLayout.EAST) as JComponent
            val signatureField =
                findComponentByName(panel, MethodInvokePanel.METHOD_SIGNATURE_FIELD_NAME) as com.intellij.ui.components.JBTextField
            val signatureBackground = signatureField.background
            val signatureForeground = signatureField.foreground
            val signaturePreferredHeight = signatureField.preferredSize.height
            val methodControlsComponentCount = methodTargetControls.componentCount
            val methodControlsPreferredHeight = methodTargetControls.preferredSize.height
            val methodSignaturePreferredHeight = methodSignatureRow.preferredSize.height

            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            val httpTargetControls = findComponentByName(panel, MethodInvokePanel.HTTP_TARGET_CONTROLS_NAME)
            val schemeCombo = findComponentByName(panel, MethodInvokePanel.HTTP_SCHEME_COMBO_NAME)
            val hostField = findComponentByName(panel, MethodInvokePanel.HTTP_HOST_FIELD_NAME)
            val portField = findComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME)
            val contextPathField = findComponentByName(panel, MethodInvokePanel.HTTP_CONTEXT_PATH_FIELD_NAME)
            val hostPanel = findAncestorByType(hostField, ExpandTextFieldPanel::class.java)
            val contextPathPanel = findAncestorByType(contextPathField, ExpandTextFieldPanel::class.java)
            val urlField = findComponentByName(panel, MethodInvokePanel.HTTP_URL_FIELD_NAME) as com.intellij.ui.components.JBTextField
            val httpUrlRow = findComponentByName(panel, MethodInvokePanel.HTTP_URL_ROW_NAME)
            val httpActionColumn =
                (httpUrlRow.layout as BorderLayout).getLayoutComponent(BorderLayout.EAST) as JComponent
            val baseUrlControls = (httpTargetControls.layout as BorderLayout).getLayoutComponent(BorderLayout.WEST) as JComponent

            assertTrue(methodTargetControls.layout is GridLayout)
            assertTrue(httpTargetControls.layout is BorderLayout)
            assertEquals(methodControlsComponentCount, httpTargetControls.componentCount)
            assertEquals(methodControlsPreferredHeight, httpTargetControls.preferredSize.height)
            assertEquals(methodSignaturePreferredHeight, httpUrlRow.preferredSize.height)
            assertSame(baseUrlControls, schemeCombo.parent)
            assertSame(baseUrlControls, hostPanel?.parent)
            assertSame(baseUrlControls, portField.parent)
            assertTrue(portField is JSpinner)
            assertNull(findAncestorByType(portField, ExpandTextFieldPanel::class.java))
            assertNotNull(hostPanel)
            assertNotNull(contextPathPanel)
            assertEquals("", (hostField as LanguageTextField).text)
            assertEquals("localhost", hostPanel!!.placeholderText)
            assertEquals("", (contextPathField as LanguageTextField).text)
            assertEquals("Context Path", contextPathPanel!!.placeholderText)
            assertNull(findAncestorByType(urlField, ExpandTextFieldPanel::class.java))
            assertEquals(MethodInvokePanel.HTTP_PORT_FIELD_WIDTH, portField.preferredSize.width)
            assertEquals(MethodInvokePanel.HTTP_PORT_FIELD_WIDTH, portField.maximumSize.width)
            assertTrue(
                "HTTP port field should leave room for at least 6 digits and the spinner buttons",
                portField.preferredSize.width >= MethodInvokePanel.HTTP_PORT_FIELD_MIN_VISIBLE_WIDTH,
            )
            assertSame(contextPathPanel, (httpTargetControls.layout as BorderLayout).getLayoutComponent(BorderLayout.CENTER))
            assertEquals(signatureBackground, urlField.background)
            assertEquals(signatureForeground, urlField.foreground)
            assertEquals(signaturePreferredHeight, urlField.preferredSize.height)
            assertFalse(urlField.isEditable)
            assertEquals(MethodInvokePanel.TARGET_ACTION_COLUMN_WIDTH, methodActionColumn.preferredSize.width)
            assertEquals(MethodInvokePanel.TARGET_ACTION_COLUMN_WIDTH, httpActionColumn.preferredSize.width)
        } finally {
            panel.dispose()
        }
    }

    fun testRunButtonSendsHttpRequestInHttpConvertView() {
        val senderStarted = CountDownLatch(1)
        val releaseSender = CountDownLatch(1)
        var sentRequest: ControllerHttpRequest? = null
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                sentRequest = request
                senderStarted.countDown()
                releaseSender.await(2, TimeUnit.SECONDS)
                return ControllerHttpResponse(
                    statusCode = 202,
                    headers = mapOf("x-test" to listOf("ok")),
                    body = """{"sent":true}""",
                    durationMillis = 12,
                    errorMessage = null,
                )
            }
        }
        val panel = MethodInvokePanel(project, createControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val schemeCombo =
                findComponentByName(panel, MethodInvokePanel.HTTP_SCHEME_COMBO_NAME) as JComboBox<*>
            val hostField =
                findComponentByName(panel, MethodInvokePanel.HTTP_HOST_FIELD_NAME) as LanguageTextField
            val portField = findComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) as JSpinner
            schemeCombo.selectedItem = "https"
            setLanguageText(hostField, "debug.example.com")
            portField.value = 19090

            val runButton = findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton
            runButton.doClick()
            waitForCondition { senderStarted.count == 0L }
            waitForCondition { !runButton.isEnabled }
            assertTrue(sentRequest?.url.orEmpty().startsWith("https://debug.example.com:19090/demo/"))
            releaseSender.countDown()

            waitForCondition {
                val status = findOptionalComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_STATUS_NAME) as? JLabel
                val body = findOptionalComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_JSON_EDITOR_NAME) as? JsonEditor
                status?.text?.contains("202") == true && body?.text?.contains("sent") == true
            }
            assertTrue(runButton.isEnabled)
        } finally {
            panel.dispose()
        }
    }

    fun testRunButtonSendsHttpRequestWithMergedHeadersByPriority() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val previousGlobalHeaders = settingState.globalHeader.toMap()
        val projectState = ProjectState.getInstance(project)
        val connectionId = "http-header-priority-connection"
        var sentRequest: ControllerHttpRequest? = null
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                sentRequest = request
                return ControllerHttpResponse(
                    statusCode = 200,
                    headers = emptyMap(),
                    body = "{}",
                    durationMillis = 1,
                    errorMessage = null,
                )
            }
        }

        settingState.globalHeader.clear()
        settingState.globalHeader.putAll(
            linkedMapOf(
                "Authorization" to "global-token",
                "X-Global" to "global-value",
                "Content-Type" to "application/global",
            )
        )
        val info = projectState.connectApplication(
            applicationName = "demo.DemoApplication",
            pid = "123",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = connectionId,
        )
        projectState.setConnectionHeaders(
            connectionId,
            linkedMapOf(
                "authorization" to "connection-token",
                "X-App" to "connection-app",
                "content-type" to "application/connection",
            ),
        )
        val panel = MethodInvokePanel(project, createControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val headerPanel = findComponentByName(panel, HttpRequestPanel.HEADER_TABLE_NAME) as HeaderTablePanel
            waitForCondition {
                headerRows(headerPanel).contains(Triple(HeaderDisplaySource.GLOBAL, "X-Global", "global-value")) &&
                    headerRows(headerPanel).contains(Triple(HeaderDisplaySource.CONNECTION, "authorization", "connection-token")) &&
                    headerRows(headerPanel).contains(Triple(HeaderDisplaySource.METHOD, "X-Trace-Id", "trace-1"))
            }
            assertEquals(2, rowActionsAt(headerPanel, methodHeaderRowIndex(headerPanel, "X-Global", HeaderDisplaySource.GLOBAL)).size)
            assertEquals(3, rowActionsAt(headerPanel, methodHeaderRowIndex(headerPanel, "authorization", HeaderDisplaySource.CONNECTION)).size)
            assertEquals(3, rowActionsAt(headerPanel, methodHeaderRowIndex(headerPanel, "X-Trace-Id", HeaderDisplaySource.METHOD)).size)

            (findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton).doClick()

            waitForCondition { sentRequest != null }
            assertEquals("trace-1", sentRequest?.headers?.get("X-Trace-Id"))
            assertEquals("connection-token", sentRequest?.headers?.get("authorization"))
            assertEquals("connection-app", sentRequest?.headers?.get("X-App"))
            assertEquals("global-value", sentRequest?.headers?.get("X-Global"))
            assertEquals("application/connection", sentRequest?.headers?.get("content-type"))
            assertFalse(sentRequest?.headers?.containsKey("Authorization") == true)
            assertFalse(sentRequest?.headers?.containsKey("Content-Type") == true)
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(connectionId)
            info.closeStateListener()
            info.client.stop()
            settingState.globalHeader.clear()
            settingState.globalHeader.putAll(previousGlobalHeaders)
        }
    }

    fun testOpenMethodHeaderRowsRefreshAfterGlobalAndConnectionHeadersChange() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val previousGlobalHeaders = settingState.globalHeader.toMap()
        val projectState = ProjectState.getInstance(project)
        val connectionId = "method-header-refresh-connection"

        settingState.globalHeader.clear()
        settingState.globalHeader["X-Global"] = "global-old"
        val info = projectState.connectApplication(
            applicationName = "demo.DemoApplication",
            pid = "123",
            host = "127.0.0.1",
            port = 10011,
            httpPort = 10012,
            connectionId = connectionId,
        )
        projectState.setConnectionHeaders(connectionId, linkedMapOf("X-Project" to "project-old"))

        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            waitForCondition {
                methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.GLOBAL, "X-Global", "global-old")) &&
                    methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.CONNECTION, "X-Project", "project-old"))
            }

            settingState.globalHeader.clear()
            settingState.globalHeader["X-Global"] = "global-new"
            settingState.globalHeader["X-Global-New"] = "global-added"
            ApplicationManager.getApplication().messageBus
                .syncPublisher(HeaderSettingsChangedListener.TOPIC)
                .headerSettingsChanged()

            waitForCondition {
                val rows = methodHeaderRows(panel)
                rows.contains(Triple(HeaderDisplaySource.GLOBAL, "X-Global", "global-new")) &&
                    rows.contains(Triple(HeaderDisplaySource.GLOBAL, "X-Global-New", "global-added")) &&
                    rows.none { it.second == "X-Global" && it.third == "global-old" }
            }

            projectState.setConnectionHeaders(
                connectionId,
                linkedMapOf("X-Project" to "project-new", "X-Project-New" to "project-added"),
            )

            waitForCondition {
                val rows = methodHeaderRows(panel)
                rows.contains(Triple(HeaderDisplaySource.CONNECTION, "X-Project", "project-new")) &&
                    rows.contains(Triple(HeaderDisplaySource.CONNECTION, "X-Project-New", "project-added")) &&
                    rows.none { it.second == "X-Project" && it.third == "project-old" }
            }
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(connectionId)
            info.closeStateListener()
            info.client.stop()
            settingState.globalHeader.clear()
            settingState.globalHeader.putAll(previousGlobalHeaders)
        }
    }

    fun testSyncGlobalHeaderRowUpdatesGlobalSettingsWithoutChangingRowSource() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val previousGlobalHeaders = settingState.globalHeader.toMap()

        settingState.globalHeader.clear()
        settingState.globalHeader["X-Global-Sync"] = "global-old"
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            waitForCondition {
                methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.GLOBAL, "X-Global-Sync", "global-old"))
            }
            val headerPanel = methodHeaderPanel(panel)
            val row = methodHeaderRowIndex(headerPanel, "X-Global-Sync")
            headerPanel.setValueAt(row, 2, "global-new")

            clickHeaderRowAction(headerPanel, row)

            waitForCondition {
                settingState.globalHeader["X-Global-Sync"] == "global-new" &&
                    methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.GLOBAL, "X-Global-Sync", "global-new"))
            }
            assertEquals(HeaderDisplaySource.GLOBAL, headerPanel.sourceAt(methodHeaderRowIndex(headerPanel, "X-Global-Sync")))
        } finally {
            panel.dispose()
            settingState.globalHeader.clear()
            settingState.globalHeader.putAll(previousGlobalHeaders)
        }
    }

    fun testSyncConnectionHeaderRowUpdatesSelectedConnectionWithoutChangingRowSource() {
        val projectState = ProjectState.getInstance(project)
        val connectionId = "method-header-sync-connection"
        val info = projectState.connectApplication(
            applicationName = "demo.SyncApplication",
            pid = "123",
            host = "127.0.0.1",
            port = 10021,
            httpPort = 10022,
            connectionId = connectionId,
        )
        projectState.setConnectionHeaders(connectionId, linkedMapOf("X-Project-Sync" to "project-old"))

        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            waitForCondition {
                methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.CONNECTION, "X-Project-Sync", "project-old"))
            }
            val headerPanel = methodHeaderPanel(panel)
            val row = methodHeaderRowIndex(headerPanel, "X-Project-Sync")
            headerPanel.setValueAt(row, 2, "project-new")

            clickHeaderRowAction(headerPanel, row)

            waitForCondition {
                projectState.getConnectionInfo(connectionId)?.headerMap?.get("X-Project-Sync") == "project-new" &&
                    methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.CONNECTION, "X-Project-Sync", "project-new"))
            }
            assertEquals(HeaderDisplaySource.CONNECTION, headerPanel.sourceAt(methodHeaderRowIndex(headerPanel, "X-Project-Sync")))
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(connectionId)
            info.closeStateListener()
            info.client.stop()
        }
    }

    fun testSyncConnectionHeaderRowToProjectRemovesConnectionOverrideAndChangesSourceToProject() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val previousGlobalHeaders = settingState.globalHeader.toMap()
        val projectState = ProjectState.getInstance(project)
        val connectionId = "method-header-sync-connection-to-project"
        settingState.globalHeader.clear()
        val info = projectState.connectApplication(
            applicationName = "demo.SyncToProjectApplication",
            pid = "123",
            host = "127.0.0.1",
            port = 10023,
            httpPort = 10024,
            connectionId = connectionId,
        )
        projectState.setConnectionHeaders(connectionId, linkedMapOf("X-App-To-Project" to "app-old"))

        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            waitForCondition {
                methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.CONNECTION, "X-App-To-Project", "app-old"))
            }
            val headerPanel = methodHeaderPanel(panel)
            val row = methodHeaderRowIndex(headerPanel, "X-App-To-Project")
            headerPanel.setValueAt(row, 2, "project-new")

            clickHeaderRowAction(headerPanel, row, buttonIndex = 1)

            waitForCondition {
                settingState.globalHeader["X-App-To-Project"] == "project-new" &&
                    projectState.getConnectionInfo(connectionId)?.headerMap?.containsKey("X-App-To-Project") == false &&
                    methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.GLOBAL, "X-App-To-Project", "project-new"))
            }
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(connectionId)
            info.closeStateListener()
            info.client.stop()
            settingState.globalHeader.clear()
            settingState.globalHeader.putAll(previousGlobalHeaders)
        }
    }

    fun testSyncMethodHeaderRowToApplicationRemovesMethodOverrideAndChangesSourceToApplication() {
        val projectState = ProjectState.getInstance(project)
        val connectionId = "method-header-sync-method-to-application"
        val info = projectState.connectApplication(
            applicationName = "demo.MethodToApplication",
            pid = "123",
            host = "127.0.0.1",
            port = 10025,
            httpPort = 10026,
            connectionId = connectionId,
        )
        projectState.setConnectionHeaders(connectionId, linkedMapOf("X-Existing-App" to "existing"))

        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            waitForCondition {
                methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.CONNECTION, "X-Existing-App", "existing"))
            }
            val headerPanel = methodHeaderPanel(panel)
            headerPanel.addRowData("X-Method-To-App", "method-value")
            val row = methodHeaderRowIndex(headerPanel, "X-Method-To-App", HeaderDisplaySource.METHOD)

            clickHeaderRowAction(headerPanel, row, buttonIndex = 0)

            waitForCondition {
                projectState.getConnectionInfo(connectionId)?.headerMap?.get("X-Method-To-App") == "method-value" &&
                    !methodHeaderPanel(panel).getHeaderMap(DataType.SELECTED).containsKey("X-Method-To-App") &&
                    methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.CONNECTION, "X-Method-To-App", "method-value"))
            }
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(connectionId)
            info.closeStateListener()
            info.client.stop()
        }
    }

    fun testSyncMethodHeaderRowToProjectRemovesMethodAndConnectionOverridesAndChangesSourceToProject() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val previousGlobalHeaders = settingState.globalHeader.toMap()
        val projectState = ProjectState.getInstance(project)
        val connectionId = "method-header-sync-method-to-project"
        settingState.globalHeader.clear()
        val info = projectState.connectApplication(
            applicationName = "demo.MethodToProject",
            pid = "123",
            host = "127.0.0.1",
            port = 10027,
            httpPort = 10028,
            connectionId = connectionId,
        )
        projectState.setConnectionHeaders(connectionId, linkedMapOf("X-Method-To-Project" to "app-old"))

        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            waitForCondition {
                methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.CONNECTION, "X-Method-To-Project", "app-old"))
            }
            val headerPanel = methodHeaderPanel(panel)
            headerPanel.addRowData("X-Method-To-Project", "method-value")
            val row = methodHeaderRowIndex(headerPanel, "X-Method-To-Project", HeaderDisplaySource.METHOD)

            clickHeaderRowAction(headerPanel, row, buttonIndex = 1)

            waitForCondition {
                settingState.globalHeader["X-Method-To-Project"] == "method-value" &&
                    projectState.getConnectionInfo(connectionId)?.headerMap?.containsKey("X-Method-To-Project") == false &&
                    !methodHeaderPanel(panel).getHeaderMap(DataType.SELECTED).containsKey("X-Method-To-Project") &&
                    methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.GLOBAL, "X-Method-To-Project", "method-value"))
            }
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(connectionId)
            info.closeStateListener()
            info.client.stop()
            settingState.globalHeader.clear()
            settingState.globalHeader.putAll(previousGlobalHeaders)
        }
    }

    fun testDeleteProjectHeaderRowRemovesGlobalHeaderAndRefreshesOpenMethodPanels() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val previousGlobalHeaders = settingState.globalHeader.toMap()

        settingState.globalHeader.clear()
        settingState.globalHeader["X-Delete-Project"] = "project-value"
        val panel = MethodInvokePanel(project, createMethodDataContext())
        val secondPanel = MethodInvokePanel(
            project,
            createMethodDataContext(fileName = "DeleteProjectSecond.java", className = "DeleteProjectSecond"),
        )
        try {
            waitForCondition {
                methodHeaderRows(panel).contains(Triple(HeaderDisplaySource.GLOBAL, "X-Delete-Project", "project-value")) &&
                    methodHeaderRows(secondPanel).contains(
                        Triple(HeaderDisplaySource.GLOBAL, "X-Delete-Project", "project-value")
                    )
            }
            val headerPanel = methodHeaderPanel(panel)
            val row = methodHeaderRowIndex(headerPanel, "X-Delete-Project", HeaderDisplaySource.GLOBAL)

            clickHeaderRowAction(headerPanel, row, buttonIndex = 1)

            waitForCondition {
                !settingState.globalHeader.containsKey("X-Delete-Project") &&
                    methodHeaderRows(panel).none { it.second == "X-Delete-Project" } &&
                    methodHeaderRows(secondPanel).none { it.second == "X-Delete-Project" }
            }
        } finally {
            panel.dispose()
            secondPanel.dispose()
            settingState.globalHeader.clear()
            settingState.globalHeader.putAll(previousGlobalHeaders)
        }
    }

    fun testDeleteApplicationHeaderRowRemovesConnectionHeaderAndRefreshesOpenMethodPanels() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val previousGlobalHeaders = settingState.globalHeader.toMap()
        val projectState = ProjectState.getInstance(project)
        val connectionId = "method-header-delete-application"
        settingState.globalHeader.clear()
        settingState.globalHeader["X-Delete-App"] = "project-fallback"
        val info = projectState.connectApplication(
            applicationName = "demo.DeleteApplication",
            pid = "123",
            host = "127.0.0.1",
            port = 10029,
            httpPort = 10030,
            connectionId = connectionId,
        )
        projectState.setConnectionHeaders(connectionId, linkedMapOf("X-Delete-App" to "application-value"))

        val panel = MethodInvokePanel(project, createMethodDataContext())
        val secondPanel = MethodInvokePanel(
            project,
            createMethodDataContext(fileName = "DeleteAppSecond.java", className = "DeleteAppSecond"),
        )
        try {
            waitForCondition {
                methodHeaderRows(panel).contains(
                    Triple(HeaderDisplaySource.CONNECTION, "X-Delete-App", "application-value")
                ) &&
                    methodHeaderRows(secondPanel).contains(
                        Triple(HeaderDisplaySource.CONNECTION, "X-Delete-App", "application-value")
                    )
            }
            val headerPanel = methodHeaderPanel(panel)
            val row = methodHeaderRowIndex(headerPanel, "X-Delete-App", HeaderDisplaySource.CONNECTION)

            clickHeaderRowAction(headerPanel, row, buttonIndex = 2)

            waitForCondition {
                projectState.getConnectionInfo(connectionId)?.headerMap?.containsKey("X-Delete-App") == false &&
                    methodHeaderRows(panel).contains(
                        Triple(HeaderDisplaySource.GLOBAL, "X-Delete-App", "project-fallback")
                    ) &&
                    methodHeaderRows(secondPanel).contains(
                        Triple(HeaderDisplaySource.GLOBAL, "X-Delete-App", "project-fallback")
                    )
            }
        } finally {
            panel.dispose()
            secondPanel.dispose()
            projectState.removeConnectionInfo(connectionId)
            info.closeStateListener()
            info.client.stop()
            settingState.globalHeader.clear()
            settingState.globalHeader.putAll(previousGlobalHeaders)
        }
    }

    fun testHttpResponseShowsBodyHeaderAndActualRequestTabsAfterRequestReturns() {
        val senderStarted = CountDownLatch(1)
        val releaseSender = CountDownLatch(1)
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                senderStarted.countDown()
                releaseSender.await(2, TimeUnit.SECONDS)
                return ControllerHttpResponse(
                    statusCode = 400,
                    headers = mapOf("content-type" to listOf("application/json")),
                    body = """{"error":"Bad Request"}""",
                    durationMillis = 159,
                    errorMessage = null,
                )
            }
        }
        val panel = MethodInvokePanel(project, createControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }

            val runButton = findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton
            assertNull(findOptionalComponentByName(panel, MethodInvokePanel.HTTP_REQUEST_PREVIEW_NAME))

            runButton.doClick()
            assertTrue(senderStarted.await(2, TimeUnit.SECONDS))
            assertNull(findOptionalComponentByName(panel, MethodInvokePanel.HTTP_REQUEST_PREVIEW_NAME))
            releaseSender.countDown()

            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_TABS_NAME) != null
            }
            val tabs = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_TABS_NAME) as JTabbedPane
            assertEquals(3, tabs.tabCount)
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.http.preview.body"), tabs.getTitleAt(0))
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.http.preview.headers"), tabs.getTitleAt(1))
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.http.actual.request"), tabs.getTitleAt(2))
            assertNull(findOptionalComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_TEXT_NAME))

            val summary = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_SUMMARY_NAME) as JPanel
            val status = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_STATUS_NAME) as JLabel
            val duration = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_TIME_NAME) as JLabel
            val size = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_SIZE_NAME) as JLabel
            assertTrue(summary.layout is FlowLayout)
            assertEquals(FlowLayout.CENTER, (summary.layout as FlowLayout).alignment)
            assertEquals("400", status.text)
            assertEquals(JBColor.RED, status.foreground)
            assertEquals("159ms", duration.text)
            assertEquals(MethodInvokePanel.HTTP_RESPONSE_SUCCESS_COLOR, duration.foreground)
            assertEquals("23.00B", size.text)
            assertEquals(MethodInvokePanel.HTTP_RESPONSE_SUCCESS_COLOR, size.foreground)

            val prettyButton = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_PRETTY_NAME) as JRadioButton
            val rawButton = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_RAW_NAME) as JRadioButton
            val formatBox = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_FORMAT_NAME) as JComboBox<*>
            val bodyJsonEditor = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_JSON_EDITOR_NAME) as JsonEditor
            val headerTable = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_HEADER_TABLE_NAME) as JTable
            val actualRequestMethod = findComponentByName(
                panel,
                MethodInvokePanel.HTTP_ACTUAL_REQUEST_URL_METHOD_NAME,
            ) as JLabel
            val actualRequestUrl = findComponentByName(panel, MethodInvokePanel.HTTP_ACTUAL_REQUEST_URL_TEXT_NAME) as JLabel
            val actualHeaderTable = findComponentByName(
                panel,
                MethodInvokePanel.HTTP_ACTUAL_REQUEST_HEADER_TABLE_NAME,
            ) as JTable
            val actualBodyText = findComponentByName(panel, MethodInvokePanel.HTTP_ACTUAL_REQUEST_BODY_TEXT_NAME) as JBTextArea
            assertTrue(prettyButton.isSelected)
            assertFalse(rawButton.isSelected)
            assertEquals(HttpResponseBodyFormat.JSON, formatBox.selectedItem)
            assertTrue(bodyJsonEditor.text.contains("\"error\""))
            assertTrue(bodyJsonEditor.text.contains("\"Bad Request\""))
            assertTableContains(headerTable, "content-type", "application/json")
            assertEquals("GET", actualRequestMethod.text)
            assertEquals("http://localhost:8080/demo/1001?dryRun=true", actualRequestUrl.text)
            assertFalse(actualRequestUrl.text.contains(":id"))
            assertTableContains(actualHeaderTable, "X-Trace-Id", "trace-1")
            assertTrue(actualBodyText.text.contains("\"name\""))
        } finally {
            releaseSender.countDown()
            waitForCondition { findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME).isEnabled }
            panel.dispose()
        }
    }

    fun testHttpResponseSummaryFormatsColorThresholdsAndBodySize() {
        assertEquals(MethodInvokePanel.HTTP_RESPONSE_SUCCESS_COLOR, invokeHttpResponseStatusColor(200))
        assertEquals(MethodInvokePanel.HTTP_RESPONSE_WARNING_COLOR, invokeHttpResponseStatusColor(302))
        assertEquals(JBColor.RED, invokeHttpResponseStatusColor(500))
        assertEquals(JBColor.RED, invokeHttpResponseStatusColor(null))

        assertEquals(MethodInvokePanel.HTTP_RESPONSE_SUCCESS_COLOR, invokeHttpResponseTimeColor(999))
        assertEquals(MethodInvokePanel.HTTP_RESPONSE_WARNING_COLOR, invokeHttpResponseTimeColor(1000))
        assertEquals(JBColor.RED, invokeHttpResponseTimeColor(3000))

        assertEquals("0.00B", invokeFormatHttpBodySize(""))
        assertEquals("117.00B", invokeFormatHttpBodySize("x".repeat(117)))
        assertEquals("1.25KB", invokeFormatHttpBodySize("x".repeat(1280)))
        assertEquals("1.00MB", invokeFormatHttpBodySize("x".repeat(1024 * 1024)))
        assertEquals("6.00B", invokeFormatHttpBodySize("中文"))
    }

    fun testHttpResponseBodyViewerSwitchesPrettyRawAndFormat() {
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                return ControllerHttpResponse(
                    statusCode = 200,
                    headers = mapOf("content-type" to listOf("application/json")),
                    body = """{"path":"/http/post/form","method":"POST"}""",
                    durationMillis = 3,
                    errorMessage = null,
                )
            }
        }
        val panel = MethodInvokePanel(project, createControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            (findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton).doClick()

            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_VIEWER_NAME) != null
            }
            val prettyButton = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_PRETTY_NAME) as JRadioButton
            val rawButton = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_RAW_NAME) as JRadioButton
            val formatBox = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_FORMAT_NAME) as JComboBox<*>
            val jsonEditor = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_JSON_EDITOR_NAME) as JsonEditor
            val textEditor = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_TEXT_EDITOR_NAME) as TextEditor
            val xmlEditor = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_XML_EDITOR_NAME) as XmlBodyEditor

            assertEquals(HttpResponseBodyViewerMode.PRETTY, prettyButton.clientPropertyMode())
            assertEquals(HttpResponseBodyViewerMode.RAW, rawButton.clientPropertyMode())
            assertEquals(4, formatBox.itemCount)
            assertEquals(HttpResponseBodyFormat.JSON, formatBox.getItemAt(0))
            assertEquals(HttpResponseBodyFormat.TEXT, formatBox.getItemAt(1))
            assertEquals(HttpResponseBodyFormat.XML, formatBox.getItemAt(2))
            assertEquals(HttpResponseBodyFormat.HTML, formatBox.getItemAt(3))
            assertEquals(HttpResponseBodyFormat.JSON, formatBox.selectedItem)
            assertTrue(formatBox.isVisible)
            assertTrue(prettyButton.isSelected)
            assertTrue(jsonEditor.isVisible)
            assertTrue(jsonEditor.text.contains("\n"))
            assertTrue(jsonEditor.text.contains("\"path\""))

            rawButton.doClick()
            waitForEdtEvents()
            assertTrue(rawButton.isSelected)
            assertFalse(formatBox.isVisible)
            assertTrue(textEditor.isVisible)
            assertEquals("""{"path":"/http/post/form","method":"POST"}""", textEditor.text)

            formatBox.selectedItem = HttpResponseBodyFormat.TEXT
            waitForEdtEvents()
            assertTrue(textEditor.isVisible)
            assertEquals("""{"path":"/http/post/form","method":"POST"}""", textEditor.text)

            prettyButton.doClick()
            waitForEdtEvents()
            assertTrue(formatBox.isVisible)
            formatBox.selectedItem = HttpResponseBodyFormat.XML
            waitForEdtEvents()
            assertTrue(xmlEditor.isVisible)
            assertEquals("""{"path":"/http/post/form","method":"POST"}""", xmlEditor.text)
        } finally {
            waitForCondition { findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME).isEnabled }
            panel.dispose()
        }
    }

    fun testHttpResponseBodyViewerRendersHtmlBodyInPrettyMode() {
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                return ControllerHttpResponse(
                    statusCode = 404,
                    headers = mapOf("content-type" to listOf("text/html; charset=utf-8")),
                    body = "<section><h1>Not Found</h1><p>HTTP Status 404</p></section>",
                    durationMillis = 11,
                    errorMessage = null,
                )
            }
        }
        val panel = MethodInvokePanel(project, createControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            (findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton).doClick()

            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_VIEWER_NAME) != null
            }
            val prettyButton = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_PRETTY_NAME) as JRadioButton
            val rawButton = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_RAW_NAME) as JRadioButton
            val formatBox = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_FORMAT_NAME) as JComboBox<*>
            val htmlPreview = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_HTML_PREVIEW_NAME) as JEditorPane

            assertTrue(prettyButton.isSelected)
            assertFalse(rawButton.isSelected)
            assertEquals(4, formatBox.itemCount)
            assertEquals("html", formatBox.selectedItem.toString())
            assertEquals("text/html", htmlPreview.contentType)
            assertTrue(htmlPreview.text.contains("HTTP Status 404"))
            assertTrue(htmlPreview.text.contains("Not Found"))

            rawButton.doClick()
            waitForEdtEvents()
            val textEditor = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_TEXT_EDITOR_NAME) as TextEditor
            assertTrue(textEditor.isVisible)
            assertTrue(textEditor.text.startsWith("<section>"))
        } finally {
            waitForCondition { findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME).isEnabled }
            panel.dispose()
        }
    }

    fun testHttpResponseHeaderPanelIgnoresNullStatusLineHeaderKey() {
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                return ControllerHttpResponse(
                    statusCode = 200,
                    headers = linkedMapOf<String?, List<String>>(
                        null to listOf("HTTP/1.1 200 OK"),
                        "content-type" to listOf("application/json"),
                    ) as Map<String, List<String>>,
                    body = """{"ok":true}""",
                    durationMillis = 12,
                    errorMessage = null,
                )
            }
        }
        val panel = MethodInvokePanel(project, createControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            (findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton).doClick()

            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_HEADER_TABLE_NAME) is JTable
            }
            val headerTable = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_HEADER_TABLE_NAME) as JTable

            assertEquals(1, headerTable.rowCount)
            assertTableContains(headerTable, "content-type", "application/json")
        } finally {
            panel.dispose()
        }
    }

    fun testMultipartActualRequestUsesFormDataTableWithoutRawFileContent() {
        var sentRequest: ControllerHttpRequest? = null
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                sentRequest = request
                return ControllerHttpResponse(
                    statusCode = 200,
                    headers = emptyMap(),
                    body = """{"ok":true}""",
                    durationMillis = 8,
                    errorMessage = null,
                )
            }
        }
        val panel = MethodInvokePanel(project, createMultipartControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val tabs = findComponentByName(panel, HttpRequestPanel.TABS_NAME) as JTabbedPane
            val formMode = findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_MODE_NAME) as JRadioButton
            val formDataTable = findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel

            assertEquals(HttpRequestPanel.BODY_TAB_INDEX, tabs.selectedIndex)
            assertTrue(formMode.isSelected)
            assertEquals(3, formDataTable.getTable().rowCount)

            (findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton).doClick()
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_ACTUAL_REQUEST_BODY_TABLE_NAME) != null
            }

            val actualRequestUrl = findComponentByName(panel, MethodInvokePanel.HTTP_ACTUAL_REQUEST_URL_TEXT_NAME) as JLabel
            val actualBodyTable = findComponentByName(panel, MethodInvokePanel.HTTP_ACTUAL_REQUEST_BODY_TABLE_NAME) as JTable
            assertEquals("http://localhost:8080/http/post/form-data", actualRequestUrl.text)
            assertEquals("http://localhost:8080/http/post/form-data", sentRequest?.url)
            assertFalse(sentRequest?.url.orEmpty().contains("?"))
            assertTableContains(actualBodyTable, "username", "future")
            assertTableContains(actualBodyTable, "age", "18")
            assertTrue((0 until actualBodyTable.rowCount).any { row ->
                actualBodyTable.getValueAt(row, 0) == "file" &&
                        actualBodyTable.getValueAt(row, 1).toString().contains("debug-tools-upload.png") &&
                        !actualBodyTable.getValueAt(row, 1).toString().contains("PNG")
            })
            assertNull(findOptionalComponentByName(panel, MethodInvokePanel.HTTP_ACTUAL_REQUEST_BODY_TEXT_NAME))
        } finally {
            panel.dispose()
        }
    }

    fun testConvertToHttpPrefillsMultipartFileParameterValue() {
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                return ControllerHttpResponse(200, emptyMap(), "", 0, null)
            }
        }
        val panel = MethodInvokePanel(project, createMultipartControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            val formMode = findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_MODE_NAME) as JRadioButton
            val formDataTable = findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel
            val table = formDataTable.getTable()

            assertTrue(formMode.isSelected)
            assertEquals(3, table.rowCount)
            assertEquals("username", table.getValueAt(0, 1))
            assertEquals("future", table.getValueAt(0, 3))
            assertEquals("age", table.getValueAt(1, 1))
            assertEquals("18", table.getValueAt(1, 3))
            assertEquals("file", table.getValueAt(2, 1))
            assertEquals(HttpFormDataValueType.FILE, table.getValueAt(2, 2))
            assertEquals("/tmp/debug-tools-upload.png", table.getValueAt(2, 3))
        } finally {
            panel.dispose()
        }
    }

    fun testHttpResponseUsesReadonlyBodyViewerAndUnconstrainedSplitter() {
        val sender = object : ControllerHttpSender {
            override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
                return ControllerHttpResponse(
                    statusCode = 200,
                    headers = mapOf("content-type" to listOf("application/json")),
                    body = """{"ok":true}""",
                    durationMillis = 12,
                    errorMessage = null,
                )
            }
        }
        val panel = MethodInvokePanel(project, createControllerMethodDataContext(), sender)
        try {
            clickHttpSwitch(waitForConvertButton(panel))
            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_PORT_FIELD_NAME) != null
            }
            (findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton).doClick()

            waitForCondition {
                findOptionalComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_VIEWER_NAME) != null
            }
            val bodyJsonEditor = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_BODY_JSON_EDITOR_NAME) as JsonEditor
            val headerTable = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_HEADER_TABLE_NAME) as JTable
            val actualHeaderTable = findComponentByName(
                panel,
                MethodInvokePanel.HTTP_ACTUAL_REQUEST_HEADER_TABLE_NAME,
            ) as JTable
            val actualBodyText = findComponentByName(panel, MethodInvokePanel.HTTP_ACTUAL_REQUEST_BODY_TEXT_NAME) as JBTextArea
            val splitter = findComponentByName(panel, MethodInvokePanel.REQUEST_RESPONSE_SPLITTER_NAME) as JBSplitter
            val responseContent = findComponentByName(panel, MethodInvokePanel.RESPONSE_CONTENT_NAME)
            val tabs = findComponentByName(panel, MethodInvokePanel.HTTP_RESPONSE_TABS_NAME) as JBTabbedPane

            assertTrue(bodyJsonEditor.isViewer)
            assertFalse(headerTable.isCellEditable(0, 0))
            assertFalse(headerTable.rowSelectionAllowed)
            assertFalse(headerTable.cellSelectionEnabled)
            assertTrue(headerTable.showVerticalLines)
            assertFalse(headerTable.isFocusable)
            assertEquals(DebugToolsBundle.message("common.key"), headerTable.columnModel.getColumn(0).headerValue)
            assertEquals(DebugToolsBundle.message("common.value"), headerTable.columnModel.getColumn(1).headerValue)
            assertFalse(actualHeaderTable.isCellEditable(0, 0))
            assertFalse(actualHeaderTable.rowSelectionAllowed)
            assertFalse(actualHeaderTable.cellSelectionEnabled)
            assertFalse(actualBodyText.isEditable)
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.http.preview.body"), tabs.getTitleAt(0))
            assertTrue(splitter.firstComponent.minimumSize.height <= 1)
            assertTrue(splitter.secondComponent.minimumSize.height <= 1)
        } finally {
            waitForCondition { findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME).isEnabled }
            panel.dispose()
        }
    }

    fun testRequestResponseDividerUsesBorderForDragArea() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val splitter = findComponentByName(panel, MethodInvokePanel.REQUEST_RESPONSE_SPLITTER_NAME) as JBSplitter
            val divider = splitter.divider
            val dividerBorder = divider.border

            assertNotNull(dividerBorder)
            val borderInsets = dividerBorder.getBorderInsets(divider)
            assertEquals(0, borderInsets.top)
            assertEquals(1, borderInsets.bottom)
        } finally {
            panel.dispose()
        }
    }

    fun testShowingResponseRecordsViewedTostringInInvokeHistory() {
        val storage = InvokeRecordStorageService.getInstance(project)
        storage.appendRunning(InvokeRecordDTO(identity = "record-identity"))
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            panel.showResponse(createResponsePacket().apply { printResult = "viewed tostring" }, "test-connection", "record-identity")
            waitForCondition { storage.loadRecent().single().resultJson == "viewed tostring" }

            val record = storage.loadRecent().single()
            assertEquals("viewed tostring", record.resultJson)
            assertNull(record.resultJsonText)
        } finally {
            panel.dispose()
        }
    }

    fun testRunResultRecordsJsonOnlyAfterJsonTabIsSelected() {
        val viewedResults = mutableListOf<Pair<PrintResultType, String>>()
        val result = RunResult(project, "ok", null, null, null, ResultClassType.SIMPLE) { type, text ->
            viewedResults.add(type to text)
        }
        try {
            assertEquals(listOf(PrintResultType.TOSTRING to "ok"), viewedResults)

            val tabs = findComponentByType(result, JTabbedPane::class.java)
            tabs.selectedIndex = 1
            waitForCondition { viewedResults.any { it.first == PrintResultType.JSON } }

            assertEquals(PrintResultType.JSON, viewedResults.last().first)
            assertTrue(viewedResults.last().second.contains("\"result\""))
            assertTrue(viewedResults.last().second.contains("\"ok\""))
        } finally {
            result.dispose()
        }
    }

    fun testStartingNewRequestRestoresResponsePlaceholder() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            panel.showResponse(createResponsePacket(), "test-connection")
            findComponentByName(panel, "method-response-result-panel")

            panel.showRequestRunningForTest()

            findComponentByName(panel, MethodInvokePanel.RESPONSE_PLACEHOLDER_NAME)
            assertNull(findOptionalComponentByName(panel, "method-response-result-panel"))
        } finally {
            panel.dispose()
        }
    }

    fun testFirstResponseMovesResultAreaNearTop() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val splitter = findComponentByName(panel, MethodInvokePanel.REQUEST_RESPONSE_SPLITTER_NAME) as JBSplitter

            panel.showResponse(createResponsePacket(), "test-connection")

            assertEquals(MethodInvokePanel.RESULT_RESPONSE_PROPORTION, splitter.proportion, 0.001f)
        } finally {
            panel.dispose()
        }
    }

    fun testUserAdjustedResponseDividerIsKeptForLaterResponses() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val splitter = findComponentByName(panel, MethodInvokePanel.REQUEST_RESPONSE_SPLITTER_NAME) as JBSplitter
            panel.showResponse(createResponsePacket(), "test-connection")
            splitter.proportion = 0.5f

            panel.showResponse(createResponsePacket(), "test-connection")

            assertEquals(0.5f, splitter.proportion, 0.001f)
        } finally {
            panel.dispose()
        }
    }

    fun testUserAdjustedResponseDividerIsKeptForStreamingResponses() {
        val panel = MethodInvokePanel(project, createMethodDataContext(returnType = "reactor.core.publisher.Flux<String>"))
        try {
            val splitter = findComponentByName(panel, MethodInvokePanel.REQUEST_RESPONSE_SPLITTER_NAME) as JBSplitter
            panel.showResponse(createResponsePacket(), "test-connection")
            splitter.proportion = 0.5f

            panel.showStreamingResponseEvent(StreamingInvokeResponseEvent.next(1, "stream"))

            assertEquals(0.5f, splitter.proportion, 0.001f)
        } finally {
            panel.dispose()
        }
    }

    fun testConnectionRuntimeChangeDoesNotRebuildClassLoaderComboBox() {
        val projectState = ProjectState.getInstance(project)
        val classLoader = classLoaderItem("sun.misc.Launcher\$AppClassLoader", "18b4aac2")
        projectState.connectApplication(
            applicationName = "DemoApplication",
            pid = "123",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "test-connection",
        ).defaultClassLoader = classLoader
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val before = findComponentByName(panel, MethodInvokePanel.CLASSLOADER_COMBO_NAME) as ClassLoaderComboBox

            projectState.notifyConnectionRuntimeChanged("test-connection", ClientConnectState.RECONNECTING)

            val after = findComponentByName(panel, MethodInvokePanel.CLASSLOADER_COMBO_NAME) as ClassLoaderComboBox
            assertSame(before, after)
            assertSame(classLoader, after.selectedItem)
        } finally {
            panel.dispose()
            projectState.closeConnection("test-connection")
        }
    }

    fun testConnectedRuntimeChangeKeepsClassLoaderComboBoxAndRefreshesCurrentSelection() {
        val projectState = ProjectState.getInstance(project)
        val classLoader = classLoaderItem("sun.misc.Launcher\$AppClassLoader", "18b4aac2")
        projectState.connectApplication(
            applicationName = "DemoApplication",
            pid = "123",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "test-connection",
        ).defaultClassLoader = classLoader
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val before = findComponentByName(panel, MethodInvokePanel.CLASSLOADER_COMBO_NAME) as ClassLoaderComboBox

            projectState.notifyConnectionRuntimeChanged("test-connection", ClientConnectState.CONNECTED)

            val after = findComponentByName(panel, MethodInvokePanel.CLASSLOADER_COMBO_NAME) as ClassLoaderComboBox
            assertSame(before, after)
            assertSame(classLoader, after.selectedItem)
        } finally {
            panel.dispose()
            projectState.closeConnection("test-connection")
        }
    }

    fun testUserSelectingAnotherApplicationRebindsClassLoaderComboBoxToSelectedConnection() {
        val projectState = ProjectState.getInstance(project)
        val firstClassLoader = classLoaderItem("demo.FirstClassLoader", "first-loader")
        val secondClassLoader = classLoaderItem("demo.SecondClassLoader", "second-loader")
        projectState.connectApplication(
            applicationName = "FirstApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "first-connection",
        ).defaultClassLoader = firstClassLoader
        projectState.connectApplication(
            applicationName = "SecondApplication",
            pid = "2002",
            host = "127.0.0.1",
            port = 10003,
            httpPort = 10004,
            connectionId = "second-connection",
        ).defaultClassLoader = secondClassLoader
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val applicationComboBox =
                findComponentByName(panel, MethodInvokePanel.APPLICATION_COMBO_NAME) as JComboBox<*>
            applicationComboBox.selectedIndex = 1

            val classLoaderComboBox =
                findComponentByName(panel, MethodInvokePanel.CLASSLOADER_COMBO_NAME) as ClassLoaderComboBox

            assertEquals("second-connection", classLoaderConnectionId(classLoaderComboBox))
            assertSame(secondClassLoader, classLoaderComboBox.selectedItem)
        } finally {
            panel.dispose()
            projectState.closeConnection("first-connection")
            projectState.closeConnection("second-connection")
        }
    }

    fun testApplicationComboTooltipShowsApplicationModuleAndProject() {
        val projectState = ProjectState.getInstance(project)
        projectState.connectApplication(
            applicationName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            pid = "1001",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "test-connection",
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
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val applicationComboBox =
                findComponentByName(panel, MethodInvokePanel.APPLICATION_COMBO_NAME) as JComboBox<*>
            val tooltip = applicationComboBox.toolTipText

            assertTrue(tooltip.startsWith("<html>"))
            assertTrue(tooltip.contains("io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis"))
            assertTrue(tooltip.contains(DebugToolsBundle.message("attach.server.module")))
            assertTrue(tooltip.contains("debug-tools-test-spring-boot-mybatis"))
            assertTrue(tooltip.contains(DebugToolsBundle.message("attach.server.project")))
            assertTrue(tooltip.contains("debug-tools"))
            assertEquals(tooltip, connectionOptionTooltip(applicationComboBox.selectedItem))
        } finally {
            panel.dispose()
            projectState.closeConnection("test-connection")
            projectState.removeRunContext("1001")
        }
    }

    fun testConnectionStructureChangeRefreshesApplicationOptionsButKeepsSelection() {
        val projectState = ProjectState.getInstance(project)
        projectState.connectApplication(
            applicationName = "WrongApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "wrong-connection",
        ).defaultClassLoader = classLoaderItem("demo.WrongClassLoader", "wrong-loader")
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val applicationComboBox =
                findComponentByName(panel, MethodInvokePanel.APPLICATION_COMBO_NAME) as JComboBox<*>

            projectState.connectApplication(
                applicationName = "KingdeeApplication",
                pid = "2002",
                host = "127.0.0.1",
                port = 10003,
                httpPort = 10004,
                connectionId = "kingdee-connection",
            ).defaultClassLoader = classLoaderItem("demo.KingdeeClassLoader", "kingdee-loader")

            assertEquals(2, applicationComboBox.itemCount)
            assertTrue((0 until applicationComboBox.itemCount).any { index ->
                connectionOptionTooltip(applicationComboBox.getItemAt(index)).contains("KingdeeApplication")
            })
            val classLoaderComboBox =
                findComponentByName(panel, MethodInvokePanel.CLASSLOADER_COMBO_NAME) as ClassLoaderComboBox
            assertEquals("wrong-connection", classLoaderConnectionId(classLoaderComboBox))
        } finally {
            panel.dispose()
            projectState.closeConnection("wrong-connection")
            projectState.closeConnection("kingdee-connection")
        }
    }

    fun testStreamingResponseEmbedsPanelAndStopRestoresRunButton() {
        val panel = MethodInvokePanel(project, createMethodDataContext(returnType = "reactor.core.publisher.Flux<String>"))
        try {
            val runButton = findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton
            panel.showRequestRunningForTest()

            panel.showStreamingResponseEvent(
                StreamingInvokeResponseEvent.sse(
                    sequence = 1,
                    event = "message",
                    id = "evt-1",
                    retry = null,
                    data = """{"name":"Alice"}""",
                    dataClassName = "demo.UserEvent",
                )
            )

            assertFalse(runButton.isEnabled)
            val streamingPanel = panel.currentStreamingResponsePanelForTest()
                    ?: error("Streaming response panel not created")

            streamingPanel.cancelStreaming()

            assertTrue(runButton.isEnabled)
        } finally {
            panel.dispose()
        }
    }

    fun testStreamConfigIsAppliedToCreatedStreamingResponsePanel() {
        val panel = MethodInvokePanel(project, createMethodDataContext(returnType = "reactor.core.publisher.Flux<String>"))
        try {
            val defaultView =
                findComponentByName(panel, QuickDebugRequestPanel.STREAM_DEFAULT_VIEW_COMBO_NAME)
                        as com.intellij.openapi.ui.ComboBox<StreamDefaultView>
            val pathField =
                findComponentByName(panel, QuickDebugRequestPanel.STREAM_AGGREGATE_PATH_FIELD_NAME) as StreamAggregatePathField
            defaultView.item = StreamDefaultView.AGGREGATE
            pathField.setPath("$.content")

            panel.showStreamingResponseEvent(StreamingInvokeResponseEvent.next(1, """{"content":"好"}"""))

            val streamingPanel = panel.currentStreamingResponsePanelForTest()
                    ?: error("Streaming response panel not created")
            val tabs = findComponentByName(streamingPanel, StreamingInvokeResponsePanel.VIEW_TABS_NAME)
                    as com.intellij.ui.components.JBTabbedPane
            val aggregateResult = findComponentByName(streamingPanel, StreamingInvokeResponsePanel.AGGREGATE_RESULT_NAME)
                    as com.intellij.ui.components.JBTextArea

            assertEquals(StreamingInvokeResponsePanel.AGGREGATE_TAB_INDEX, tabs.selectedIndex)
            assertEquals("好", aggregateResult.text)
        } finally {
            panel.dispose()
        }
    }

    fun testReactiveConfigPathFieldKeepsNormalTextFieldHeight() {
        val panel = MethodInvokePanel(project, createMethodDataContext(returnType = "reactor.core.publisher.Mono<String>"))
        try {
            val tabs = findComponentByType(panel, JTabbedPane::class.java)
            tabs.selectedIndex = tabs.tabCount - 1
            panel.setSize(1400, 900)
            layoutTree(panel)

            val pathField =
                findComponentByName(panel, QuickDebugRequestPanel.STREAM_AGGREGATE_PATH_FIELD_NAME) as StreamAggregatePathField

            assertTrue(
                "Reactive Path input should keep normal text-field height instead of filling the tab",
                pathField.height <= pathField.preferredSize.height + 8,
            )
        } finally {
            panel.dispose()
        }
    }

    fun testReactiveConfigShowsExtractPathComment() {
        val comment = DebugToolsBundle.message("main.panel.stream.aggregate.path.comment")

        assertTrue(comment.contains("$.content"))
        assertTrue(comment.contains("$[agent_delta].content"))
    }

    fun testStreamingResponseCompleteRestoresRunButton() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val runButton = findComponentByName(panel, MethodInvokePanel.RUN_BUTTON_NAME) as JButton
            panel.showRequestRunningForTest()

            panel.showStreamingResponseEvent(
                StreamingInvokeResponseEvent(
                    sequence = 1,
                    kind = StreamingInvokeResponseEvent.Kind.COMPLETE,
                )
            )

            assertTrue(runButton.isEnabled)
        } finally {
            panel.dispose()
        }
    }

    fun testStreamCompleteUpdatesInvokeRecordStatus() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        val oldUserHome = System.getProperty("user.home")
        System.setProperty("user.home", Files.createTempDirectory("debug-tools-home").toString())
        DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled = true
        val storageService = InvokeRecordStorageService.getInstance(project)
        try {
            storageService.appendRunning(InvokeRecordDTO(identity = "record-identity"))
            val responseService = MethodInvokeResponseService.getInstance(project)
            responseService.register("request-identity", panel, "test-connection", "record-identity")

            responseService.handleStream(
                RunTargetMethodStreamResponsePacket().apply {
                    identity = "request-identity"
                    applicationName = "demo.DemoApplication"
                    eventType = RunTargetMethodStreamEventType.COMPLETE
                    duration = 55L
                }
            )

            val record = storageService.loadRecent().single()
            assertEquals(RunStatus.SUCCESS, record.status)
            assertEquals(55L, record.durationMillis)
        } finally {
            System.setProperty("user.home", oldUserHome)
            panel.dispose()
        }
    }

    fun testDisposedPanelLeavesNormalResponseForFallbackAndUpdatesMappedRecord() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        var panelDisposed = false
        val storageService = InvokeRecordStorageService.getInstance(project)
        try {
            storageService.appendRunning(InvokeRecordDTO(identity = "record-identity"))
            val responseService = MethodInvokeResponseService.getInstance(project)
            responseService.register("request-identity", panel, "test-connection", "record-identity")

            panel.dispose()
            panelDisposed = true

            val packet = createResponsePacket().apply {
                identity = "request-identity"
            }
            assertFalse(responseService.handle(packet))

            storageService.updateResponse(packet.identity, packet)

            val record = storageService.loadRecent().single()
            assertEquals("record-identity", record.identity)
            assertEquals(RunStatus.SUCCESS, record.status)
        } finally {
            if (!panelDisposed) {
                panel.dispose()
            }
        }
    }

    fun testRecoverPendingResponsesSendsRecoverPacketForConnection() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        val projectState = ProjectState.getInstance(project)
        val info = projectState.createConnectionInfo(
            applicationName = "demo.DemoApplication",
            pid = "pid",
            host = "127.0.0.1",
            port = 12345,
            connectionId = "recover-connection",
        )
        val channel = EmbeddedChannel()
        setClientChannel(info.client, channel)
        projectState.upsertConnectionInfo(info)
        try {
            val responseService = MethodInvokeResponseService.getInstance(project)
            responseService.register("request-identity", panel, info.connectionId, "record-identity")

            responseService.recoverPendingResponses(info.connectionId)

            val packet = waitForOutboundPacket(channel)
            assertTrue(packet is RecoverRunTargetMethodResponseRequestPacket)
            assertEquals("request-identity", (packet as RecoverRunTargetMethodResponseRequestPacket).identity)
        } finally {
            panel.dispose()
            projectState.removeConnectionInfo(info.connectionId)
            info.closeStateListener()
            info.client.stop()
        }
    }

    fun testStartingNewStreamingRequestClearsPreviousEvents() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            panel.showRequestRunningForTest()
            panel.showStreamingResponseEvent(StreamingInvokeResponseEvent.next(1, "first"))
            panel.showStreamingResponseEvent(
                StreamingInvokeResponseEvent(
                    sequence = 2,
                    kind = StreamingInvokeResponseEvent.Kind.COMPLETE,
                )
            )

            panel.showRequestRunningForTest()
            panel.showStreamingResponseEvent(StreamingInvokeResponseEvent.next(1, "second"))

            val eventList = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_NAME)
                    as JList<*>
            assertEquals(1, eventList.model.size)
            val event = eventList.model.getElementAt(0) as StreamingInvokeResponseEvent
            assertEquals("second", event.data)
        } finally {
            panel.dispose()
        }
    }

    fun testStartingNewRequestCancelsPreviousActiveStream() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            panel.showRequestRunningForTest()
            panel.showStreamingResponseEvent(
                StreamingInvokeResponseEvent.next(1, "first"),
                identity = "stream-to-cancel",
                connectionId = null,
            )
            val streamingPanel = panel.currentStreamingResponsePanelForTest()
                ?: error("Streaming response panel not created")

            panel.showRequestRunningForTest()

            val status = findComponentByName(streamingPanel, StreamingInvokeResponsePanel.STATUS_LABEL_NAME) as JLabel
            assertEquals(DebugToolsBundle.message("toolwindow.invoke.streaming.status.cancelled"), status.text)
        } finally {
            panel.dispose()
        }
    }

    fun testDisposeCancelsActiveStreamBeforeReleasingPanel() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        panel.showRequestRunningForTest()
        panel.showStreamingResponseEvent(
            StreamingInvokeResponseEvent.next(1, "first"),
            identity = "stream-to-cancel-on-dispose",
            connectionId = null,
        )
        val streamingPanel = panel.currentStreamingResponsePanelForTest()
            ?: error("Streaming response panel not created")

        panel.dispose()

        val status = findComponentByName(streamingPanel, StreamingInvokeResponsePanel.STATUS_LABEL_NAME) as JLabel
        assertEquals(DebugToolsBundle.message("toolwindow.invoke.streaming.status.cancelled"), status.text)
    }

    fun testRestoreFromRecordFillsRequestForm() {
        val panel = MethodInvokePanel(project, createMethodDataContext())
        try {
            val record = InvokeRecordDTO(
                identity = "record-1",
                parameterJson = """{"name":"history"}""",
                headers = linkedMapOf("X-Debug" to "history"),
                methodAroundName = "AroundScript",
            ).apply {
                formatRunDTO(
                    RunDTO().apply {
                        xxlJobParam = "job-history"
                        traceMethodDTO = io.github.future0923.debug.tools.common.dto.TraceMethodDTO().apply {
                            traceMethod = true
                            traceMaxDepth = 3
                        }
                    }
                )
            }

            panel.restoreFromRecord(record)

            val requestPanel = findComponentByType(panel, QuickDebugRequestPanel::class.java)
            val data = requestPanel.getFormData()
            assertEquals("""{"name":"history"}""", data.paramText)
            assertEquals("history", requestPanel.headerTablePanel.getHeaderMap(DataType.SELECTED)["X-Debug"])
            assertEquals("job-history", data.xxlJobParam)
            assertEquals(true, data.traceMethodDTO.traceMethod)
            assertEquals(3, data.traceMethodDTO.traceMaxDepth)
            assertEquals("", data.methodAroundName)
        } finally {
            panel.dispose()
        }
    }

    fun testRunTargetUsesStableMethodSnapshotAfterSourcePsiIsInvalidated() {
        val methodDataContext = createMethodDataContext()

        WriteCommandAction.runWriteCommandAction(project) {
            methodDataContext.psiMethod.delete()
        }

        val runDTO = MethodContextRunTargetSource(methodDataContext).buildBaseRunDTO()

        assertEquals("demo.Demo", runDTO.targetClassName)
        assertEquals("hello", runDTO.targetMethodName)
        assertEquals(listOf("String"), runDTO.targetMethodParameterTypes)

        val recordDTO = MethodContextRunTargetSource(methodDataContext).buildRecordDTO(
            runDTO = runDTO,
            identity = "record-1",
            paramText = """{"name":"debug"}""",
            methodAroundName = "",
            connectionId = "test-connection",
            startTimeMillis = 1L,
        )
        assertEquals("hello(String): String", recordDTO.methodSignature)
        assertEquals("(LString;)LString;", recordDTO.methodDescriptor)
    }

    /**
     * 构造最小 Java 方法上下文，让面板能够完整初始化请求区和工具栏。
     */
    private fun createMethodDataContext(
        returnType: String = "String",
        fileName: String = "Demo.java",
        className: String = "Demo",
    ): MethodDataContext {
        val file = myFixture.configureByText(
            fileName,
            """
                package demo;

                class $className {
                    $returnType hello(String name) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val psiClass: PsiClass = file.classes.single()
        val psiMethod = psiClass.methods.single()
        return MethodDataContext(ClassDataContext(psiClass), psiMethod)
    }

    private fun createControllerMethodDataContext(): MethodDataContext {
        val file = myFixture.configureByText(
            "DemoController.java",
            """
                package demo;

                import org.springframework.web.bind.annotation.*;

                @RestController
                class DemoController {
                    @GetMapping("/demo/{id}")
                    String hello(
                            @PathVariable Long id,
                            @RequestParam Boolean dryRun,
                            @RequestHeader("X-Trace-Id") String traceId,
                            @RequestBody Request req) {
                        return null;
                    }
                }

                class Request {
                    public String name;
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val psiClass: PsiClass = file.classes.first { it.name == "DemoController" }
        val psiMethod = psiClass.methods.single()
        DebugToolsGlobalSettingState.getInstance().putMethodParamCache(
            DebugToolsActionUtil.genCacheKey(psiClass, psiMethod),
            io.github.future0923.debug.tools.idea.model.ParamCache(
                paramContent = controllerParamJson()
            )
        )
        return MethodDataContext(ClassDataContext(psiClass), psiMethod)
    }

    private fun createUrlencodedControllerMethodDataContext(): MethodDataContext {
        val file = myFixture.configureByText(
            "LoginController.java",
            """
                package demo;

                import org.springframework.http.MediaType;
                import org.springframework.web.bind.annotation.*;

                @RestController
                class LoginController {
                    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                    String login(@RequestParam String username, @RequestParam String password) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val psiClass: PsiClass = file.classes.first { it.name == "LoginController" }
        val psiMethod = psiClass.methods.single()
        DebugToolsGlobalSettingState.getInstance().putMethodParamCache(
            DebugToolsActionUtil.genCacheKey(psiClass, psiMethod),
            io.github.future0923.debug.tools.idea.model.ParamCache(
                paramContent = """
                    {
                      "username": {"type": "simple", "content": "future"},
                      "password": {"type": "simple", "content": "secret"}
                    }
                """.trimIndent()
            )
        )
        return MethodDataContext(ClassDataContext(psiClass), psiMethod)
    }

    private fun createPlainPostRequestParamControllerMethodDataContext(): MethodDataContext {
        val file = myFixture.configureByText(
            "SearchController.java",
            """
                package demo;

                import org.springframework.web.bind.annotation.*;

                @RestController
                class SearchController {
                    @PostMapping("/search")
                    String search(@RequestParam String keyword, @RequestParam Integer page) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val psiClass: PsiClass = file.classes.first { it.name == "SearchController" }
        val psiMethod = psiClass.methods.single()
        DebugToolsGlobalSettingState.getInstance().putMethodParamCache(
            DebugToolsActionUtil.genCacheKey(psiClass, psiMethod),
            io.github.future0923.debug.tools.idea.model.ParamCache(
                paramContent = """
                    {
                      "keyword": {"type": "simple", "content": "debug"},
                      "page": {"type": "simple", "content": 2}
                    }
                """.trimIndent()
            )
        )
        return MethodDataContext(ClassDataContext(psiClass), psiMethod)
    }

    private fun createPlainBodyControllerMethodDataContext(): MethodDataContext {
        val file = myFixture.configureByText(
            "PlainBodyController.java",
            """
                package demo;

                import org.springframework.web.bind.annotation.*;

                @RestController
                class PlainBodyController {
                    @PostMapping("/plain")
                    String submit(@RequestBody String req) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val psiClass: PsiClass = file.classes.first { it.name == "PlainBodyController" }
        val psiMethod = psiClass.methods.single()
        DebugToolsGlobalSettingState.getInstance().putMethodParamCache(
            DebugToolsActionUtil.genCacheKey(psiClass, psiMethod),
            io.github.future0923.debug.tools.idea.model.ParamCache(
                paramContent = """
                    {
                      "req": {"type": "simple", "content": "plain text body"}
                    }
                """.trimIndent()
            )
        )
        return MethodDataContext(ClassDataContext(psiClass), psiMethod)
    }

    private fun createMultipartControllerMethodDataContext(): MethodDataContext {
        val file = myFixture.configureByText(
            "UploadController.java",
            """
                package demo;

                import org.springframework.http.MediaType;
                import org.springframework.web.bind.annotation.*;
                import org.springframework.web.multipart.MultipartFile;

                @RestController
                @RequestMapping("/http")
                class UploadController {
                    @PostMapping(path = "/post/form-data", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
                    String postFormData(
                            @RequestParam String username,
                            @RequestParam Integer age,
                            @RequestParam MultipartFile file) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val psiClass: PsiClass = file.classes.first { it.name == "UploadController" }
        val psiMethod = psiClass.methods.single()
        DebugToolsGlobalSettingState.getInstance().putMethodParamCache(
            DebugToolsActionUtil.genCacheKey(psiClass, psiMethod),
            io.github.future0923.debug.tools.idea.model.ParamCache(
                paramContent = """
                    {
                      "username": {"type": "simple", "content": "future"},
                      "age": {"type": "simple", "content": 18},
                      "file": {"type": "simple", "content": "/tmp/debug-tools-upload.png"}
                    }
                """.trimIndent()
            )
        )
        return MethodDataContext(ClassDataContext(psiClass), psiMethod)
    }

    private fun controllerParamJson(): String {
        return """
            {
              "id": {"type": "simple", "content": 1001},
              "dryRun": {"type": "simple", "content": true},
              "traceId": {"type": "simple", "content": "trace-1"},
              "req": {"type": "json_entity", "content": {"name": "debug"}}
            }
        """.trimIndent()
    }

    private fun createResponsePacket(): RunTargetMethodResponsePacket {
        return RunTargetMethodResponsePacket().apply {
            resultFlag = Packet.SUCCESS
            applicationName = "demo.DemoApplication"
            className = "demo.Demo"
            methodName = "hello"
            methodParameterTypes = listOf("java.lang.String")
            resultClassType = ResultClassType.SIMPLE
            printResult = "ok"
            duration = 1L
        }
    }

    private fun setClientChannel(client: io.github.future0923.debug.tools.idea.client.socket.DebugToolsTcpClient, channel: EmbeddedChannel) {
        val field = client.javaClass.getDeclaredField("channel").apply {
            isAccessible = true
        }
        field.set(client, channel)
    }

    private fun waitForOutboundPacket(channel: EmbeddedChannel): Any {
        val deadline = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < deadline) {
            val packet = channel.readOutbound<Any>()
            if (packet != null) {
                return packet
            }
            Thread.sleep(50)
        }
        error("Timed out waiting for outbound packet")
    }

    private fun waitForCondition(failureMessage: () -> String = { "" }, condition: () -> Boolean) {
        repeat(50) {
            waitForEdtEvents()
            if (condition()) {
                return
            }
            Thread.sleep(50)
        }
        assertTrue(failureMessage(), condition())
    }

    private fun waitForConvertButton(panel: MethodInvokePanel): JComponent {
        waitForCondition {
            findOptionalComponentByName(panel, MethodInvokePanel.CONVERT_HTTP_BUTTON_NAME) != null
        }
        return findComponentByName(panel, MethodInvokePanel.CONVERT_HTTP_BUTTON_NAME)
    }

    private fun clickHttpSwitch(component: JComponent) {
        @Suppress("UNCHECKED_CAST")
        val action = component.getClientProperty(MethodInvokePanel.HTTP_SWITCH_ACTION_PROPERTY) as? () -> Unit
            ?: error("No switch action on ${component.name}")
        action()
        waitForEdtEvents()
    }

    private fun setLanguageText(field: LanguageTextField, text: String) {
        WriteCommandAction.runWriteCommandAction(project) {
            field.text = text
        }
    }

    private fun waitForEdtEvents() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeAndWait { }
        } else {
            UIUtil.dispatchAllInvocationEvents()
        }
    }

    private fun classLoaderItem(name: String, identity: String): io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes.Item {
        return io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes.Item().apply {
            this.name = name
            this.identity = identity
        }
    }

    private fun classLoaderConnectionId(comboBox: ClassLoaderComboBox): String {
        val field = ClassLoaderComboBox::class.java.getDeclaredField("connectionId").apply {
            isAccessible = true
        }
        return field.get(comboBox) as String
    }

    private fun connectionOptionTooltip(option: Any?): String {
        if (option == null) return ""
        val method = option.javaClass.getMethod("getTooltipText")
        return method.invoke(option) as? String ?: ""
    }

    private fun methodToolbarActionTexts(panel: MethodInvokePanel): List<String?> {
        return methodToolbarActions(panel).map { it.templatePresentation.text }
    }

    private fun methodToolbarActions(panel: MethodInvokePanel): List<AnAction> {
        val toolbar = findComponentByName(panel, MethodInvokePanel.PAGE_TOOLBAR_NAME)
        @Suppress("UNCHECKED_CAST")
        return toolbar.getClientProperty(MethodInvokePanel.PAGE_ACTION_OBJECTS_PROPERTY) as List<AnAction>
    }

    private fun copyCurlAction(panel: MethodInvokePanel): AnAction {
        return methodToolbarActions(panel).first { it.javaClass.name.endsWith("CopyCurlAction") }
    }

    private fun actionEvent(action: AnAction): AnActionEvent {
        return AnActionEvent.createFromAnAction(
            action,
            null,
            "MethodInvokePanelTest",
            DataContext { null },
        )
    }

    private fun clipboardText(): String? {
        return com.intellij.openapi.ide.CopyPasteManager.getInstance()
            .getContents(DataFlavor.stringFlavor) as? String
    }

    private fun setClipboardText(text: String) {
        com.intellij.openapi.ide.CopyPasteManager.getInstance().setContents(StringSelection(text))
    }

    private fun projectNotifications(): Array<Notification> {
        return NotificationsManager.getNotificationsManager()
            .getNotificationsOfType(Notification::class.java, project)
    }

    private fun methodHeaderRows(panel: MethodInvokePanel): List<Triple<HeaderDisplaySource, String, String>> {
        val headerPanel = methodHeaderPanel(panel)
        return headerRows(headerPanel)
    }

    private fun headerRows(headerPanel: HeaderTablePanel): List<Triple<HeaderDisplaySource, String, String>> {
        return (0 until headerPanel.getTable().rowCount).map { row ->
            Triple(
                headerPanel.sourceAt(row),
                headerPanel.getValueAt(row, 1)?.toString().orEmpty(),
                headerPanel.getValueAt(row, 2)?.toString().orEmpty(),
            )
        }
    }

    private fun methodHeaderPanel(panel: MethodInvokePanel): HeaderTablePanel {
        val requestPanel = findComponentByType(panel, QuickDebugRequestPanel::class.java)
        return requestPanel.headerTablePanel
    }

    private fun methodHeaderRowIndex(
        headerPanel: HeaderTablePanel,
        key: String,
        source: HeaderDisplaySource? = null,
    ): Int {
        return (0 until headerPanel.getTable().rowCount).firstOrNull { row ->
            headerPanel.getValueAt(row, 1)?.toString() == key && (source == null || headerPanel.sourceAt(row) == source)
        } ?: error("Header row `$key` not found")
    }

    private fun clickHeaderRowAction(headerPanel: HeaderTablePanel, row: Int, buttonIndex: Int = 0) {
        val table = headerPanel.getTable()
        assertTrue(table.editCellAt(row, 3))
        @Suppress("UNCHECKED_CAST")
        val actions = (table.editorComponent as JComponent)
            .getClientProperty(HeaderTablePanel.ACTION_OBJECTS_PROPERTY) as List<AnAction>
        val action = actions[buttonIndex]
        action.actionPerformed(
            AnActionEvent.createFromAnAction(action, null, "MethodInvokePanelTest", DataContext { null })
        )
    }

    private fun rowActionsAt(headerPanel: HeaderTablePanel, row: Int): List<AnAction> {
        val table = headerPanel.getTable()
        val renderer = table.getCellRenderer(row, 3)
        val panel = renderer.getTableCellRendererComponent(table, null, false, false, row, 3) as JComponent
        @Suppress("UNCHECKED_CAST")
        return panel.getClientProperty(HeaderTablePanel.ACTION_OBJECTS_PROPERTY) as List<AnAction>
    }

    private fun invokeHttpResponseStatusColor(statusCode: Int?): Color {
        return HttpResponsePanel.httpResponseStatusColor(statusCode)
    }

    private fun invokeHttpResponseTimeColor(durationMillis: Long): Color {
        return HttpResponsePanel.httpResponseTimeColor(durationMillis)
    }

    private fun invokeFormatHttpBodySize(body: String): String {
        return HttpResponsePanel.formatHttpBodySize(body)
    }

    private fun JRadioButton.clientPropertyMode(): HttpResponseBodyViewerMode {
        return getClientProperty(HttpResponsePanel.HTTP_RESPONSE_BODY_VIEWER_MODE_PROPERTY) as HttpResponseBodyViewerMode
    }

    private fun assertTableContains(table: JTable, expectedName: String, expectedValue: String) {
        val rows = (0 until table.rowCount).map { row ->
            table.getValueAt(row, 0).toString() to table.getValueAt(row, 1).toString()
        }
        assertTrue(
            "Expected table `${table.name}` to contain `$expectedName -> $expectedValue`, actual rows: $rows",
            rows.any { (name, value) -> name == expectedName && value == expectedValue },
        )
    }

    /**
     * 递归查找 Swing 组件，测试只依赖面板公开的稳定组件 name。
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

    private fun findOptionalComponentByName(component: JComponent, name: String): JComponent? {
        if (component.name == name) {
            return component
        }
        for (child in component.components) {
            if (child is JComponent) {
                val found = findOptionalComponentByName(child, name)
                if (found != null) {
                    return found
                }
            }
        }
        return null
    }

    private fun isDescendantOf(component: JComponent, ancestor: JComponent): Boolean {
        var parent = component.parent
        while (parent != null) {
            if (parent === ancestor) {
                return true
            }
            parent = parent.parent
        }
        return false
    }

    private fun <T : JComponent> findAncestorByType(component: JComponent, type: Class<T>): T? {
        var parent = component.parent
        while (parent != null) {
            if (type.isInstance(parent)) {
                return type.cast(parent)
            }
            parent = parent.parent
        }
        return null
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
        error("Component `${type.simpleName}` not found")
    }

    private fun <T : JComponent> findOptionalComponentByType(component: JComponent, type: Class<T>): T? {
        if (type.isInstance(component)) {
            return type.cast(component)
        }
        for (child in component.components) {
            if (child is JComponent) {
                val found = findOptionalComponentByType(child, type)
                if (found != null) {
                    return found
                }
            }
        }
        return null
    }

    private fun layoutTree(component: Container) {
        component.doLayout()
        component.components.forEach {
            if (it is Container) {
                layoutTree(it)
            }
        }
    }
}
