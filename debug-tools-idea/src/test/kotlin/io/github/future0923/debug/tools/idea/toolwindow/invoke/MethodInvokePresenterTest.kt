package io.github.future0923.debug.tools.idea.toolwindow.invoke

import io.github.future0923.debug.tools.idea.setting.MethodInvokeOpenMode
import junit.framework.TestCase
import java.nio.file.Files
import java.nio.file.Paths

/**
 * 校验代码方法入口按设置分发，调用历史不经过该分支。
 */
class MethodInvokePresenterTest : TestCase() {

    fun testToolWindowModeOpensOnlyToolWindow() {
        var toolWindowOpenCount = 0
        var dialogOpenCount = 0

        MethodInvokePresenter.open(
            mode = MethodInvokeOpenMode.TOOL_WINDOW,
            openToolWindow = { toolWindowOpenCount++ },
            openDialog = { dialogOpenCount++ },
        )

        assertEquals(1, toolWindowOpenCount)
        assertEquals(0, dialogOpenCount)
    }

    fun testDialogModeOpensOnlyDialog() {
        var toolWindowOpenCount = 0
        var dialogOpenCount = 0

        MethodInvokePresenter.open(
            mode = MethodInvokeOpenMode.DIALOG,
            openToolWindow = { toolWindowOpenCount++ },
            openDialog = { dialogOpenCount++ },
        )

        assertEquals(0, toolWindowOpenCount)
        assertEquals(1, dialogOpenCount)
    }

    fun testSourceCodeEntryPointsUseSharedPresenter() {
        val entryPointSources = listOf(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/action/QuickDebugAction.kt",
            "src/main/kotlin/io/github/future0923/debug/tools/idea/line/QuickDebugLineMarkerProvider.kt",
        ).map { path -> Files.readString(Paths.get(path)) }

        entryPointSources.forEach { source ->
            assertTrue(source.contains("MethodInvokePresenter.open(project, methodDataContext)"))
            assertFalse(source.contains("openMethodTab(methodDataContext)"))
        }
    }
}
