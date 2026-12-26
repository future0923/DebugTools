package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.core.McpToolException
import io.github.future0923.debug.tools.idea.mcp.tools.kubernetes.K8sMcpQueries
import io.github.future0923.debug.tools.idea.mcp.tools.kubernetes.ManageKubernetesConnectionTool
import org.junit.Assert.*
import org.junit.Test

/** 同名 Pod/容器重建后禁止静默复用旧目标；多容器不默认取第一个。 */
class K8sMcpTargetTest {
    private fun pod()=mapOf("metadata" to mapOf("name" to "api-1","namespace" to "dev","uid" to "uid-one"),
        "spec" to mapOf("containers" to listOf(mapOf("name" to "sidecar"),mapOf("name" to "app"))),
        "status" to mapOf("phase" to "Running","containerStatuses" to listOf(mapOf("name" to "sidecar","containerID" to "sidecar-id","restartCount" to 0),mapOf("name" to "app","containerID" to "app-new","restartCount" to 1))))
    @Test fun `validates selected container identity and rejects replacement`() {
        K8sMcpQueries.checkInstance(pod(),"uid-one","app","app-new")
        val restarted=assertThrows(McpToolException::class.java) { K8sMcpQueries.checkInstance(pod(),"uid-one","app","app-old") }
        assertEquals("K8S_INSTANCE_CHANGED",restarted.failure.code)
        assertThrows(McpToolException::class.java) { K8sMcpQueries.checkInstance(pod(),"uid-old","app","app-new") }
        assertThrows(McpToolException::class.java) { K8sMcpQueries.checkInstance(pod(),"uid-one","missing","app-new") }
    }
    @Test fun `resource arguments cannot introduce kubectl options`() {
        assertEquals("api-123",K8sMcpQueries.name("api-123"))
        for(name in listOf("--all-namespaces","../api","api;exit","api app")) assertThrows(IllegalArgumentException::class.java) { K8sMcpQueries.name(name) }
    }
    @Test fun `manage kubernetes connection tool supports multiple concurrent tunnels`() {
        assertTrue(ManageKubernetesConnectionTool.description.contains("Multiple concurrent tunnels"))
    }
}
