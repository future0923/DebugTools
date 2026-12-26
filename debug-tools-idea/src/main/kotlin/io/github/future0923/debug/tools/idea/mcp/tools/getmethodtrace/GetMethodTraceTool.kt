package io.github.future0923.debug.tools.idea.mcp.tools.getmethodtrace

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*
import java.util.ArrayDeque

/** 读取已完成调用的 trace，用稳定节点 id 表达树结构并提供热点摘要。 */
internal object GetMethodTraceTool : DebugToolsMcpToolDefinition {
    override val name = DebugToolsMcpConstants.GET_METHOD_TRACE_TOOL_NAME
    override val description = "Read a completed invocation's traceOffsetPath without invoking again. Returns bounded tree nodes with parentId and slowest nodes. Durations are inclusive; do not sum parent and child durations."
    override val required = setOf("traceOffsetPath")
    override val properties = McpArguments.schema("""
        "traceOffsetPath":{"type":"string"},
        "maxDepth":{"type":"integer","minimum":1,"maximum":100,"default":20},
        "maxNodes":{"type":"integer","minimum":1,"maximum":2000,"default":200},
        "minDurationMillis":{"type":"integer","minimum":0,"maximum":2147483647,"default":0},
        "topN":{"type":"integer","minimum":1,"maximum":100,"default":10}
    """)
    override fun execute(project: Project, args: McpArguments): Any {
        val path = args.text("traceOffsetPath", true)!!
        val depth = args.integer("maxDepth", 20, 1, 100)
        val limit = args.integer("maxNodes", 200, 1, 2000)
        val minimum = args.integer("minDurationMillis", 0, 0, Int.MAX_VALUE)
        val top = args.integer("topN", 10, 1, 100)
        val connection = args.connection(project)
        val data = AgentHttpClient.requireSuccess(AgentHttpClient.request(connection, "/result/trace", mapOf("offsetPath" to path)))
        if (data == null) throw McpToolException(DebugToolsMcpError("RESULT_NOT_FOUND", "Trace result is no longer available; the JVM may have restarted or the result was released"))
        require(data is List<*>) { "Agent returned an invalid trace tree" }
        return summarize(data, depth, limit, minimum, top) + mapOf("connectionId" to connection.connectionId, "traceOffsetPath" to path)
    }

    /** 迭代遍历防止深层调用树溢出；父节点被过滤时保留 parentId 供客户端识别。 */
    internal fun summarize(roots: List<*>, maxDepth: Int, maxNodes: Int, minimum: Int, top: Int): Map<String, Any?> {
        data class Pending(val value: Map<*, *>, val id: String, val parent: String?, val depth: Int)
        val queue = ArrayDeque<Pending>()
        roots.forEachIndexed { index, value -> if (value is Map<*, *>) queue.add(Pending(value, "$index", null, 1)) }
        val nodes = mutableListOf<Map<String, Any?>>()
        var visited = 0
        var truncated = false
        while (queue.isNotEmpty() && nodes.size < maxNodes && visited < 10_000) {
            val item = queue.removeFirst()
            visited++
            val duration = (item.value["duration"] as? Number)?.toLong() ?: 0
            if (duration >= minimum) nodes += mapOf("id" to item.id, "parentId" to item.parent, "depth" to item.depth,
                "className" to item.value["className"], "methodName" to item.value["methodName"],
                "methodSignature" to item.value["methodSignature"], "traceType" to item.value["traceType"],
                "sql" to item.value["sql"], "durationMillis" to duration)
            val children = item.value["children"] as? List<*> ?: emptyList<Any>()
            if (item.depth < maxDepth) children.forEachIndexed { index, value ->
                if (value is Map<*, *>) queue.add(Pending(value, "${item.id}/$index", item.id, item.depth + 1))
            } else if (children.isNotEmpty()) truncated = true
        }
        return mapOf("nodes" to nodes, "visitedNodes" to visited, "truncated" to (truncated || queue.isNotEmpty()),
            "hotspots" to nodes.sortedByDescending { it["durationMillis"] as Long }.take(top), "durationType" to "INCLUSIVE",
            "hotspotsScope" to "RETURNED_NODES")
    }
}
