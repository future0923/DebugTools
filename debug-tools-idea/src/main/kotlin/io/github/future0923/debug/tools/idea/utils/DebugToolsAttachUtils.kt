package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.util.concurrency.AppExecutorUtil
import com.sun.tools.attach.AgentLoadException
import com.sun.tools.attach.VirtualMachine
import com.sun.tools.attach.VirtualMachineDescriptor
import io.github.future0923.debug.tools.base.config.AgentArgs
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.DebugToolsPortAllocator
import io.github.future0923.debug.tools.idea.client.http.HttpClientUtils
import io.github.future0923.debug.tools.idea.client.socket.DebugToolsTcpClient
import io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO
import io.github.future0923.debug.tools.idea.patcher.DebugToolsJavaProgramPatcher
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.io.IOException

/**
 * 本地/远程 attach agent 的工具方法。
 */
object DebugToolsAttachUtils {

    private val log = Logger.getInstance(DebugToolsAttachUtils::class.java)

    /**
     * 本地连接重连前解析出的目标进程，避免应用重启后继续使用失效 PID。
     */
    sealed class LocalReconnectTarget {
        data class Resolved(val pid: String, val applicationName: String) : LocalReconnectTarget()
        object NotFound : LocalReconnectTarget()
        object Ambiguous : LocalReconnectTarget()
    }

    fun vmList(project: Project): List<VirtualMachineDescriptorDTO> {
        val descriptorList = VirtualMachine.list()
        val pidSet = descriptorList.map(VirtualMachineDescriptor::id).toSet()
        val projectState = ProjectState.getInstance(project)
        projectState.refreshShortenCommandLine(pidSet)
        val attachDescriptors = descriptorList
            .mapNotNull { descriptor ->
                val attachName = normalizeDisplayName(
                    projectState.getShortenCommandLine(descriptor.id(), descriptor.displayName())
                )
                if (!isAttachableDisplayName(attachName)) return@mapNotNull null
                val runContext = projectState.getRunContext(descriptor.id())
                VirtualMachineDescriptorDTO(
                    pid = descriptor.id(),
                    displayName = attachName,
                    attachName = attachName,
                    configurationName = runContext?.configurationName,
                    moduleName = runContext?.configurationModuleName ?: runContext?.mainClassModuleName,
                    projectName = runContext?.projectName,
                )
            }
        val mergedDescriptors = mergeRunContextDescriptors(
            attachDescriptors = attachDescriptors,
            runContexts = projectState.getRunContexts(),
            isAlive = ::isProcessAlive,
        )
        rememberMissingMainClassModulesAsync(project, mergedDescriptors)
        return mergedDescriptors
    }

    internal fun mergeRunContextDescriptors(
        attachDescriptors: List<VirtualMachineDescriptorDTO>,
        runContexts: Map<String, ProjectState.RunContext>,
        isAlive: (String) -> Boolean,
    ): List<VirtualMachineDescriptorDTO> {
        val descriptorMap = linkedMapOf<String, VirtualMachineDescriptorDTO>()
        attachDescriptors.forEach { descriptor ->
            val context = runContexts[descriptor.pid]
            descriptorMap[descriptor.pid] = if (context == null || !sameMainClass(descriptor.displayName, context.mainClassName)) {
                descriptor
            } else {
                descriptor.copy(
                    configurationName = descriptor.configurationName ?: context.configurationName,
                    moduleName = descriptor.moduleName
                        ?: context.configurationModuleName
                        ?: context.mainClassModuleName,
                    projectName = descriptor.projectName ?: context.projectName,
                )
            }
        }

        runContexts.forEach { (pid, context) ->
            if (descriptorMap.containsKey(pid) || !isAlive(pid)) return@forEach
            val displayName = context.mainClassName?.takeIf { it.isNotBlank() }
                ?: context.configurationName?.takeIf { it.isNotBlank() }
                ?: return@forEach
            if (!isAttachableDisplayName(displayName)) return@forEach

            descriptorMap[pid] = VirtualMachineDescriptorDTO(
                pid = pid,
                displayName = displayName,
                attachName = context.configurationName?.takeIf { it.isNotBlank() } ?: displayName,
                configurationName = context.configurationName,
                moduleName = context.configurationModuleName ?: context.mainClassModuleName,
                projectName = context.projectName,
            )
        }

        return descriptorMap.values.toList()
    }

    private fun sameMainClass(displayName: String, contextMainClassName: String?): Boolean {
        val normalizedDisplayName = displayName.substringBefore(' ').trim()
        return contextMainClassName.isNullOrBlank() || normalizedDisplayName == contextMainClassName.trim()
    }

    /**
     * 找出 Attach API 已能提供完整主类、但 IDEA 运行上下文还没模块信息的进程。
     */
    internal fun descriptorsMissingMainClassModule(
        descriptors: List<VirtualMachineDescriptorDTO>,
    ): List<Pair<String, String>> {
        return descriptors.mapNotNull { descriptor ->
            if (!descriptor.moduleName.isNullOrBlank()) return@mapNotNull null
            val mainClassName = descriptor.displayName.substringBefore(' ').takeIf { name ->
                name.contains('.') &&
                        !name.endsWith(".jar", ignoreCase = true) &&
                        !name.endsWith(".zip", ignoreCase = true) &&
                        name != "org.codehaus.plexus.classworlds.launcher.Launcher" &&
                        name != "org.codehaus.classworlds.Launcher"
            } ?: return@mapNotNull null
            descriptor.pid to mainClassName
        }
    }

    private fun rememberMissingMainClassModulesAsync(
        project: Project,
        descriptors: List<VirtualMachineDescriptorDTO>,
    ) {
        val lookups = descriptorsMissingMainClassModule(descriptors)
        if (lookups.isEmpty()) return
        // 批量主类查找依赖 Java 索引，等待 smart mode 后统一补齐模块信息。
        ReadAction.nonBlocking<List<MainClassModuleLookupResult>> {
            lookups.mapNotNull { (pid, mainClassName) ->
                val moduleName = findMainClassModuleName(project, mainClassName) ?: return@mapNotNull null
                MainClassModuleLookupResult(pid, mainClassName, moduleName)
            }
        }
            .inSmartMode(project)
            .expireWith(project)
            .submit(AppExecutorUtil.getAppExecutorService())
            .onSuccess { results ->
                if (project.isDisposed) return@onSuccess
                val projectState = ProjectState.getInstance(project)
                results.forEach { result ->
                    val moduleName = result.moduleName
                    val mainClassName = result.mainClassName
                    val context = projectState.getRunContext(result.pid)
                    if (context?.mainClassModuleName == moduleName) return@forEach
                    projectState.setRunContext(
                        result.pid,
                        (context ?: ProjectState.RunContext(
                            mainClassName = mainClassName,
                            configurationName = null,
                            configurationModuleName = null,
                            mainClassModuleName = null,
                            projectName = project.name,
                        )).copy(
                            mainClassName = context?.mainClassName ?: mainClassName,
                            mainClassModuleName = moduleName,
                            projectName = context?.projectName ?: project.name,
                        )
                    )
                }
            }
    }

    private fun findMainClassModuleName(project: Project, mainClassName: String): String? {
        val psiClass = JavaPsiFacade.getInstance(project)
            .findClass(mainClassName, GlobalSearchScope.projectScope(project))
        return psiClass?.let { ModuleUtilCore.findModuleForPsiElement(it)?.name }
    }

    private data class MainClassModuleLookupResult(
        val pid: String,
        val mainClassName: String,
        val moduleName: String,
    )

    fun attachRemote(
        project: Project,
        host: String?,
        tcpPort: Int,
        httpPort: Int?,
        remark: String?,
        k8sMetadata: ProjectState.K8sConnectionMetadata? = null,
    ) {
        if (host == null) {
            return
        }
        val applicationName = try {
            HttpClientUtils.getApplicationName(project, host, httpPort)
        } catch (e: Exception) {
            DebugToolsNotifierUtil.notifyError(project, e.message ?: e.javaClass.name)
            return
        }
        val projectState = ProjectState.getInstance(project)
        val connectionId = remoteConnectionId(host, tcpPort)
        val existingInfo = projectState.getConnectionInfo(connectionId)
        if (existingInfo != null) {
            if (existingInfo.client.isActive && existingInfo.applicationName == applicationName && existingInfo.remark == remark) {
                return
            }
            projectState.closeConnection(existingInfo.connectionId)
        }
        val info = projectState.createConnectionInfo(
            applicationName = applicationName,
            pid = null,
            host = host,
            port = tcpPort,
            httpPort = httpPort,
            connectionId = connectionId,
            source = ProjectState.ConnectionSource.REMOTE,
            remark = remark,
            k8sMetadata = k8sMetadata,
        )
        val client = info.client
        try {
            client.connect(
                {
                    projectState.upsertConnectionInfo(info)
                },
                {
                    info.closeStateListener()
                    client.stop()
                    showConnectionError(project, "Connection failed")
                }
            )
        } catch (ex: Exception) {
            info.closeStateListener()
            client.stop()
            showConnectionError(project, ex.message)
        }
    }

    /**
     * 远程连接按 endpoint 生成唯一 ID，允许同一应用名同时存在本地和远程连接。
     */
    private fun remoteConnectionId(host: String, tcpPort: Int): String {
        return "remote:$host:$tcpPort"
    }

    fun attachLocal(project: Project, pid: String?, applicationName: String?, agentPath: String?, onConnected: Runnable?) {
        if (pid == null || applicationName == null || agentPath == null) {
            return
        }
        val projectState = ProjectState.getInstance(project)
        if (!projectState.tryStartLocalAttach(pid)) {
            log.debug("忽略同一 PID 的重复 attach: $pid")
            return
        }
        val preparedConnection = try {
            val connectionId = localConnectionIdForAttach(
                infos = projectState.getConnectionInfos(),
                applicationName = applicationName,
                pid = pid,
            )
            val portKey = localPortKey(applicationName, pid)
            val tcpPort = DebugToolsPortAllocator.getTcpPort(portKey)
            val httpPort = DebugToolsPortAllocator.getHttpPort(portKey)
            staleLocalConnectionIdsForReplacement(
                infos = projectState.getConnectionInfos(),
                applicationName = applicationName,
                pid = pid,
            ).filterNot { staleConnectionId -> staleConnectionId == connectionId }
                .forEach(projectState::closeConnection)
            val info = projectState.getConnectionInfo(connectionId)
            if (canReuseLocalConnection(info, pid, applicationName, info?.client?.isActive == true)) {
                projectState.finishLocalAttach(pid)
                onConnected?.run()
                return
            }
            if (info != null && shouldCloseExistingLocalConnectionBeforeAttach(info, pid)) {
                projectState.closeConnection(info.connectionId)
            }
            val client = projectState.connectApplication(
                applicationName,
                pid,
                "127.0.0.1",
                tcpPort,
                httpPort,
                connectionId,
                ProjectState.ConnectionSource.LOCAL,
            ).client
            PreparedLocalConnection(client, tcpPort, httpPort)
        } catch (e: Exception) {
            projectState.finishLocalAttach(pid)
            log.error("准备本地 attach 连接失败 [errMsg:{}]", e.message)
            return
        }
        val client = preparedConnection.client
        val tcpPort = preparedConnection.tcpPort
        val httpPort = preparedConnection.httpPort
        val connectSucceeded = Runnable {
            projectState.finishLocalAttach(pid)
            onConnected?.run()
        }
        val connectFailed = Runnable {
            projectState.finishLocalAttach(pid)
            client.markConnectFailed()
        }
        try {
            client.connect(
                connectSucceeded,
                {
                    val agentArgs = localAttachAgentArgs(
                        project, applicationName, tcpPort, httpPort, DebugToolsGlobalSettingState.getInstance(),
                    )
                    attach(
                        {
                            try {
                                client.connect(
                                    connectSucceeded,
                                    Runnable {
                                        connectFailed.run()
                                        DebugToolsNotifierUtil.notifyError(
                                            project,
                                            DebugToolsBundle.message("error.attach.server.refused")
                                        )
                                    }
                                )
                            } catch (ex: Exception) {
                                log.error("start client exception", ex)
                                connectFailed.run()
                                DebugToolsNotifierUtil.notifyError(
                                    project,
                                    DebugToolsBundle.message("error.attach.server.refused")
                                )
                            }
                        },
                        project,
                        pid,
                        agentPath,
                        agentArgs.format(),
                        connectFailed,
                    )
                }
            )
        } catch (e: Exception) {
            log.error("attach失败 [errMsg:{}]", e.message)
            connectFailed.run()
        }
    }

    /** 首次本地附着下发运行配置，日志级别需在 agent 启动 server 前应用。 */
    internal fun localAttachAgentArgs(
        project: Project,
        applicationName: String,
        tcpPort: Int,
        httpPort: Int,
        settingState: DebugToolsGlobalSettingState,
    ): AgentArgs = AgentArgs().apply {
        logLevel = settingState.logLevel
        DebugToolsJavaProgramPatcher.applySqlHistoryContext(
            agentArgs = this,
            projectName = project.name,
            projectBasePath = project.basePath,
            applicationName = applicationName,
        )
        this.tcpPort = tcpPort.toString()
        this.httpPort = httpPort.toString()
    }

    /**
     * 本地应用重启会产生新 PID，即使旧 socket 尚未判死，也不能复用旧连接。
     */
    internal fun canReuseLocalConnection(
        info: ProjectState.ConnectionInfo?,
        pid: String,
        applicationName: String,
        active: Boolean,
    ): Boolean {
        return info != null &&
                info.connectionId == localConnectionId(applicationName, pid) &&
                info.pid == pid &&
                active
    }

    /**
     * 自动附着重启同一应用时清理已结束 PID 的旧连接，同时保留仍在运行的同名多实例。
     */
    internal fun staleLocalConnectionIdsForReplacement(
        infos: List<ProjectState.ConnectionInfo>,
        applicationName: String,
        pid: String,
        isAlive: (String) -> Boolean = ::isProcessAlive,
    ): List<String> {
        return uniqueStoppedLocalApplicationCandidates(infos, applicationName, pid, isAlive)
            .map { info -> info.connectionId }
    }

    /**
     * 本地应用重启后用新 PID 接管旧卡片，保留用户配置但重建运行态连接。
     */
    internal fun localConnectionIdForAttach(
        infos: List<ProjectState.ConnectionInfo>,
        applicationName: String,
        pid: String,
        isAlive: (String) -> Boolean = ::isProcessAlive,
    ): String {
        return uniqueStoppedLocalApplicationCandidates(infos, applicationName, pid, isAlive)
            .firstOrNull()
            ?.connectionId
            ?: localConnectionId(applicationName, pid)
    }

    /**
     * 同 PID 重试 attach 时关闭旧 client；跨 PID 接管时保留旧卡片给 ProjectState 迁移配置。
     */
    internal fun shouldCloseExistingLocalConnectionBeforeAttach(
        info: ProjectState.ConnectionInfo,
        pid: String,
    ): Boolean {
        return info.source != ProjectState.ConnectionSource.LOCAL || info.pid == pid
    }

    /**
     * 本地 attach 连接必须按 PID 隔离，避免同名 JVM 复用旧应用的端口和连接。
     */
    internal fun localConnectionId(applicationName: String, pid: String): String {
        return "local:$applicationName:$pid"
    }

    /**
     * 本地启动配置常保存短名，而 Attach API 可能返回完整主类名；只在一侧是短名时认为等价。
     */
    internal fun localApplicationNameMatches(left: String, right: String): Boolean {
        val leftName = left.trim()
        val rightName = right.trim()
        if (leftName == rightName) return true
        val leftShortName = localApplicationShortName(leftName)
        val rightShortName = localApplicationShortName(rightName)
        return leftName == rightShortName || rightName == leftShortName
    }

    private fun uniqueStoppedLocalApplicationCandidates(
        infos: List<ProjectState.ConnectionInfo>,
        applicationName: String,
        pid: String,
        isAlive: (String) -> Boolean,
    ): List<ProjectState.ConnectionInfo> {
        val candidates = infos.filter { info ->
            val oldPid = info.pid ?: return@filter false
            info.source == ProjectState.ConnectionSource.LOCAL &&
                    localApplicationNameMatches(info.applicationName, applicationName) &&
                    oldPid != pid &&
                    !isAlive(oldPid)
        }
        return candidates.takeIf { it.size == 1 }.orEmpty()
    }

    private fun localApplicationShortName(applicationName: String): String {
        return applicationName.substringBefore(' ').substringAfterLast('.').trim()
    }

    private fun localPortKey(applicationName: String, pid: String): String {
        return "${localConnectionId(applicationName, pid)}:port"
    }

    internal fun resolveLocalReconnectTarget(
        oldPid: String?,
        applicationName: String,
        descriptors: List<VirtualMachineDescriptorDTO>,
    ): LocalReconnectTarget {
        descriptors
            .firstOrNull { descriptor ->
                descriptor.pid == oldPid && descriptorMatchesApplication(descriptor, applicationName)
            }
            ?.let { descriptor ->
                return LocalReconnectTarget.Resolved(descriptor.pid, descriptor.attachName)
            }

        val matchedDescriptors = descriptors.filter { descriptor -> descriptorMatchesApplication(descriptor, applicationName) }
        return when (matchedDescriptors.size) {
            0 -> LocalReconnectTarget.NotFound
            1 -> matchedDescriptors.first().let { descriptor ->
                LocalReconnectTarget.Resolved(descriptor.pid, descriptor.attachName)
            }
            else -> LocalReconnectTarget.Ambiguous
        }
    }

    private fun descriptorMatchesApplication(
        descriptor: VirtualMachineDescriptorDTO,
        applicationName: String,
    ): Boolean {
        return localApplicationNameMatches(descriptor.attachName, applicationName) ||
                localApplicationNameMatches(descriptor.displayName, applicationName) ||
                descriptor.configurationName?.let { localApplicationNameMatches(it, applicationName) } == true
    }

    internal fun normalizeDisplayName(displayName: String): String {
        val trimmed = displayName.trim()
        if (!trimmed.startsWith(COMMAND_LINE_WRAPPER)) return trimmed

        val mainClassName = trimmed.split(Regex("\\s+")).getOrNull(2).orEmpty()
        return mainClassName.ifBlank { trimmed }
    }

    internal fun isAttachableDisplayName(displayName: String): Boolean {
        val trimmed = displayName.trim()
        return trimmed.isNotEmpty() &&
                !trimmed.startsWith("org.gradle") &&
                !trimmed.startsWith("worker.org.gradle") &&
                !trimmed.startsWith("org.jetbrains") &&
                !trimmed.startsWith("com.intellij") &&
                !trimmed.startsWith("jdk.jartool/") &&
                !trimmed.startsWith("sun.tools.jar.Main")
    }

    private fun isProcessAlive(pid: String): Boolean {
        val pidValue = pid.toLongOrNull() ?: return false
        return ProcessHandle.of(pidValue).map { handle -> handle.isAlive }.orElse(false)
    }

    fun attach(
        runnable: Runnable,
        project: Project,
        pid: String,
        agentPath: String,
        agentParam: String,
        onFailed: Runnable? = null,
    ) {
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                runWithAttachConflictRetry {
                    var virtualMachine: VirtualMachine? = null
                    try {
                        virtualMachine = VirtualMachine.attach(pid)
                        virtualMachine.loadAgent(agentPath, agentParam)
                    } finally {
                        try {
                            virtualMachine?.detach()
                        } catch (_: Exception) {
                        }
                    }
                }
                runnable.run()
            } catch (ioException: IOException) {
                if (ioException.message != null && ioException.message!!.contains("Non-numeric value found")) {
                    log.warn("jdk较低版本附加较高版本，没有影响可以忽略")
                    runnable.run()
                } else {
                    when {
                        ioException.message == "No such process" -> DebugToolsNotifierUtil.notifyError(project, "没有找到attach这个进程，请刷新重新attach")
                        ioException.message == "Connection refused" -> DebugToolsNotifierUtil.notifyError(project, "进程拒绝连接，请确认进程已经启动")
                        isAttachFileConflict(ioException) -> {
                            log.warn("JVM attach 临时文件冲突，重试已耗尽", ioException)
                            DebugToolsNotifierUtil.notifyError(
                                project,
                                DebugToolsBundle.message("error.attach.concurrent.conflict")
                            )
                        }
                        else -> {
                            log.error("attach agent error：", ioException)
                            DebugToolsNotifierUtil.notifyError(project, "attach agent error：" + ioException.message)
                        }
                    }
                    onFailed?.run()
                }
            } catch (agentLoadException: AgentLoadException) {
                if ("0" == agentLoadException.message ||
                    "Failed to load agent library: 0" == agentLoadException.message
                ) {
                    log.warn("jdk较高版本附加较低版本，没有影响可以忽略")
                    runnable.run()
                } else {
                    log.error("attach核心依赖失败 [errMsg:{}]", agentLoadException.message)
                    DebugToolsNotifierUtil.notifyError(project, "attach失败:" + agentLoadException.message)
                    onFailed?.run()
                }
            } catch (exception: Exception) {
                log.error("attach失败 [errMsg:{}]", exception.message)
                DebugToolsNotifierUtil.notifyError(project, "attach失败:" + exception.message)
                onFailed?.run()
            }
        }
    }

    /**
     * Attach Listener 初始化时可能与其他工具争用触发文件，短暂退避后重新执行。
     */
    internal fun runWithAttachConflictRetry(
        maxAttempts: Int = ATTACH_CONFLICT_MAX_ATTEMPTS,
        retryDelayMillis: Long = ATTACH_CONFLICT_RETRY_DELAY_MILLIS,
        sleeper: (Long) -> Unit = Thread::sleep,
        operation: () -> Unit,
    ) {
        require(maxAttempts > 0) { "maxAttempts must be positive" }
        repeat(maxAttempts) { attempt ->
            try {
                operation()
                return
            } catch (ioException: IOException) {
                if (!isAttachFileConflict(ioException) || attempt == maxAttempts - 1) {
                    throw ioException
                }
                log.debug("JVM attach 临时文件冲突，准备重试: ${attempt + 1}/$maxAttempts")
                sleeper(retryDelayMillis)
            }
        }
    }

    internal fun isAttachFileConflict(exception: IOException): Boolean {
        return exception.message?.contains("File exists", ignoreCase = true) == true
    }

    /**
     * 连接失败提示回到 EDT 展示，避免 Netty 回调线程直接操作 Swing。
     */
    private fun showConnectionError(project: Project, message: String?) {
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) {
                Messages.showErrorDialog(project, message, "Connection Error")
            }
        }
    }

    private const val COMMAND_LINE_WRAPPER = "com.intellij.rt.execution.CommandLineWrapper"
    private const val ATTACH_CONFLICT_MAX_ATTEMPTS = 5
    private const val ATTACH_CONFLICT_RETRY_DELAY_MILLIS = 200L

    /** 已完成同步准备、等待异步连接或注入的本地连接。 */
    private data class PreparedLocalConnection(
        val client: DebugToolsTcpClient,
        val tcpPort: Int,
        val httpPort: Int,
    )
}
