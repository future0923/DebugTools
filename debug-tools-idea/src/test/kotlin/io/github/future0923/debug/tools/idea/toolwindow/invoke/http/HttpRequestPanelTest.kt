package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.ui.editor.JsonEditor
import io.github.future0923.debug.tools.idea.ui.editor.TextEditor
import io.github.future0923.debug.tools.idea.ui.editor.XmlBodyEditor
import io.github.future0923.debug.tools.idea.ui.tab.TabTitleComponent
import java.awt.Container
import java.awt.event.MouseEvent
import javax.swing.JComboBox
import javax.swing.JPanel
import javax.swing.JRadioButton
import javax.swing.JTabbedPane
import javax.swing.JTable

/**
 * 校验 HTTP 请求编辑区按请求方法选择更合适的默认标签页。
 */
class HttpRequestPanelTest : BasePlatformTestCase() {

    fun testGetRequestOpensParamsTabByDefault() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.GET,
            ),
        )
        try {
            val tabs = findComponentByName(panel, HttpRequestPanel.TABS_NAME) as JTabbedPane

            assertEquals(0, tabs.selectedIndex)
        } finally {
            panel.dispose()
        }
    }

    fun testPostRequestKeepsBodyTabByDefault() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val tabs = findComponentByName(panel, HttpRequestPanel.TABS_NAME) as JTabbedPane

            assertEquals(2, tabs.selectedIndex)
        } finally {
            panel.dispose()
        }
    }

    fun testJsonTextAndXmlBodyModesUseMatchingEditorsAndReturnSelectedContentType() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(
                    body = ControllerHttpBody.json("""{"name":"debug"}"""),
                ),
                method = HttpMethod.POST,
            ),
        )
        try {
            val jsonMode = findComponentByName(panel, HttpRequestPanel.BODY_JSON_MODE_NAME) as JRadioButton
            val textMode = findComponentByName(panel, HttpRequestPanel.BODY_TEXT_MODE_NAME) as JRadioButton
            val xmlMode = findComponentByName(panel, HttpRequestPanel.BODY_XML_MODE_NAME) as JRadioButton
            val jsonEditor = findComponentByName(panel, HttpRequestPanel.BODY_JSON_EDITOR_NAME) as JsonEditor
            val textEditor = findComponentByName(panel, HttpRequestPanel.BODY_TEXT_EDITOR_NAME) as TextEditor
            val xmlEditor = findComponentByName(panel, HttpRequestPanel.BODY_XML_EDITOR_NAME) as XmlBodyEditor

            assertTrue(jsonMode.isSelected)
            assertTrue(jsonEditor.isVisible)
            assertFalse(textEditor.isVisible)
            assertFalse(xmlEditor.isVisible)
            assertEquals("application/json; charset=UTF-8", panel.input().body.contentType)

            textMode.doClick()
            assertTrue(textMode.isSelected)
            assertFalse(jsonEditor.isVisible)
            assertTrue(textEditor.isVisible)
            assertFalse(xmlEditor.isVisible)
            assertEquals(ControllerHttpBodyMode.TEXT, panel.input().body.mode)
            assertEquals("text/plain; charset=UTF-8", panel.input().body.contentType)

            xmlMode.doClick()
            assertTrue(xmlMode.isSelected)
            assertFalse(jsonEditor.isVisible)
            assertFalse(textEditor.isVisible)
            assertTrue(xmlEditor.isVisible)
            assertEquals(ControllerHttpBodyMode.XML, panel.input().body.mode)
            assertEquals("application/xml; charset=UTF-8", panel.input().body.contentType)
        } finally {
            panel.dispose()
        }
    }

    fun testSwitchingTextualBodyModesKeepsCurrentBodyText() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(
                    body = ControllerHttpBody.json("""{"name":"debug"}"""),
                ),
                method = HttpMethod.POST,
            ),
        )
        try {
            val jsonMode = findComponentByName(panel, HttpRequestPanel.BODY_JSON_MODE_NAME) as JRadioButton
            val textMode = findComponentByName(panel, HttpRequestPanel.BODY_TEXT_MODE_NAME) as JRadioButton
            val xmlMode = findComponentByName(panel, HttpRequestPanel.BODY_XML_MODE_NAME) as JRadioButton
            val jsonEditor = findComponentByName(panel, HttpRequestPanel.BODY_JSON_EDITOR_NAME) as JsonEditor
            val textEditor = findComponentByName(panel, HttpRequestPanel.BODY_TEXT_EDITOR_NAME) as TextEditor
            val xmlEditor = findComponentByName(panel, HttpRequestPanel.BODY_XML_EDITOR_NAME) as XmlBodyEditor

            jsonEditor.setRawText("<request><name>debug</name></request>")
            xmlMode.doClick()
            assertEquals("<request><name>debug</name></request>", xmlEditor.text)

            xmlEditor.setRawText("plain body")
            textMode.doClick()
            assertEquals("plain body", textEditor.text)

            textEditor.setText("""{"name":"debug"}""")
            jsonMode.doClick()
            assertTrue(jsonEditor.text.contains("\"name\""))
            assertEquals(ControllerHttpBodyMode.JSON, panel.input().body.mode)
        } finally {
            panel.dispose()
        }
    }

    fun testPostRequestWithOnlyParamsOpensParamsTabByDefault() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(
                    query = listOf(HttpInputParameter("keyword", "keyword")),
                ),
                input = ControllerHttpInput(
                    query = mapOf("keyword" to "debug"),
                ),
                method = HttpMethod.POST,
            ),
        )
        try {
            val tabs = findComponentByName(panel, HttpRequestPanel.TABS_NAME) as JTabbedPane

            assertEquals(HttpRequestPanel.PARAMS_TAB_INDEX, tabs.selectedIndex)
        } finally {
            panel.dispose()
        }
    }

    fun testUrlencodedInitialParametersSelectUrlencodedBody() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(
                    urlencoded = listOf(
                        HttpInputParameter("username", "username"),
                        HttpInputParameter("password", "password"),
                    ),
                ),
                input = ControllerHttpInput(
                    body = ControllerHttpBody.urlencoded(
                        linkedMapOf("username" to "future", "password" to "secret"),
                    ),
                ),
                method = HttpMethod.POST,
            ),
        )
        try {
            val tabs = findComponentByName(panel, HttpRequestPanel.TABS_NAME) as JTabbedPane
            val urlencodedMode = findComponentByName(panel, HttpRequestPanel.BODY_URLENCODED_MODE_NAME) as JRadioButton
            val urlencodedTable =
                findComponentByName(panel, HttpRequestPanel.BODY_URLENCODED_TABLE_NAME) as HttpParameterTablePanel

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

    fun testBinaryBodyInitialFilePathIsSelectedAndReturned() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(
                    body = ControllerHttpBody.binary("/tmp/debug-tools.bin"),
                ),
                method = HttpMethod.POST,
            ),
        )
        try {
            val binaryMode = findComponentByName(panel, HttpRequestPanel.BODY_BINARY_MODE_NAME) as JRadioButton
            val binaryField =
                findComponentByName(panel, HttpRequestPanel.BODY_BINARY_FILE_FIELD_NAME) as TextFieldWithBrowseButton

            assertTrue(binaryMode.isSelected)
            assertEquals("/tmp/debug-tools.bin", binaryField.text)
            assertEquals("/tmp/debug-tools.bin", panel.input().body.binaryFilePath)
        } finally {
            panel.dispose()
        }
    }

    fun testRequestTabsShowCountsAndBodyMarkerForFilledHttpInput() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(
                    path = listOf(HttpInputParameter("id", "id")),
                    query = listOf(HttpInputParameter("keyword", "keyword")),
                    header = listOf(HttpInputParameter("X-Trace-Id", "traceId")),
                ),
                input = ControllerHttpInput(
                    path = linkedMapOf("id" to "1"),
                    query = linkedMapOf("keyword" to "debug"),
                    headers = linkedMapOf("X-Trace-Id" to "abc"),
                    body = ControllerHttpBody.json("""{"name":"debug"}"""),
                ),
                method = HttpMethod.POST,
            ),
        )
        try {
            val tabs = findComponentByName(panel, HttpRequestPanel.TABS_NAME) as JTabbedPane
            val paramsTab = tabs.getTabComponentAt(HttpRequestPanel.PARAMS_TAB_INDEX) as TabTitleComponent
            val headerTab = tabs.getTabComponentAt(HttpRequestPanel.HEADER_TAB_INDEX) as TabTitleComponent
            val bodyTab = tabs.getTabComponentAt(HttpRequestPanel.BODY_TAB_INDEX) as TabTitleComponent

            assertEquals("Params", paramsTab.titleText())
            assertEquals("(2)", paramsTab.badgeText())
            assertEquals("Header", headerTab.titleText())
            assertEquals("(1)", headerTab.badgeText())
            assertEquals("Body", bodyTab.titleText())
            assertEquals("●", bodyTab.badgeText())
        } finally {
            panel.dispose()
        }
    }

    fun testBodyModeSelectorExpandsPreferredHeightWhenNarrow() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val urlencodedMode = findComponentByName(panel, HttpRequestPanel.BODY_URLENCODED_MODE_NAME) as JRadioButton
            val selector = urlencodedMode.parent as Container
            selector.setSize(260, 1000)

            val buttonSingleLineHeight = selector.components
                .filterIsInstance<JRadioButton>()
                .maxOf { it.preferredSize.height }
            val singleLineHeight = buttonSingleLineHeight + selector.insets.top + selector.insets.bottom

            assertTrue(selector.preferredSize.height > singleLineHeight)
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataTableReadsTypeBetweenKeyAndValueColumns() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataMode = findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_MODE_NAME) as JRadioButton
            formDataMode.doClick()
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel

            formDataTable.addRowData("keyword", "123")
            formDataTable.addRowData("upload", HttpFormDataValueType.FILE, "/tmp/debug-tools.txt")
            formDataTable.addRowData(false, "disabled", HttpFormDataValueType.TEXT, "ignored")
            formDataTable.addRowData(true, "", HttpFormDataValueType.TEXT, "ignored")
            val table = formDataTable.getTable() as JTable

            assertEquals(HttpFormDataValueType.TEXT, table.getValueAt(0, 2))
            assertEquals("123", table.getValueAt(0, 3))

            val items = formDataTable.getSelectedItems(stopEditing = true)
            assertEquals(2, items.size)
            assertEquals("keyword", items[0].key)
            assertEquals(HttpFormDataValueType.TEXT, items[0].valueType)
            assertEquals("123", items[0].value)
            assertEquals("upload", items[1].key)
            assertEquals(HttpFormDataValueType.FILE, items[1].valueType)
            assertEquals("/tmp/debug-tools.txt", items[1].value)
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataInitialLegacyMapValuesAreShownAsTextItems() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(
                    body = ControllerHttpBody(
                        mode = ControllerHttpBodyMode.FORM_DATA,
                        form = linkedMapOf("keyword" to "123"),
                    ),
                ),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel

            val items = formDataTable.getSelectedItems(stopEditing = true)
            assertEquals(1, items.size)
            assertEquals("keyword", items[0].key)
            assertEquals(HttpFormDataValueType.TEXT, items[0].valueType)
            assertEquals("123", items[0].value)
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataInitialParametersKeepEmptyFileRowsVisible() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(
                    formData = listOf(
                        HttpInputParameter("username", "username", HttpFormDataValueType.TEXT),
                        HttpInputParameter("age", "age", HttpFormDataValueType.TEXT),
                        HttpInputParameter("file", "file", HttpFormDataValueType.FILE),
                    ),
                ),
                input = ControllerHttpInput(
                    body = ControllerHttpBody.formData(
                        listOf(
                            HttpFormDataItem(true, "username", HttpFormDataValueType.TEXT, "123"),
                            HttpFormDataItem(true, "age", HttpFormDataValueType.TEXT, "0"),
                            HttpFormDataItem(true, "file", HttpFormDataValueType.FILE, ""),
                        )
                    ),
                ),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataMode = findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_MODE_NAME) as JRadioButton
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel
            val table = formDataTable.getTable()

            assertTrue(formDataMode.isSelected)
            assertEquals(3, table.rowCount)
            assertEquals("file", table.getValueAt(2, 1))
            assertEquals(HttpFormDataValueType.FILE, table.getValueAt(2, 2))
            assertEquals("", table.getValueAt(2, 3))
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataTableDoesNotExposePairConvertAction() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel

            assertEquals(0, formDataTable.rightActionGroup.getChildren(null).size)
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataValueEditorSwitchesByType() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel
            formDataTable.addRowData("keyword", HttpFormDataValueType.TEXT, "123")
            formDataTable.addRowData("upload", HttpFormDataValueType.FILE, "/tmp/debug-tools.txt")
            val table = formDataTable.getTable()

            assertTrue(table.editCellAt(0, 3))
            assertFalse(table.editorComponent is TextFieldWithBrowseButton)
            table.cellEditor.stopCellEditing()

            assertTrue(table.editCellAt(1, 3))
            assertTrue(table.editorComponent is TextFieldWithBrowseButton)
            table.cellEditor.stopCellEditing()
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataTypeSelectionCommitsImmediately() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel
            formDataTable.addRowData("file", HttpFormDataValueType.TEXT, "")
            val table = formDataTable.getTable()

            assertTrue(table.editCellAt(0, 2))
            val comboBox = table.editorComponent as JComboBox<*>
            comboBox.selectedItem = HttpFormDataValueType.FILE

            assertFalse(table.isEditing)
            assertEquals(HttpFormDataValueType.FILE, table.getValueAt(0, 2))
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataValueEditorStartsWithSingleClick() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel
            formDataTable.addRowData("upload", HttpFormDataValueType.FILE, "/tmp/debug-tools.txt")
            val table = formDataTable.getTable()
            val singleClick = MouseEvent(
                table,
                MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(),
                0,
                1,
                1,
                1,
                false,
            )

            assertTrue(table.editCellAt(0, 3, singleClick))
            assertTrue(table.editorComponent is TextFieldWithBrowseButton)
            table.cellEditor.stopCellEditing()
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataFileValueRendererKeepsBrowseButtonVisible() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel
            formDataTable.addRowData("keyword", HttpFormDataValueType.TEXT, "123")
            formDataTable.addRowData("upload", HttpFormDataValueType.FILE, "/tmp/debug-tools.txt")
            val table = formDataTable.getTable()

            val textRenderer = table.getCellRenderer(0, 3)
                .getTableCellRendererComponent(table, table.getValueAt(0, 3), false, false, 0, 3)
            val fileRenderer = table.getCellRenderer(1, 3)
                .getTableCellRendererComponent(table, table.getValueAt(1, 3), false, false, 1, 3)

            assertFalse(textRenderer is TextFieldWithBrowseButton)
            assertTrue(fileRenderer is TextFieldWithBrowseButton)
            assertEquals("/tmp/debug-tools.txt", (fileRenderer as TextFieldWithBrowseButton).text)
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataTableStopsEditingWhenBlankAreaIsClicked() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel
            formDataTable.addRowData("file", HttpFormDataValueType.TEXT, "")
            val table = formDataTable.getTable()
            val blankClick = MouseEvent(
                formDataTable,
                MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(),
                0,
                1,
                1,
                1,
                false,
            )

            assertTrue(table.editCellAt(0, 2))
            formDataTable.mouseListeners.forEach { it.mousePressed(blankClick) }

            assertFalse(table.isEditing)
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataTableStopsEditingWhenOutsideComponentIsClicked() {
        val panel = HttpRequestPanel(
            project,
            ControllerHttpInputSnapshot(
                parameters = ControllerHttpParameters(),
                input = ControllerHttpInput(),
                method = HttpMethod.POST,
            ),
        )
        try {
            val formDataTable =
                findComponentByName(panel, HttpRequestPanel.BODY_FORM_DATA_TABLE_NAME) as HttpFormDataTablePanel
            formDataTable.addRowData("file", HttpFormDataValueType.TEXT, "")
            val table = formDataTable.getTable()
            val outside = JPanel()
            val outsideClick = MouseEvent(
                outside,
                MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(),
                0,
                1,
                1,
                1,
                false,
            )

            assertTrue(table.editCellAt(0, 2))
            formDataTable.stopEditingForOutsideMouseEvent(outsideClick)

            assertFalse(table.isEditing)
        } finally {
            panel.dispose()
        }
    }

    fun testFormDataFileValueBrowseIconClickWritesSelectedPathDirectly() {
        val formDataTable = HttpFormDataTablePanel(project) { "/tmp/selected.txt" }
        formDataTable.addRowData("upload", HttpFormDataValueType.FILE, "")
        val table = formDataTable.getTable()
        table.setSize(420, 80)
        table.doLayout()
        val valueCell = table.getCellRect(0, 3, true)
        val browseClick = MouseEvent(
            table,
            MouseEvent.MOUSE_PRESSED,
            System.currentTimeMillis(),
            0,
            valueCell.x + valueCell.width - 4,
            valueCell.y + valueCell.height / 2,
            1,
            false,
        )

        table.mouseListeners.forEach { it.mousePressed(browseClick) }

        assertEquals("/tmp/selected.txt", table.getValueAt(0, 3))
    }

    private fun findComponentByName(component: java.awt.Component, name: String): java.awt.Component? {
        if (component.name == name) {
            return component
        }
        if (component is java.awt.Container) {
            component.components.forEach { child ->
                findComponentByName(child, name)?.let { return it }
            }
        }
        return null
    }
}
