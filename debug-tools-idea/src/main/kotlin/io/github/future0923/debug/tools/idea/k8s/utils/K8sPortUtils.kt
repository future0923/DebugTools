package io.github.future0923.debug.tools.idea.k8s.utils

import com.intellij.execution.process.ProcessHandler
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

object K8sPortUtils {

    fun isPortAvailable(port: Int): Boolean {
        return try {
            ServerSocket(port).use {
                it.reuseAddress = true
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    fun findAvailablePort(startPort: Int, excludedPorts: Set<Int> = emptySet()): Int {
        var port = startPort
        while (port < 65535) {
            if (!excludedPorts.contains(port) && isPortAvailable(port)) {
                return port
            }
            port++
        }
        return startPort
    }

    fun waitForPortRelease(port: Int, timeoutSeconds: Int = 3): Boolean {
        val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            if (isPortAvailable(port)) {
                return true
            }
            try {
                Thread.sleep(200)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return isPortAvailable(port)
    }

    fun waitForPort(port: Int, timeoutSeconds: Int, processHandler: ProcessHandler? = null): Boolean {
        val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            if (processHandler != null && processHandler.isProcessTerminated) {
                return false
            }
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), 500)
                    return true
                }
            } catch (ignored: Exception) {
                if (processHandler != null && processHandler.isProcessTerminated) {
                    return false
                }
                try {
                    Thread.sleep(300)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
        return false
    }
}
