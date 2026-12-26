package io.github.future0923.debug.tools.idea.mcp

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.mcp.core.MethodAroundScriptService
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class MethodAroundScriptServiceTest : BasePlatformTestCase() {

    private lateinit var scriptDirectory: Path

    override fun setUp() {
        super.setUp()
        scriptDirectory = Path.of(project.basePath!!, ".idea", "DebugTools", "MethodAround")
        Files.createDirectories(scriptDirectory)
        Files.writeString(scriptDirectory.resolve("auth.java"), "class AuthAround {}", StandardCharsets.UTF_8)
        Files.writeString(scriptDirectory.resolve("audit.java"), "class AuditAround {}", StandardCharsets.UTF_8)
    }

    override fun tearDown() {
        runCatching { scriptDirectory.toFile().deleteRecursively() }
        super.tearDown()
    }

    fun testListsAndReadsSavedScripts() {
        val scripts = MethodAroundScriptService.list(project)
        assertEquals(listOf("audit", "auth"), scripts.map { it.name })

        val content = MethodAroundScriptService.read(project, "auth").getOrThrow()
        assertEquals("class AuthAround {}", content.content)
        assertTrue(content.identity.isNotBlank())
    }

    fun testRejectsPathLikeScriptNames() {
        assertTrue(MethodAroundScriptService.read(project, "../auth").isFailure)
        assertTrue(MethodAroundScriptService.read(project, "auth.java").isFailure)
        assertTrue(MethodAroundScriptService.read(project, "/tmp/auth").isFailure)
    }
}
