package io.github.future0923.debug.tools.idea.compat

import java.nio.file.Files
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.streams.asSequence
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 防止业务代码绕过本地兼容封装，直接链接较新 IDE 才存在的平台 API。
 */
class PlatformCompatibilityUsageTest {

    /** 平台拆分后仍能访问 VCS/Dashboard，同时不要求旧 IDE 提供新增模块。 */
    @Test
    fun `plugin declares split platform dependencies without requiring new dashboard module on old ides`() {
        val descriptor = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(Path.of("src/main/resources/META-INF/plugin.xml").toFile())
        val dependencies = descriptor.documentElement.getElementsByTagName("depends")
        val byId = (0 until dependencies.length).associate { index ->
            val dependency = dependencies.item(index) as org.w3c.dom.Element
            dependency.textContent.trim() to dependency
        }

        assertTrue("VCS APIs require the legacy module dependency", byId.containsKey("com.intellij.modules.vcs"))
        assertEquals("", byId.getValue("com.intellij.modules.vcs").getAttribute("optional"))
        // 233 会把这两个插件 ID 识别成 Unknown 主机平台，optional 也无法绕过检查。
        for (id in listOf("com.intellij.platform.vcs", "com.intellij.platform.serviceView")) {
            assertTrue("IDEA 2023.3 treats $id as an OS requirement", id !in byId)
        }
        val dashboard = byId.getValue("com.intellij.modules.execution.dashboard")
        assertEquals("true", dashboard.getAttribute("optional"))
        val configFile = dashboard.getAttribute("config-file")
        assertTrue("Optional dependency must declare a descriptor", configFile.isNotBlank())
        val configPath = Path.of("src/main/resources/META-INF").resolve(configFile)
        val config = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(configPath.toFile())
        assertEquals("idea-plugin", config.documentElement.tagName)
    }

    @Test
    fun `production code uses local compatibility wrappers for version-sensitive APIs`() {
        val sourceRoot = Path.of("src/main/kotlin").toAbsolutePath().normalize()
        val violations = Files.walk(sourceRoot).use { stream ->
            stream.asSequence()
                .filter { it.extension == "kt" }
                .filterNot { it.name == "DebugToolsPlatformCompat.kt" }
                .flatMap { path ->
                    val text = path.readText()
                    forbiddenUsages.mapNotNull { usage ->
                        if (text.contains(usage)) {
                            "${sourceRoot.relativize(path).invariantSeparatorsPathString}: $usage"
                        } else {
                            null
                        }
                    }
                }
                .toList()
        }

        assertTrue(
            "Version-sensitive IntelliJ APIs must be accessed through DebugToolsPlatformCompat:\n" +
                violations.joinToString("\n"),
            violations.isEmpty()
        )
    }

    @Test
    fun `production code uses compatibility wrapper for single file chooser descriptor`() {
        val sourceRoot = Path.of("src/main/kotlin").toAbsolutePath().normalize()
        val violations = Files.walk(sourceRoot).use { stream ->
            stream.asSequence()
                .filter { it.extension == "kt" }
                .filterNot { it.name == "DebugToolsPlatformCompat.kt" }
                .filter { path ->
                    val text = path.readText()
                    text.contains("FileChooserDescriptorFactory.createSingleFileDescriptor()") ||
                        text.contains("FileChooserDescriptorFactory.singleFile()")
                }
                .map { path -> sourceRoot.relativize(path).invariantSeparatorsPathString }
                .toList()
        }

        assertTrue(
            "Use DebugToolsPlatformCompat.singleFileChooserDescriptor() for single file selection:\n" +
                violations.joinToString("\n"),
            violations.isEmpty()
        )
    }

    private companion object {
        val forbiddenUsages = listOf(
            "ReadAction.runBlocking",
            "DaemonCodeAnalyzer.getInstance(project).restart(",
            ".runWriteIntentReadAction(",
            ".javaStructureModificationTracker",
            "getJavaStructureModificationTracker(",
            "pageToolbar.updateActionsAsync()",
            "project.service()",
            "message(resourceBundle, key",
            "import com.intellij.ide.IdeBundle",
            "IdeBundle.message(",
            "import com.intellij.ide.plugins.PluginManagerCore",
            "PluginManagerCore.",
            "PluginId.getId(",
            "DataKey.create(",
            ".getChildren(null)",
        )
    }
}
