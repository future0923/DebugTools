package io.github.future0923.debug.tools.idea.compat

import com.intellij.openapi.Disposable
import com.intellij.openapi.util.Disposer
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.InvocationTargetException

/** 新旧代码分析入口必须只执行一次；新版执行失败不能转为重复刷新。 */
class PlatformCompatFallbackTest {
    @Test
    fun `modern analyzer receives reason without legacy restart`() {
        val analyzer = ModernAnalyzer()
        var legacyCalls = 0
        DebugToolsPlatformCompat.restartCodeAnalyzer(analyzer) { legacyCalls++ }
        assertTrue(analyzer.reason is String && analyzer.reason.toString().isNotBlank())
        assertEquals(0, legacyCalls)
    }

    @Test
    fun `legacy analyzer falls back when reason overload is absent`() {
        var legacyCalls = 0
        DebugToolsPlatformCompat.restartCodeAnalyzer(Any()) { legacyCalls++ }
        assertEquals(1, legacyCalls)
    }

    @Test
    fun `modern restart failure is propagated without retrying legacy method`() {
        var legacyCalls = 0
        val error = assertThrows(InvocationTargetException::class.java) {
            DebugToolsPlatformCompat.restartCodeAnalyzer(FailingAnalyzer()) { legacyCalls++ }
        }
        assertEquals("restart failed", error.cause?.message)
        assertEquals(0, legacyCalls)
    }

    @Test
    fun `checked hot swap lifetime follows parent disposal`() {
        val projectLifetime = Disposer.newCheckedDisposable("DebugTools test project lifetime")
        val lifetime = Disposer.newCheckedDisposable("DebugTools test HotSwap")
        var listenerRemoved = false
        try {
            Disposer.register(projectLifetime, lifetime)
            Disposer.register(lifetime, Disposable { listenerRemoved = true })
            assertFalse(lifetime.isDisposed)
            Disposer.dispose(projectLifetime)
            assertTrue(lifetime.isDisposed)
            assertTrue(listenerRemoved)
        } finally {
            // 断言失败时也释放本测试创建的生命周期，避免重复释放。
            if (!projectLifetime.isDisposed) Disposer.dispose(projectLifetime)
        }
    }

    class ModernAnalyzer {
        var reason: Any? = null
        fun restart(reason: Any) { this.reason = reason }
    }

    class FailingAnalyzer {
        @Suppress("UNUSED_PARAMETER")
        fun restart(reason: Any) { error("restart failed") }
    }
}
