package io.github.future0923.debug.tools.idea.k8s.service

import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.process.ProcessOutputType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key
import io.github.future0923.debug.tools.idea.k8s.utils.K8sPortUtils
import io.github.future0923.debug.tools.idea.state.ProjectState

@Service(Service.Level.PROJECT)
class K8sPortForwardManager(private val project: Project) : Disposable {

    companion object {
        private val LOG = Logger.getInstance(K8sPortForwardManager::class.java)

        fun getInstance(project: Project): K8sPortForwardManager {
            return project.getService(K8sPortForwardManager::class.java)
        }

        internal fun matchesTargetIdentity(
            existingContext: String?,
            existingNamespace: String?,
            existingTargetName: String?,
            existingPodName: String?,
            targetName: String?,
            podName: String?,
            namespace: String? = null,
            context: String? = null,
        ): Boolean {
            if (!context.isNullOrEmpty() && (existingContext ?: "") != context) {
                return false
            }
            if (!namespace.isNullOrEmpty() && !existingNamespace.isNullOrEmpty() && existingNamespace != namespace) {
                return false
            }
            if (!targetName.isNullOrEmpty() && existingTargetName == targetName) {
                return true
            }
            if (!podName.isNullOrEmpty() && existingPodName == podName) {
                return true
            }
            return false
        }
    }

    data class TunnelSession(
        val context: String?,
        val namespace: String,
        val podName: String,
        val targetName: String,
        val localTcpPort: Int,
        val localHttpPort: Int,
        val processHandler: ProcessHandler,
        val startedAt: Long = System.currentTimeMillis(),
    )

    private val activeSessions = linkedMapOf<Int, TunnelSession>()

    val activeSession: TunnelSession?
        @Synchronized
        get() = activeSessions.values.lastOrNull { !it.processHandler.isProcessTerminated }

    init {
        Disposer.register(project, this)
    }

    @Synchronized
    fun getActiveSessions(): List<TunnelSession> {
        return activeSessions.values.filter { !it.processHandler.isProcessTerminated }
    }

    @Synchronized
    fun findSession(
        context: String? = null,
        namespace: String? = null,
        podName: String? = null,
        targetName: String? = null,
        localTcpPort: Int? = null,
    ): TunnelSession? {
        val hasTargetIdentity = !podName.isNullOrEmpty() || !targetName.isNullOrEmpty() || !namespace.isNullOrEmpty() || !context.isNullOrEmpty()
        if (localTcpPort != null) {
            val byPort = activeSessions[localTcpPort]
            if (byPort != null && !byPort.processHandler.isProcessTerminated) {
                if (!hasTargetIdentity || matchesTarget(byPort, targetName, podName, namespace, context)) {
                    return byPort
                }
            }
        }
        if (hasTargetIdentity) {
            return activeSessions.values.lastOrNull {
                !it.processHandler.isProcessTerminated && matchesTarget(it, targetName, podName, namespace, context)
            }
        }
        return activeSession
    }

    @Synchronized
    fun getReservedPortsForOtherTargets(
        targetName: String?,
        podName: String? = null,
        namespace: String? = null,
        context: String? = null,
    ): Set<Int> {
        val reserved = mutableSetOf<Int>()
        for (session in activeSessions.values) {
            if (!session.processHandler.isProcessTerminated && !matchesTarget(session, targetName, podName, namespace, context)) {
                reserved.add(session.localTcpPort)
                reserved.add(session.localHttpPort)
            }
        }
        try {
            val projectState = ProjectState.getInstance(project)
            for (info in projectState.getConnectionInfos()) {
                if (info.source != ProjectState.ConnectionSource.REMOTE) continue
                val meta = info.k8sMetadata
                if (meta != null && matchesTargetIdentity(
                        existingContext = meta.context,
                        existingNamespace = meta.namespace,
                        existingTargetName = meta.targetName,
                        existingPodName = meta.podName,
                        targetName = targetName,
                        podName = podName,
                        namespace = namespace,
                        context = context,
                    )
                ) {
                    continue
                }
                reserved.add(info.port)
                info.httpPort?.let { reserved.add(it) }
            }
        } catch (ignored: Exception) {
        }
        return reserved
    }

    private fun matchesTarget(
        session: TunnelSession,
        targetName: String?,
        podName: String?,
        namespace: String? = null,
        context: String? = null,
    ): Boolean {
        return matchesTargetIdentity(
            existingContext = session.context,
            existingNamespace = session.namespace,
            existingTargetName = session.targetName,
            existingPodName = session.podName,
            targetName = targetName,
            podName = podName,
            namespace = namespace,
            context = context,
        )
    }

    @Synchronized
    @Throws(Exception::class)
    fun startTunnel(
        context: String? = null,
        namespace: String,
        podName: String,
        targetName: String,
        localTcp: Int,
        remoteTcp: Int,
        localHttp: Int,
        remoteHttp: Int,
        autoAllocateLocalPorts: Boolean = true,
    ): TunnelSession {
        // Only stop existing tunnel if it belongs to the same context/namespace/target/pod (keep other K8s connections alive)
        val sameTargetSessions = activeSessions.values
            .filter { matchesTarget(it, targetName, podName, namespace, context) }
            .toList()
        for (existing in sameTargetSessions) {
            stopTunnel(
                podName = existing.podName,
                localTcpPort = existing.localTcpPort,
                targetName = existing.targetName,
                namespace = existing.namespace,
                context = existing.context,
            )
        }

        val reservedPorts = getReservedPortsForOtherTargets(targetName, podName, namespace, context)
        val actualLocalTcp = if (autoAllocateLocalPorts) {
            K8sPortUtils.findAvailablePort(localTcp, reservedPorts)
        } else {
            localTcp
        }
        val actualLocalHttp = if (autoAllocateLocalPorts) {
            K8sPortUtils.findAvailablePort(
                if (localHttp == actualLocalTcp) actualLocalTcp + 1 else localHttp,
                reservedPorts + actualLocalTcp
            )
        } else {
            localHttp
        }

        LOG.info("Starting kubectl port-forward for $namespace/$podName ($actualLocalTcp:$remoteTcp, $actualLocalHttp:$remoteHttp)" +
                (if (context != null) " [context=$context]" else ""))
        val handler = K8sCliService.instance.startPortForward(
            context,
            namespace,
            podName,
            actualLocalTcp,
            remoteTcp,
            actualLocalHttp,
            remoteHttp
        )

        val stderrBuffer = StringBuilder()
        handler.addProcessListener(object : ProcessListener {
            override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                val text = event.text
                if (outputType == ProcessOutputType.STDERR) {
                    stderrBuffer.append(text)
                }
                LOG.debug("[kubectl port-forward] $text")
            }

            override fun processTerminated(event: ProcessEvent) {
                LOG.info("kubectl port-forward process terminated for $namespace/$podName (exit code: ${event.exitCode})")
                synchronized(this@K8sPortForwardManager) {
                    val current = activeSessions[actualLocalTcp]
                    if (current?.processHandler == handler) {
                        activeSessions.remove(actualLocalTcp)
                    }
                }
            }
        })

        handler.startNotify()

        // Wait for local ports to be ready, aborting early if process terminates
        val tcpOk = K8sPortUtils.waitForPort(actualLocalTcp, 15, handler)
        val httpOk = K8sPortUtils.waitForPort(actualLocalHttp, 15, handler)

        if (handler.isProcessTerminated || !tcpOk || !httpOk) {
            try {
                handler.destroyProcess()
            } catch (e: Exception) {
                LOG.warn("Error destroying failed port-forward process", e)
            }
            val err = stderrBuffer.toString().trim()
            val reason = if (err.isNotEmpty()) err else "Timeout waiting for port-forward tunnel to become ready on 127.0.0.1:$actualLocalTcp & $actualLocalHttp"
            throw RuntimeException("kubectl port-forward failed: $reason")
        }

        val session = TunnelSession(context, namespace, podName, targetName, actualLocalTcp, actualLocalHttp, handler)
        this.activeSessions[actualLocalTcp] = session
        return session
    }

    @Synchronized
    fun stopTunnel(
        podName: String? = null,
        localTcpPort: Int? = null,
        targetName: String? = null,
        namespace: String? = null,
        context: String? = null,
    ) {
        val hasTargetIdentity = !podName.isNullOrEmpty() || !targetName.isNullOrEmpty()
        val sessionsToStop = when {
            localTcpPort != null -> {
                val byPort = activeSessions[localTcpPort]
                if (byPort != null) {
                    if (!hasTargetIdentity || matchesTarget(byPort, targetName, podName, namespace, context)) {
                        listOfNotNull(activeSessions.remove(localTcpPort))
                    } else {
                        LOG.warn(
                            "Port $localTcpPort is owned by tunnel ${byPort.namespace}/${byPort.podName} (${byPort.targetName}), " +
                                "not requested target ${namespace ?: ""}/${podName ?: targetName ?: ""}; searching by target identity instead."
                        )
                        val matchedByTarget = activeSessions.values.filter {
                            matchesTarget(it, targetName, podName, namespace, context)
                        }
                        matchedByTarget.forEach { activeSessions.remove(it.localTcpPort) }
                        matchedByTarget
                    }
                } else if (hasTargetIdentity) {
                    val matchedByTarget = activeSessions.values.filter {
                        matchesTarget(it, targetName, podName, namespace, context)
                    }
                    matchedByTarget.forEach { activeSessions.remove(it.localTcpPort) }
                    matchedByTarget
                } else {
                    emptyList()
                }
            }
            hasTargetIdentity -> {
                val matched = activeSessions.values.filter {
                    matchesTarget(it, targetName, podName, namespace, context)
                }
                matched.forEach { activeSessions.remove(it.localTcpPort) }
                matched
            }
            else -> {
                val all = activeSessions.values.toList()
                activeSessions.clear()
                all
            }
        }

        for (session in sessionsToStop) {
            stopSingleSession(session)
        }
    }

    private fun stopSingleSession(session: TunnelSession) {
        LOG.info("Stopping active K8s port-forward tunnel: ${session.namespace}/${session.targetName} (localTcp=${session.localTcpPort})")

        // Disconnect associated DebugTools client connection if active so it doesn't continuously reconnect, but retain card for reconnection
        try {
            val connectionId = "remote:127.0.0.1:${session.localTcpPort}"
            val projectState = ProjectState.getInstance(project)
            val info = projectState.getConnectionInfo(connectionId)
            val meta = info?.k8sMetadata
            val belongsToSession = meta == null || matchesTarget(session, meta.targetName, meta.podName, meta.namespace, meta.context)
            if (info != null && belongsToSession && info.client.isActive) {
                LOG.info("Disconnecting associated DebugTools client connection for tunnel: $connectionId")
                projectState.disconnectConnection(connectionId)
            }
        } catch (e: Exception) {
            LOG.warn("Error disconnecting DebugTools connection on tunnel stop", e)
        }

        val cleanupProcess = Runnable {
            try {
                if (!session.processHandler.isProcessTerminated) {
                    session.processHandler.destroyProcess()
                    session.processHandler.waitFor(3000)
                }
            } catch (e: Exception) {
                LOG.warn("Error terminating port-forward process", e)
            }
            K8sPortUtils.waitForPortRelease(session.localTcpPort, 3)
            K8sPortUtils.waitForPortRelease(session.localHttpPort, 3)
        }

        if (ApplicationManager.getApplication()?.isDispatchThread == true) {
            try {
                if (!session.processHandler.isProcessTerminated) {
                    session.processHandler.destroyProcess()
                }
            } catch (e: Exception) {
                LOG.warn("Error destroying port-forward process on EDT", e)
            }
            ApplicationManager.getApplication().executeOnPooledThread(cleanupProcess)
        } else {
            cleanupProcess.run()
        }
    }

    @Synchronized
    fun isTunnelActive(
        podName: String? = null,
        localTcpPort: Int? = null,
        targetName: String? = null,
        namespace: String? = null,
        context: String? = null,
    ): Boolean {
        val hasTargetIdentity = !podName.isNullOrEmpty() || !targetName.isNullOrEmpty()
        if (localTcpPort != null) {
            val byPort = activeSessions[localTcpPort]
            if (byPort != null && !byPort.processHandler.isProcessTerminated) {
                if (!hasTargetIdentity || matchesTarget(byPort, targetName, podName, namespace, context)) {
                    return true
                }
            }
            if (hasTargetIdentity) {
                return activeSessions.values.any {
                    !it.processHandler.isProcessTerminated && matchesTarget(it, targetName, podName, namespace, context)
                }
            }
            return false
        }
        if (hasTargetIdentity) {
            return activeSessions.values.any {
                !it.processHandler.isProcessTerminated && matchesTarget(it, targetName, podName, namespace, context)
            }
        }
        val session = activeSession
        return session != null && !session.processHandler.isProcessTerminated
    }

    override fun dispose() {
        stopTunnel()
    }
}
