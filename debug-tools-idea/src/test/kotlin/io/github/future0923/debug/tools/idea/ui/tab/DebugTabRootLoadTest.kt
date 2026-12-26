package io.github.future0923.debug.tools.idea.ui.tab

import junit.framework.TestCase
import java.nio.file.Files
import java.nio.file.Paths

/**
 * 校验 Debug 页签一级根节点走 result/type，展开子节点才走 result/detail。
 */
class DebugTabRootLoadTest : TestCase() {

    fun testResultTabbedPaneObjectDebugLoadsRootByResultType() {
        val source = source("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/tab/ResultTabbedPane.kt")
        val changeDebug = functionBody(source, "private fun changeDebug()")
        val objectBranch = branchBody(changeDebug, "ResultClassType.OBJECT ->")

        assertTrue(objectBranch.contains("HttpClientUtils.resultType("))
        assertTrue(objectBranch.contains("PrintResultType.DEBUG.type"))
        assertFalse(objectBranch.contains("HttpClientUtils.resultDetail("))
    }

    fun testExceptionTabbedPaneDebugLoadsRootByResultType() {
        val source = source("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/tab/ExceptionTabbedPane.kt")
        val changeDebug = functionBody(source, "private fun changeDebug()")

        assertTrue(changeDebug.contains("HttpClientUtils.resultType("))
        assertTrue(changeDebug.contains("PrintResultType.DEBUG.type"))
        assertFalse(changeDebug.contains("HttpClientUtils.resultDetail("))
    }

    private fun source(path: String): String {
        return Files.readString(Paths.get(path))
    }

    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("Missing function: $signature", start >= 0)
        return balancedBlock(source, source.indexOf('{', start))
    }

    private fun branchBody(source: String, marker: String): String {
        val start = source.indexOf(marker)
        assertTrue("Missing branch: $marker", start >= 0)
        return balancedBlock(source, source.indexOf('{', start))
    }

    private fun balancedBlock(source: String, openBrace: Int): String {
        assertTrue("Missing block open brace", openBrace >= 0)
        var depth = 0
        for (index in openBrace until source.length) {
            when (source[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return source.substring(openBrace, index + 1)
                    }
                }
            }
        }
        fail("Missing block close brace")
        return ""
    }
}
