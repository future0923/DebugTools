package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProjectResolver
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 校验 MCP projectPath 参数能在多项目场景下精确选择项目。
 */
class DebugToolsMcpProjectResolverTest {

    @Test
    fun `project path argument matches exact project base path`() {
        val selected = DebugToolsMcpProjectResolver.projectFromPathArgument(
            args = arrayOf("""{"projectPath":"/workspace/app"}"""),
            openProjects = listOf(
                projectInfo("debug-tools", "/workspace/debug-tools"),
                projectInfo("app", "/workspace/app"),
            ),
        )

        assertEquals("app", selected)
    }

    @Test
    fun `project path argument also matches a file under the project`() {
        val selected = DebugToolsMcpProjectResolver.projectFromPathArgument(
            args = arrayOf("""{"projectPath":"/workspace/app/src/main/java/demo/App.java"}"""),
            openProjects = listOf(
                projectInfo("debug-tools", "/workspace/debug-tools"),
                projectInfo("app", "/workspace/app"),
            ),
        )

        assertEquals("app", selected)
    }

    @Test
    fun `blank or missing project path does not override mcp context project`() {
        assertNull(DebugToolsMcpProjectResolver.projectFromPathArgument(arrayOf("{}"), emptyList()))
        assertNull(DebugToolsMcpProjectResolver.projectFromPathArgument(arrayOf("""{"projectPath":""}"""), emptyList()))
    }

    private fun projectInfo(name: String, basePath: String): DebugToolsMcpProjectResolver.ProjectInfo<String> {
        return DebugToolsMcpProjectResolver.ProjectInfo(
            name = name,
            basePath = Path.of(basePath).toAbsolutePath().normalize().toString(),
            project = name,
        )
    }
}
