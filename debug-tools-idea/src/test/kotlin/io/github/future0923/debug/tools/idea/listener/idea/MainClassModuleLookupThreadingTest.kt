package io.github.future0923.debug.tools.idea.listener.idea

import junit.framework.TestCase
import java.nio.file.Files
import java.nio.file.Paths

/**
 * 主类模块补齐会访问 Java 索引，必须等待 smart mode 后再执行。
 */
class MainClassModuleLookupThreadingTest : TestCase() {

    fun testExecutionListenerMainClassModuleLookupRunsInSmartMode() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/listener/idea/DebugToolsExecutionListener.kt")
        )
        val rememberMethod = source.substringAfter("private fun rememberMainClassModuleNameAsync(")
            .substringBefore("private fun findMainClassModuleName(")

        assertTrue(
            "execution listener main class lookup must use non-blocking read action",
            rememberMethod.contains("ReadAction.nonBlocking<String?>")
        )
        assertTrue(
            "execution listener main class lookup must wait for smart mode before touching indexes",
            rememberMethod.contains(".inSmartMode(project)")
        )
    }

    fun testAttachUtilsMissingMainClassModuleLookupRunsInSmartMode() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/utils/DebugToolsAttachUtils.kt")
        )
        val rememberMethod = source.substringAfter("private fun rememberMissingMainClassModulesAsync(")
            .substringBefore("fun attachRemote(")

        assertTrue(
            "attach utils main class lookup must use non-blocking read action",
            rememberMethod.contains("ReadAction.nonBlocking")
        )
        assertTrue(
            "attach utils main class lookup must wait for smart mode before touching indexes",
            rememberMethod.contains(".inSmartMode(project)")
        )
    }
}
