package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * 校验 file 协议 content 字段可以被文件选择器替换。
 */
class DebugToolsJsonFileContentChooserTest : BasePlatformTestCase() {

    fun testFindsFileContentStringValue() {
        val file = myFixture.configureByText(
            MainJsonEditor.FILE_NAME,
            """
                {
                    "file": {
                        "type": "file",
                        "content": "<caret>"
                    }
                }
            """.trimIndent(),
        )
        val offset = myFixture.editor.caretModel.offset

        val value = DebugToolsJsonFileContentChooser.findFileContentValue(project, myFixture.editor.document, offset)

        assertNotNull(value)
        assertEquals("\"\"", value!!.valueRange.substring(file.text))
        assertEquals("", value.value)
    }

    fun testFindsFileContentNullValue() {
        val file = myFixture.configureByText(
            MainJsonEditor.FILE_NAME,
            """
                {
                    "file": {
                        "type": "file",
                        "content": nu<caret>ll
                    }
                }
            """.trimIndent(),
        )
        val offset = myFixture.editor.caretModel.offset

        val value = DebugToolsJsonFileContentChooser.findFileContentValue(project, myFixture.editor.document, offset)

        assertNotNull(value)
        assertEquals("null", value!!.valueRange.substring(file.text))
        assertEquals("", value.value)
    }

    fun testFindsJsonEntityFileFieldStringValue() {
        val file = myFixture.configureByText(
            MainJsonEditor.FILE_NAME,
            """
                {
                    "dto": {
                        "type": "json_entity",
                        "content": {
                            "file": "/old<caret>/path"
                        }
                    }
                }
            """.trimIndent(),
        )
        val offset = myFixture.editor.caretModel.offset

        val value = DebugToolsJsonFileContentChooser.findPropertyStringValue(project, myFixture.editor.document, offset)

        assertNotNull(value)
        assertEquals("\"/old/path\"", value!!.valueRange.substring(file.text))
        assertEquals("/old/path", value.value)
    }
}
