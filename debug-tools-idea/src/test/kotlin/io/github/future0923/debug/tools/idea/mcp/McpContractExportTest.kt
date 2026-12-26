package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants
import io.github.future0923.debug.tools.idea.mcp.core.ExtendedMcpTools
import io.github.future0923.debug.tools.idea.mcp.core.McpOutputContracts
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpWorkflows
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Test

/** 从已注册入口读取真实 schema 对象，导出供 AI 仓库做跨仓库契约漂移校验。 */
class McpContractExportTest {
    @Test fun `export every registered input contract`() {
        val root = Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/mcp/core")
        val factory = Files.readString(root.resolve("DebugToolsMcpToolProxyFactory.kt"))
        val provider = Files.readString(root.resolve("DebugToolsMcpProviderInvocationHandler.kt"))
        val registered = Regex("DebugToolsMcpToolProxyFactory\\.(create\\w+Tool)\\(classLoader\\)").findAll(provider).map { it.groupValues[1] }.toSet()
        val functions = Regex("fun (create\\w+Tool)\\(classLoader: ClassLoader\\): Any \\{([\\s\\S]*?)\\n    }").findAll(factory)
            .associate { it.groupValues[1] to it.groupValues[2] }
        assertTrue(functions.keys.containsAll(registered))
        val contracts = mutableListOf<Map<String, Any?>>()
        registered.forEach { name ->
            val body = functions.getValue(name)
            val schemaName = Regex("(\\w+)\\.INPUT_SCHEMA_JSON").find(body)!!.groupValues[1]
            val qualified = Regex("import ([\\w.]+\\.$schemaName)\\n").find(factory)!!.groupValues[1]
            val schemaClass = Class.forName(qualified)
            val schema = schemaClass.getField("INSTANCE").get(null)
            val properties = schemaClass.getMethod("getINPUT_SCHEMA_JSON").invoke(schema) as String
            val required = schemaClass.getMethod("getRequiredProperties").invoke(schema) as Set<*>
            val constant = Regex("\\b([A-Z_]+_TOOL_NAME)\\b").find(body)!!.groupValues[1]
            val tool = DebugToolsMcpConstants::class.java.getField(constant).get(null) as String
            contracts += contract(tool, properties, required)
        }
        ExtendedMcpTools.definitions.forEach { contracts += contract(it.name, it.properties, it.required) }
        assertEquals(contracts.size, contracts.map { it["name"] }.toSet().size)
        assertEquals("Every registered tool requires exactly one workflow", contracts.map { it["name"] }.toSet(), DebugToolsMcpWorkflows.byTool.keys)
        val output = Path.of("build/generated/debug-tools-mcp-contracts.json")
        Files.createDirectories(output.parent)
        Files.writeString(output, DebugToolsJsonUtils.toJsonPrettyStr(mapOf("contractVersion" to 1,
            "tools" to contracts.sortedBy { it["name"].toString() })))
    }

    private fun contract(name: String, json: String, required: Set<*>): Map<String, Any?> {
        val properties = DebugToolsJsonUtils.toBean(json, Map::class.java)
        assertTrue(name, properties.keys.containsAll(required))
        val workflow = DebugToolsMcpWorkflows.forTool(name)
        return mapOf("name" to name, "fullyQualifiedName" to DebugToolsMcpWorkflows.stableToolFqn(name),
            "workflow" to mapOf("id" to workflow.name, "name" to workflow.shortName, "fullyQualifiedName" to workflow.fullyQualifiedName), "outputSchema" to McpOutputContracts.forTool(name), "inputSchema" to mapOf("type" to "object", "properties" to properties,
            "required" to required.map { it.toString() }.sorted()))
    }
}
