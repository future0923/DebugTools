package io.github.future0923.debug.tools.idea.listener.idea

import com.intellij.execution.process.ProcessHandler
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream

/** 模拟 IJent 不支持 PID，以及进程退出后 PID 查询失效的行为。 */
class ExecutionProcessIdTest {

    @Test
    fun `unsupported PID skips local process bookkeeping`() {
        val handler = TestProcessHandler()
        val process = TestProcess(null)

        assertNull(DebugToolsExecutionListener.rememberProcessId(handler, process))
        assertNull(DebugToolsExecutionListener.takeProcessId(handler))
        assertEquals(1, process.pidCalls)
    }

    @Test
    fun `termination uses cached PID after process stops exposing it`() {
        val handler = TestProcessHandler()
        val process = TestProcess(1234)
        assertEquals("1234", DebugToolsExecutionListener.rememberProcessId(handler, process))
        process.exposedPid = null

        assertEquals("1234", DebugToolsExecutionListener.takeProcessId(handler))
        assertEquals(1, process.pidCalls)
        assertNull(DebugToolsExecutionListener.takeProcessId(handler))
    }

    @Test
    fun `simultaneous runs keep separate PID lifetimes`() {
        val first = TestProcessHandler()
        val second = TestProcessHandler()
        DebugToolsExecutionListener.rememberProcessId(first, TestProcess(1234))
        DebugToolsExecutionListener.rememberProcessId(second, TestProcess(5678))

        assertEquals("5678", DebugToolsExecutionListener.takeProcessId(second))
        assertEquals("1234", DebugToolsExecutionListener.takeProcessId(first))
        assertNull(DebugToolsExecutionListener.takeProcessId(TestProcessHandler()))
    }

    @Test
    fun `invalid PID is never used for local attach`() {
        for (pid in listOf(0L, -1L)) {
            val handler = TestProcessHandler()
            assertNull(DebugToolsExecutionListener.rememberProcessId(handler, TestProcess(pid)))
            assertNull(DebugToolsExecutionListener.takeProcessId(handler))
        }
    }

    /** 不启动真实 OS 进程，只为 handler 提供生命周期数据容器。 */
    private class TestProcessHandler : ProcessHandler() {
        override fun destroyProcessImpl() = Unit
        override fun detachProcessImpl() = Unit
        override fun detachIsDefault() = false
        override fun getProcessInput(): OutputStream? = null
    }

    /** PID 可在启动后失效，模拟代理进程的能力限制。 */
    private class TestProcess(var exposedPid: Long?) : Process() {
        var pidCalls = 0
        override fun pid(): Long {
            pidCalls++
            return exposedPid ?: throw UnsupportedOperationException()
        }
        override fun getOutputStream() = ByteArrayOutputStream()
        override fun getInputStream() = ByteArrayInputStream(byteArrayOf())
        override fun getErrorStream() = ByteArrayInputStream(byteArrayOf())
        override fun waitFor() = 0
        override fun exitValue() = 0
        override fun destroy() = Unit
    }
}
