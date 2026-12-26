package io.github.future0923.debug.tools.idea.action

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * 校验右键 action 在多应用弹窗回调里不会裸访问 FileDocumentManager。
 */
class ActionDocumentThreadingTest : BasePlatformTestCase() {

    fun testHotDeployActionsUseDocumentCompatibilityHelper() {
        val actionFiles = listOf(
            "DeployResourceAction.kt",
            "RemoteCompilerAction.kt",
            "RunGroovyAction.kt",
        )

        val violations = actionFiles.filter { fileName ->
            val source = Path.of(
                "src/main/kotlin/io/github/future0923/debug/tools/idea/action/$fileName"
            ).readText()
            source.contains("FileDocumentManager.getInstance().getDocument") ||
                !source.contains("DebugToolsDocumentUtil.saveDocumentSafely")
        }

        assertTrue(
            "Action callbacks must save documents through DebugToolsDocumentUtil to avoid EDT read access assertions: $violations",
            violations.isEmpty()
        )
    }
}
