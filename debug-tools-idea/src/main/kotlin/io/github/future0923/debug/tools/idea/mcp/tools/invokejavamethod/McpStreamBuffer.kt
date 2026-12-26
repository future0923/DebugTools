package io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod

import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import java.util.ArrayDeque

/** 每次调用独立保存有界流事件；游标采用本地接收序号，显式报告已丢弃事件。 */
internal class McpStreamBuffer(private val capacity: Int = 256, private val maxChars: Int = 512 * 1024) {
    private val events = ArrayDeque<Map<String, Any?>>()
    private var cursor = 0L
    private var chars = 0
    private var dropped = 0L
    private var state = "NOT_STARTED"

    @Synchronized fun append(packet: RunTargetMethodStreamResponsePacket) {
        if (state in TERMINAL) return
        val data = packet.data?.take(16_384)
        val error = packet.throwable?.take(8192)
        val event = linkedMapOf<String, Any?>("cursor" to ++cursor, "sequence" to packet.sequence,
            "eventType" to packet.eventType?.name, "data" to data, "dataClassName" to packet.dataClassName?.take(1024),
            "event" to packet.event?.take(1024), "eventId" to packet.eventId?.take(1024),
            "retry" to packet.retry?.take(128), "comment" to packet.comment?.take(1024), "throwable" to error,
            "truncated" to ((packet.data?.length ?: 0) > 16_384 || (packet.throwable?.length ?: 0) > 8192))
        events.addLast(event)
        chars += size(event)
        while (events.size > capacity || chars > maxChars) {
            chars -= size(events.removeFirst())
            dropped++
        }
        state = packet.eventType?.name?.takeIf { it in TERMINAL } ?: "STREAMING"
    }

    @Synchronized fun snapshot(after: Long, limit: Int): Map<String, Any?> {
        require(after >= 0 && limit in 1..256)
        val items = events.filter { (it["cursor"] as Long) > after }.take(limit)
        return mapOf("state" to state, "events" to items, "droppedEvents" to dropped,
            "gap" to (after < dropped), "nextCursor" to (items.lastOrNull()?.get("cursor") ?: after),
            "lastCursor" to cursor, "complete" to (state in TERMINAL))
    }

    @Synchronized fun started() = state != "NOT_STARTED"
    @Synchronized fun terminal() = state in TERMINAL
    private fun size(event: Map<String, Any?>) = event.values.sumOf { (it as? String)?.length ?: 16 }
    companion object { private val TERMINAL = setOf("COMPLETE", "ERROR", "CANCELLED") }
}
