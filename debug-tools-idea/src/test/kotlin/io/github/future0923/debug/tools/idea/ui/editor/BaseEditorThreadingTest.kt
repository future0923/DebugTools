package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * 校验嵌入式编辑器初始化时的 caret/scroll 操作符合新版 IntelliJ 线程访问规则。
 */
class BaseEditorThreadingTest : BasePlatformTestCase() {

    fun testEditorCanInitializeOnEdtWithoutReadAccessAssertion() {
        val editorField = JsonEditor(project, "{}")
        try {
            editorField.addNotify()
            editorField.validate()
            assertNotNull(editorField.editor)
        } finally {
            editorField.removeNotify()
        }
    }

    fun testMoveToTopUsesWriteIntentReadActionCompatibilityWrapper() {
        val source = Path.of(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/ui/editor/BaseEditor.kt"
        ).readText()
        val moveToTopBody = source.substringAfter("protected fun moveToTop()")
            .substringBefore("override fun removeNotify()")

        assertTrue(
            "moveToTop must wrap editor caret/scroll interaction in DebugToolsPlatformCompat.runWriteIntentReadAction",
            moveToTopBody.contains("DebugToolsPlatformCompat.runWriteIntentReadAction")
        )
    }
}
