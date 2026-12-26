package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.ExtendedMcpTools
import io.github.future0923.debug.tools.idea.mcp.core.McpArguments
import io.github.future0923.debug.tools.idea.mcp.tools.getmethodtrace.GetMethodTraceTool
import org.junit.Assert.*
import org.junit.Test

/** 新工具契约可以被 MCP 正确解析，并验证调用树边界与非法参数。 */
class ExtendedMcpToolsTest {
    @Test fun `registered schemas include project target and every required property`() {
        val definitions = ExtendedMcpTools.definitions
        assertEquals(definitions.size, definitions.map { it.name }.toSet().size)
        for (definition in definitions) {
            val properties = DebugToolsJsonUtils.toBean(definition.properties, Map::class.java)
            assertTrue(definition.name, properties.containsKey("projectPath"))
            assertTrue(definition.name, properties.keys.containsAll(definition.required))
        }
    }
    @Test fun `strict argument parsing rejects wrong types and limits`() {
        assertEquals("  ", McpArguments(mapOf("body" to "  ")).rawText("body"))
        assertThrows(IllegalArgumentException::class.java) { McpArguments.parse("""{"limit":1.5}""").integer("limit", 10) }
        assertThrows(IllegalArgumentException::class.java) { McpArguments.parse("""{"limit":-1}""").integer("limit", 10) }
        assertThrows(IllegalArgumentException::class.java) { McpArguments.parse("""{"flag":"true"}""").boolean("flag") }
        assertThrows(IllegalArgumentException::class.java) { McpArguments.parse("""{"keys":[null]}""").strings("keys", true) }
    }
    @Test fun `trace preserves parents and limits output with inclusive hotspot labels`() {
        val child = mapOf("methodName" to "sql", "duration" to 30L)
        val roots = listOf(mapOf("methodName" to "service", "duration" to 50L, "children" to listOf(child)))
        val truncated = GetMethodTraceTool.summarize(roots, 1, 100, 0, 10)
        assertEquals(true, truncated["truncated"])
        val result = GetMethodTraceTool.summarize(roots, 10, 100, 0, 1)
        val nodes = result["nodes"] as List<*>
        assertEquals("0", (nodes[1] as Map<*, *>)["parentId"])
        assertEquals("INCLUSIVE", result["durationType"])
        assertEquals(1, (result["hotspots"] as List<*>).size)
        assertEquals(false, result["truncated"])
    }
}
