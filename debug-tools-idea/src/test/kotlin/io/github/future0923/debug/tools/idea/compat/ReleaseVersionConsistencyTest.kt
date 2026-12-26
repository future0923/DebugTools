package io.github.future0923.debug.tools.idea.compat

import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

/** 发布版本强绑定：同时检查插件、公共库、agent 文件名与 agent 内部真实版本。 */
class ReleaseVersionConsistencyTest {
    @Test
    fun `plugin common library and embedded agent have the same release version`() {
        val properties = Properties()
        val buildInfo = javaClass.classLoader.getResourceAsStream("build-info.properties")
        assertNotNull("Missing plugin build metadata", buildInfo)
        buildInfo!!.use { properties.load(it) }
        val version = properties.getProperty("plugin.version")
        assertEquals("Common library version differs from plugin", version, ProjectConstants.VERSION)
        assertEquals("/lib/debug-tools-agent-$version.jar", IdeaPluginProjectConstants.AGENT_JAR_PATH)

        val directory = Path.of("src/main/resources/lib")
        val expected = directory.resolve("debug-tools-agent-$version.jar")
        assertTrue("Missing release agent: $expected", Files.isRegularFile(expected))
        Files.list(directory).use { files ->
            val agents = files.filter { it.fileName.toString().matches(Regex("debug-tools-agent-.*\\.jar")) }.toList()
            assertEquals("Do not bundle stale agents", listOf(expected), agents)
        }
        // 隔离加载 agent 自身的常量，避免只改文件名或读到插件依赖中的同名类。
        URLClassLoader(arrayOf(expected.toUri().toURL()), null).use { loader ->
            val constants = loader.loadClass("io.github.future0923.debug.tools.base.constants.ProjectConstants")
            assertEquals("Agent internal version differs from plugin", version, constants.getField("VERSION").get(null))
        }
    }
}
