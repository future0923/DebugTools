package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.utils.DebugToolsHotSwapCompat
import io.github.future0923.debug.tools.idea.utils.DebugToolsTaskCompat
import org.junit.Assert.*
import org.junit.Test

/** 用真实 Java 反射和代理覆盖新旧 HotSwap 回调边界。 */
class HotSwapCallbackCompatibilityTest {
    @Test fun `task context bridge uses stable zero argument constructor`() {
        assertNotNull(DebugToolsTaskCompat.createContext())
        val bytecode = DebugToolsTaskCompat::class.java.getResourceAsStream("DebugToolsTaskCompat.class")!!.use { it.readBytes() }
        assertFalse(String(bytecode, Charsets.ISO_8859_1).contains("DefaultConstructorMarker"))
    }
    interface Listener {
        fun onSuccess(sessions: List<Session>)
        fun onFailure(sessions: List<Session>)
        fun onCancel(sessions: List<Session>)
    }
    class Session
    class Ui {
        lateinit var callback: Listener
        var compile = true
        fun reloadChangedClasses(session: Session, compile: Boolean, listener: Listener) {
            this.compile = compile
            callback = listener
        }
    }
    @Test fun `only selected session completion is accepted`() {
        val ui = Ui()
        val session = Session()
        val statuses = mutableListOf<String>()
        DebugToolsHotSwapCompat.reload(ui, session, statuses::add)
        assertFalse(ui.compile)
        ui.callback.onSuccess(listOf(Session()))
        assertTrue(statuses.isEmpty())
        ui.callback.onSuccess(listOf(session))
        ui.callback.onFailure(listOf(session))
        ui.callback.onCancel(listOf(session))
        assertEquals(listOf("SUCCESS", "FAILED", "CANCELLED"), statuses)
    }
    @Test fun `missing completion API fails before submitting a reload`() {
        assertThrows(IllegalStateException::class.java) {
            DebugToolsHotSwapCompat.reload(Any(), Session()) { fail("Unexpected callback") }
        }
    }
}
