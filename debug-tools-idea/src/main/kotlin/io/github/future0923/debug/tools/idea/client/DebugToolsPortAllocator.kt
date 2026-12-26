package io.github.future0923.debug.tools.idea.client

import io.github.future0923.debug.tools.base.utils.DebugToolsIOUtils
import java.util.HashMap
import java.util.SortedSet
import java.util.TreeSet

/**
 * 为本地 attach 的应用分配并复用调试端口，不持有 Project 运行态。
 */
object DebugToolsPortAllocator {

    private const val INIT_TCP_PORT = 12345
    private const val INIT_HTTP_PORT = 22222

    private val useTcpPort: SortedSet<Int> = TreeSet()
    private val useHttpPort: SortedSet<Int> = TreeSet()
    private val applicationTcpPortMapping: MutableMap<String, Int> = HashMap()
    private val applicationHttpPortMapping: MutableMap<String, Int> = HashMap()

    /**
     * 为应用分配或复用本地 TCP 端口。
     */
    @Synchronized
    fun getTcpPort(applicationName: String): Int {
        return applicationTcpPortMapping.computeIfAbsent(applicationName) {
            val maxPort = if (useTcpPort.isEmpty()) INIT_TCP_PORT else useTcpPort.last()
            val availablePort = DebugToolsIOUtils.getAvailablePort(maxPort, 10)
            useTcpPort.add(availablePort)
            availablePort
        }
    }

    /**
     * 为应用分配或复用本地 HTTP 端口。
     */
    @Synchronized
    fun getHttpPort(applicationName: String): Int {
        return applicationHttpPortMapping.computeIfAbsent(applicationName) {
            val maxPort = if (useHttpPort.isEmpty()) INIT_HTTP_PORT else useHttpPort.last()
            val availablePort = DebugToolsIOUtils.getAvailablePort(maxPort, 10)
            useHttpPort.add(availablePort)
            availablePort
        }
    }
}
