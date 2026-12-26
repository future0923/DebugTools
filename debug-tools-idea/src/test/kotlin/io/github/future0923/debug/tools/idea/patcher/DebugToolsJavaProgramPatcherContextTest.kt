package io.github.future0923.debug.tools.idea.patcher

import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * 校验 Java 参数修补的 executor 上下文在线程内生效，并在调用结束后恢复。
 */
class DebugToolsJavaProgramPatcherContextTest : BasePlatformTestCase() {

    fun testUsesFallbackExecutorOutsideOverrideContext() {
        assertEquals(
            "Default Debug",
            DebugToolsJavaProgramPatcherContext.currentExecutorId("Default Debug"),
        )
    }

    fun testUsesAndRestoresNestedExecutorOverrides() {
        DebugToolsJavaProgramPatcherContext.withExecutorId("DebugTools") {
            assertEquals(
                "DebugTools",
                DebugToolsJavaProgramPatcherContext.currentExecutorId("Default Debug"),
            )

            DebugToolsJavaProgramPatcherContext.withExecutorId("Nested") {
                assertEquals(
                    "Nested",
                    DebugToolsJavaProgramPatcherContext.currentExecutorId("Default Debug"),
                )
            }

            assertEquals(
                "DebugTools",
                DebugToolsJavaProgramPatcherContext.currentExecutorId("Default Debug"),
            )
        }

        assertEquals(
            "Default Debug",
            DebugToolsJavaProgramPatcherContext.currentExecutorId("Default Debug"),
        )
    }

    fun testClearsExecutorOverrideAfterFailure() {
        var failure: IllegalStateException? = null
        try {
            DebugToolsJavaProgramPatcherContext.withExecutorId("DebugTools") {
                throw IllegalStateException("test")
            }
        } catch (exception: IllegalStateException) {
            failure = exception
        }

        assertNotNull(failure)
        assertEquals(
            "Default Debug",
            DebugToolsJavaProgramPatcherContext.currentExecutorId("Default Debug"),
        )
    }
}
