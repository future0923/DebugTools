package io.github.future0923.debug.tools.idea.debugger

import io.github.future0923.debug.tools.common.protocal.packet.request.RunGroovyScriptRequestPacket
import io.netty.buffer.Unpooled
import org.junit.Assert.*
import org.junit.Test

/** 防止同名文件、版本变化及旧协议导致脚本调试串线。 */
class GroovyDebugSourceTest {
    @Test
    fun `source identity distinguishes paths and script revisions`() {
        val first = GroovyDebugSource.create("file:///a/demo.groovy", "return 1", "pkg", listOf("pkg.Helper"))
        assertEquals(first, GroovyDebugSource.create(first.fileUrl, "return 1", "pkg", listOf("pkg.Helper")))
        assertNotEquals(first.sourceName, GroovyDebugSource.create("file:///b/demo.groovy", "return 1", "pkg", emptyList()).sourceName)
        assertNotEquals(first.sourceName, GroovyDebugSource.create(first.fileUrl, "return 2", "pkg", emptyList()).sourceName)
        assertTrue(first.sourceName.matches(Regex("DebugToolsGroovy_[0-9a-f]{64}\\.groovy")))
        assertEquals(listOf("pkg." + first.sourceName.removeSuffix(".groovy"), "pkg.Helper"), first.classNames)
    }

    @Test
    fun `debug metadata survives wire serialization and old requests remain valid`() {
        val request = RunGroovyScriptRequestPacket().apply {
            script = "return 1"
            identity = "loader"
            connectionId = "connection"
            debugSourceName = "debug.groovy"
            debugRuntimeId = "runtime"
        }
        val buffer = Unpooled.buffer()
        try {
            request.binarySerialize(buffer)
            val decoded = RunGroovyScriptRequestPacket().apply { binaryDeserialization(buffer) }
            assertEquals(request.debugSourceName, decoded.debugSourceName)
            assertEquals(request.debugRuntimeId, decoded.debugRuntimeId)
            buffer.clear().writeBytes("{\"script\":\"return 2\",\"identity\":\"loader\"}".toByteArray())
            decoded.binaryDeserialization(buffer)
            assertNull(decoded.debugSourceName)
            assertNull(decoded.debugRuntimeId)
            assertEquals("return 2", decoded.script)
        } finally {
            buffer.release()
        }
    }
}
