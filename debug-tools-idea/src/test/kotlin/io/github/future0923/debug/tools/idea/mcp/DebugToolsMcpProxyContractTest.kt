package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProviderInvocationHandler
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpToolProxyFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

/** 防止 JDK 代理把新增的接口默认方法吞掉，导致宿主列表为空或工具不可配置。 */
class DebugToolsMcpProxyContractTest {

    @Test
    fun `async first and legacy provider calls return the same tools and initialize once`() = runBlocking {
        val expected = listOf(Any(), Any())
        var calls = 0
        val handler = DebugToolsMcpProviderInvocationHandler { calls++; expected }
        val provider = Proxy.newProxyInstance(
            TestProvider::class.java.classLoader, arrayOf(TestProvider::class.java), handler,
        ) as TestProvider

        assertSame(expected, provider.getToolsAsync())
        assertSame(expected, provider.getTools())
        assertSame(expected, provider.getToolsAsync())
        assertEquals(1, calls)
    }

    @Test
    fun `empty async provider returns a list instead of null`() = runBlocking {
        val provider = Proxy.newProxyInstance(
            TestProvider::class.java.classLoader,
            arrayOf(TestProvider::class.java),
            DebugToolsMcpProviderInvocationHandler { emptyList() },
        ) as TestProvider

        assertTrue(provider.getToolsAsync().isEmpty())
    }

    @Test
    fun `tool proxy preserves user configurable default and delegates descriptor and calls`() {
        val descriptor = Any()
        val delegated = mutableListOf<String>()
        val handler = InvocationHandler { _, method, _ ->
            delegated += method.name
            when (method.name) {
                "getDescriptor" -> descriptor
                "call" -> "result"
                else -> false
            }
        }
        val tool = DebugToolsMcpToolProxyFactory.createTool(
            TestTool::class.java.classLoader, TestTool::class.java, handler,
        ) as TestTool

        assertTrue(tool.isUserConfigurable())
        assertSame(descriptor, tool.getDescriptor())
        assertEquals("result", tool.call())
        assertEquals(listOf("getDescriptor", "call"), delegated)
    }

    /** 模拟新版挂起入口；代理必须处理它，不能依赖 JVM 自动调用默认实现。 */
    interface TestProvider {
        fun getTools(): List<Any>
        suspend fun getToolsAsync(): List<Any> = getTools()
    }

    /** 模拟新版本默认可配置的工具接口。 */
    interface TestTool {
        fun isUserConfigurable(): Boolean = true
        fun getDescriptor(): Any
        fun call(): String
    }
}
