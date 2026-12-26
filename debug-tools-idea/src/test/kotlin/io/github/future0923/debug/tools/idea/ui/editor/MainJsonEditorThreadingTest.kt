package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * 校验快速调试主 JSON 编辑器初始化不会在 EDT 裸读 PSI。
 */
class MainJsonEditorThreadingTest : BasePlatformTestCase() {

    fun testMainJsonEditorCanInitializeOnEdtWithoutExplicitReadAction() {
        val parameterList = (myFixture.configureByText(
            "DemoService.java",
            """
                class DemoService {
                    void run(String name) {
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile).classes.single().methods.single().parameterList

        val editorRef = arrayOfNulls<MainJsonEditor>(1)
        ApplicationManager.getApplication().invokeAndWait {
            editorRef[0] = MainJsonEditor("{}", parameterList, project)
        }

        editorRef[0]?.removeNotify()
    }

    fun testMethodPointerCreationUsesReadActionWrapper() {
        val source = Path.of(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/ui/editor/MainJsonEditor.kt"
        ).readText()
        val createMethodPointerBody = source.substringAfter("private fun createMethodPointer")
            .substringBefore("    }\n}")

        assertTrue(createMethodPointerBody.contains("DebugToolsReadAction.compute"))
    }
}
