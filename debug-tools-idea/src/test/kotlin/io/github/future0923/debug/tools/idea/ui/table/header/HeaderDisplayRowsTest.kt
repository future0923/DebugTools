package io.github.future0923.debug.tools.idea.ui.table.header

import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * 校验方法 Header 页只展示最终生效的 Header，并保留来源用于 UI 标记。
 */
class HeaderDisplayRowsTest : BasePlatformTestCase() {

    fun testBuildEffectiveRowsKeepsHighestPrioritySource() {
        val rows = HeaderDisplayRows.effectiveRows(
            methodHeaders = linkedMapOf("X-Trace-Id" to "method-trace"),
            connectionHeaders = linkedMapOf("satoken" to "connection-token"),
            globalHeaders = linkedMapOf(
                "satoken" to "global-token",
                "Authorization" to "Bearer global-token",
            ),
        )

        assertEquals(3, rows.size)
        assertEquals(HeaderDisplaySource.GLOBAL, rows[0].source)
        assertEquals("Authorization", rows[0].key)
        assertEquals("Bearer global-token", rows[0].value)
        assertFalse(rows[0].editable)

        assertEquals(HeaderDisplaySource.CONNECTION, rows[1].source)
        assertEquals("satoken", rows[1].key)
        assertEquals("connection-token", rows[1].value)
        assertFalse(rows[1].editable)

        assertEquals(HeaderDisplaySource.METHOD, rows[2].source)
        assertEquals("X-Trace-Id", rows[2].key)
        assertEquals("method-trace", rows[2].value)
        assertTrue(rows[2].editable)
    }

    fun testBuildEffectiveRowsSkipsDuplicateNormalizedKeysInSameLayer() {
        val rows = HeaderDisplayRows.effectiveRows(
            methodHeaders = linkedMapOf("  X-Method  " to "first", "X-Method" to "second"),
            connectionHeaders = linkedMapOf(" X-Project " to "first", "X-Project" to "second"),
            globalHeaders = linkedMapOf(" X-Global " to "first", "X-Global" to "second"),
        )

        assertEquals(
            listOf(
                HeaderDisplayRow("X-Global", "first", HeaderDisplaySource.GLOBAL, editable = false),
                HeaderDisplayRow("X-Project", "first", HeaderDisplaySource.CONNECTION, editable = false),
                HeaderDisplayRow("X-Method", "first", HeaderDisplaySource.METHOD, editable = true),
            ),
            rows,
        )
    }
}
