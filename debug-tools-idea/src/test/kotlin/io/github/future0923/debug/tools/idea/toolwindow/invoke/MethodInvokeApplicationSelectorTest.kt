package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes

/**
 * 校验方法调用页在多应用场景下按目标类归属选择应用。
 */
class MethodInvokeApplicationSelectorTest : BasePlatformTestCase() {

    fun testSelectsFirstActiveConnectionWhoseClassLoaderHasTargetClass() {
        val appClassLoader = classLoader("app-loader")
        val candidates = listOf(
            MethodInvokeApplicationSelector.Candidate("app-a", active = true, classLoader("a-loader")),
            MethodInvokeApplicationSelector.Candidate("app-b", active = true, appClassLoader),
        )

        val selected = MethodInvokeApplicationSelector.select("demo.DemoService", candidates) { candidate, className, identity ->
            className == "demo.DemoService" && candidate.connectionId == "app-b" && identity == "app-loader"
        }

        assertEquals("app-b", selected?.connectionId)
    }

    fun testIgnoresInactiveConnectionsEvenWhenTheyReportClassExists() {
        val candidates = listOf(
            MethodInvokeApplicationSelector.Candidate("app-a", active = false, classLoader("a-loader")),
            MethodInvokeApplicationSelector.Candidate("app-b", active = true, classLoader("b-loader")),
        )

        val selected = MethodInvokeApplicationSelector.select("demo.DemoService", candidates) { candidate, _, _ ->
            candidate.connectionId == "app-a"
        }

        assertNull(selected)
    }

    private fun classLoader(identity: String): AllClassLoaderRes.Item {
        return AllClassLoaderRes.Item().apply {
            name = "demo.Loader"
            this.identity = identity
        }
    }
}
