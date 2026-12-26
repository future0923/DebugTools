package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamEventType
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.McpStreamBuffer
import org.junit.Assert.*
import org.junit.Test

/** 覆盖无限流的空间界限、分页游标和结束状态，而非仅验证 schema。 */
class McpStreamBufferTest {
    @Test fun `retention reports gaps and bounded payloads`() {
        val buffer = McpStreamBuffer(2)
        repeat(4) { buffer.append(event("x".repeat(20_000))) }
        val result = buffer.snapshot(0, 1)
        assertEquals(2L, result["droppedEvents"])
        assertEquals(true, result["gap"])
        assertEquals(3L, result["nextCursor"])
        val item = (result["events"] as List<*>).single() as Map<*, *>
        assertEquals(16_384, (item["data"] as String).length)
        assertEquals(true, item["truncated"])
        assertEquals(4L, buffer.snapshot(3, 10)["nextCursor"])
    }
    @Test fun `terminal events survive late packets without changing terminal state`() {
        val buffer = McpStreamBuffer()
        buffer.append(event("first"))
        buffer.append(event(null).apply { eventType = RunTargetMethodStreamEventType.CANCELLED })
        buffer.append(event("late"))
        assertEquals("CANCELLED", buffer.snapshot(0, 10)["state"])
        assertEquals(2L, buffer.snapshot(0, 10)["lastCursor"])
        assertTrue(buffer.terminal())
    }
    private fun event(value: String?) = RunTargetMethodStreamResponsePacket().apply {
        eventType = RunTargetMethodStreamEventType.NEXT
        data = value
    }
}
