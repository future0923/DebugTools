package io.github.future0923.debug.tools.idea.mcp

import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验 MCP 集成保持单插件，并避免旧 IDE verifier 扫描到 MCP Server API。
 */
class DebugToolsMcpPluginConfigTest {

    @Test
    fun `main plugin does not declare mcp server dependency or extension`() {
        val pluginXml = Path.of("src/main/resources/META-INF/plugin.xml").readText()

        assertFalse(pluginXml.contains("<content>"))
        assertFalse(pluginXml.contains("com.intellij.mcpServer"))
        assertFalse(pluginXml.contains("<mcpServer.mcpToolset"))
        assertFalse(pluginXml.contains("<mcpServer.mcpToolsProvider"))
    }

    @Test
    fun `mcp server is registered dynamically from startup activity`() {
        val startup = Path.of(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/startup/DebugToolsStartupActivity.kt"
        ).readText()
        val mcpSources = mcpSourceText()

        assertTrue(startup.contains("DebugToolsMcpIntegration.registerProjectTools()"))
        assertTrue(mcpSources.contains("com.intellij.mcpServer.mcpToolsProvider"))
        assertTrue(mcpSources.contains("Proxy.newProxyInstance"))
        assertTrue(mcpSources.contains("AtomicBoolean"))
    }

    @Test
    fun `mcp integration does not import mcp server api`() {
        val mcpSources = mcpSourceText()

        assertFalse(mcpSources.contains("import com.intellij.mcpserver"))
        assertFalse(mcpSources.contains(": McpTool"))
        assertFalse(mcpSources.contains(": McpToolsProvider"))
        assertFalse(mcpSources.contains(": McpToolset"))
    }

    @Test
    fun `mcp descriptor supports new category based api and old descriptor api`() {
        val mcpSources = mcpSourceText()

        assertTrue(mcpSources.contains("MCP_TOOL_CATEGORY_CLASS"))
        assertTrue(mcpSources.contains("DebugToolsMethodInvocationToolset"))
        assertTrue(mcpSources.contains("io.github.future0923.debug.tools.idea.mcp.DebugToolsMethodInvocationToolset"))
        assertTrue(mcpSources.contains("createCategoryDescriptor"))
        assertTrue(mcpSources.contains("createLegacyDescriptor"))
        assertTrue(mcpSources.contains("return runCatching {"))
        assertTrue(mcpSources.contains(".getOrNull()"))
    }

    @Test
    fun `mcp service is consumed before toolwindow fallback`() {
        val mainService = Path.of(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/mcp/tools/invokejavamethod/DebugToolsMcpMethodInvokeService.kt"
        )
        val handler = Path.of(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/client/socket/handler/RunTargetMethodResponseHandler.kt"
        ).readText()

        assertTrue(mainService.toFile().exists())
        assertTrue(handler.contains("DebugToolsMcpMethodInvokeService.getInstance(project).handleResponse(packet)"))
    }

    private fun mcpSourceText(): String {
        return mcpSourceFiles(Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/mcp"))
            .sortedBy { it.toString() }
            .joinToString(separator = "\n") { it.readText() }
    }

    private fun mcpSourceFiles(directory: Path): List<Path> {
        return directory.listDirectoryEntries().flatMap { path ->
            when {
                path.isRegularFile() && path.toString().endsWith(".kt") -> listOf(path)
                path.toFile().isDirectory -> mcpSourceFiles(path)
                else -> emptyList()
            }
        }
    }
}
