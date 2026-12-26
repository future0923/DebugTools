package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.core.McpProjectFileStore
import io.github.future0923.debug.tools.idea.mcp.core.McpToolException
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** 以真实临时文件验证版本冲突、路径边界和定向删除。 */
class McpProjectFileStoreTest {
    @Test fun `requires matching identity for updates and deletion`() {
        val root=Files.createTempDirectory("mcp-presets")
        try {
            val store=McpProjectFileStore(root)
            val created=store.save("McpPresets","example","old",null)
            val identity=created["identity"] as String
            assertThrows(McpToolException::class.java) { store.save("McpPresets","example","overwritten",null) }
            val changed=store.save("McpPresets","example","new",identity)
            assertThrows(McpToolException::class.java) { store.delete("McpPresets","example",identity) }
            assertEquals("new",store.read("McpPresets","example")["content"])
            store.delete("McpPresets","example",changed["identity"] as String)
            assertThrows(McpToolException::class.java) { store.read("McpPresets","example") }
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun `rejects traversal symlinks and oversized content before writes`() {
        val root=Files.createTempDirectory("mcp-presets")
        val target=Files.createTempDirectory("mcp-outside")
        try {
            val store=McpProjectFileStore(root)
            assertThrows(IllegalArgumentException::class.java) { store.save("MethodAround","../outside","x",null) }
            assertThrows(IllegalArgumentException::class.java) { store.save("MethodAround","big","x".repeat(262145),null) }
            Files.createSymbolicLink(root.resolve(".idea"),target)
            assertThrows(IllegalArgumentException::class.java) { store.save("MethodAround","outside","x",null) }
            assertEquals(0,Files.list(target).use { it.count() }.toInt())
            Files.delete(root.resolve(".idea"))
        } finally { root.toFile().deleteRecursively();target.toFile().deleteRecursively() }
    }
}
