package io.github.future0923.debug.tools.idea.state

import com.intellij.openapi.components.Service
import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.enums.PrintSqlType
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.common.protocal.packet.Packet
import io.github.future0923.debug.tools.idea.client.socket.ClientConfig
import io.github.future0923.debug.tools.idea.client.socket.ClientConnectState
import io.github.future0923.debug.tools.idea.client.socket.ClientDispatcherFactory
import io.github.future0923.debug.tools.idea.client.socket.DebugToolsTcpClient
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokeResponseService
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * @author future0923
 */
@Service(Service.Level.PROJECT)
class ProjectState(
    private val project: Project,
) : Disposable {

    /**
     * 项目打开时间
     */
    var projectOpenTime: Long = System.currentTimeMillis()
        private set

    /**
     * 项目跟踪方法及其所属连接，避免多服务场景取消 Trace 时丢失目标服务。
     */
    private val traceMethods: MutableMap<String, MutableSet<String>> = ConcurrentHashMap()

    /**
     * 当前项目持有的 TCP 连接运行态，跟随 Project 生命周期释放。
     */
    private val connectionInfos: MutableMap<String, ConnectionInfo> = linkedMapOf()

    /**
     * 当前 IDE 会话内 Groovy Scratch 文件到连接 id 的绑定，避免把路由数据写进用户脚本。
     */
    private val groovyConsoleConnectionIds: MutableMap<String, String> = ConcurrentHashMap()

    /**
     * 连接列表变更监听器，用于让新版 ToolWindow 在运行态数据写入后刷新。
     */
    private val connectionInfosListeners = CopyOnWriteArrayList<() -> Unit>()

    /**
     * 连接结构变更监听器，只在连接新增、移除或目标信息变化时触发。
     */
    private val connectionStructureListeners = CopyOnWriteArrayList<() -> Unit>()

    /**
     * 连接运行态监听器，携带具体连接和状态，供页面做窄范围刷新。
     */
    private val connectionRuntimeListeners = CopyOnWriteArrayList<(String, ClientConnectState) -> Unit>()

    /**
     * IDEA 启动进程上下文监听器，用于 attach 弹窗在后台补齐模块后轻量刷新。
     */
    private val runContextListeners = CopyOnWriteArrayList<() -> Unit>()

    /**
     * 当前 project 下的 shorten command line 映射
     * pid -> mainClassName
     */
    private val shortenCommandLineMap: MutableMap<String, String> = ConcurrentHashMap()

    /**
     * 当前 project 下 IDEA 启动的 Java 进程上下文，用于 attach 列表临时诊断同名启动类来源。
     */
    private val runContextMap: MutableMap<String, RunContext> = ConcurrentHashMap()

    /**
     * 正在执行自动或手动 attach 的本地 PID，避免同一进程被并发注入 agent。
     */
    private val attachingLocalPids: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * 重置项目打开时间
     */
    fun resetProjectOpenTime() {
        projectOpenTime = System.currentTimeMillis()
    }

    /**
     * 获取所有 trace method
     */
    fun getTraceMethods(): Set<String> {
        return traceMethods.keys.toSet()
    }

    /**
     * 获取指定 trace method 关联的连接 id。
     */
    fun getTraceMethodConnectionIds(qualifierMethod: String): Set<String> {
        return traceMethods[qualifierMethod]?.toSet().orEmpty()
    }

    /**
     * 添加 trace method
     */
    fun addTraceMethod(traceMethod: String, connectionId: String) {
        traceMethods.computeIfAbsent(traceMethod) { ConcurrentHashMap.newKeySet() }
            .add(connectionId)
    }

    /**
     * 删除 trace method
     */
    fun removeTraceMethod(qualifierMethod: String, connectionId: String) {
        val connectionIds = traceMethods[qualifierMethod] ?: return
        connectionIds.remove(connectionId)
        if (connectionIds.isEmpty()) {
            traceMethods.remove(qualifierMethod)
        }
    }

    /**
     * 是否包含指定 trace method
     */
    fun containsTraceMethod(qualifierMethod: String): Boolean {
        return traceMethods.contains(qualifierMethod)
    }

    /**
     * 清空 trace method
     */
    fun clearTraceMethods() {
        traceMethods.clear()
    }

    /**
     * 保存当前项目的单个应用连接运行态。
     */
    @Synchronized
    fun upsertConnectionInfo(info: ConnectionInfo): ConnectionInfo {
        connectionInfos[info.connectionId] = info
        notifyConnectionStructureChanged()
        return info
    }

    /**
     * 获取指定连接的运行态信息。
     */
    @Synchronized
    fun getConnectionInfo(connectionId: String): ConnectionInfo? {
        return connectionInfos[connectionId]
    }

    /**
     * 按应用名查找当前项目内的连接运行态。
     */
    @Synchronized
    fun getConnectionInfoByApplicationName(applicationName: String): ConnectionInfo? {
        return connectionInfos.values.firstOrNull { info -> info.applicationName == applicationName }
    }

    /**
     * 返回当前项目所有连接运行态快照。
     */
    @Synchronized
    fun getConnectionInfos(): List<ConnectionInfo> {
        return connectionInfos.values.toList()
    }

    /**
     * 创建或复用当前项目内的连接运行态。
     */
    @Synchronized
    fun connectApplication(
        applicationName: String,
        pid: String?,
        host: String,
        port: Int,
        httpPort: Int? = null,
        connectionId: String = applicationName,
        source: ConnectionSource = ConnectionSource.LOCAL,
        remark: String? = null,
        k8sMetadata: K8sConnectionMetadata? = null,
    ): ConnectionInfo {
        val existing = connectionInfos[connectionId]
        if (existing != null && sameConnectionApplication(existing, applicationName)) {
            if (existing.source == ConnectionSource.LOCAL && existing.pid != null && existing.pid != pid) {
                return replaceLocalConnectionInfo(existing, applicationName, pid, host, port, httpPort, remark)
            }
            // 失败重连耗尽后 client 已关闭 Netty 线程组，必须重建才能响应下一次 attach。
            if (existing.client.canConnect) {
                existing.pid = pid
                existing.source = source
                existing.host = host
                existing.port = port
                existing.httpPort = httpPort
                existing.remark = remark
                if (k8sMetadata != null) {
                    existing.k8sMetadata = k8sMetadata
                }
                notifyConnectionStructureChanged()
                return existing
            }
            closeConnection(connectionId)
        }
        getConnectionInfoByApplicationName(applicationName)
            ?.takeIf { sameApplication -> shouldReplaceSameApplicationConnection(sameApplication, connectionId, pid) }
            ?.let { sameApplication -> closeConnection(sameApplication.connectionId) }

        val info = createConnectionInfo(
            applicationName = applicationName,
            pid = pid,
            host = host,
            port = port,
            httpPort = httpPort,
            connectionId = connectionId,
            source = source,
            remark = remark,
            k8sMetadata = k8sMetadata,
        )
        upsertConnectionInfo(info)
        return info
    }

    /**
     * 应用重启时用新 PID 的运行态接管旧卡片，保留用户填写的连接配置。
     */
    private fun replaceLocalConnectionInfo(
        existing: ConnectionInfo,
        applicationName: String,
        pid: String?,
        host: String,
        port: Int,
        httpPort: Int?,
        remark: String?,
    ): ConnectionInfo {
        val oldConnectionId = existing.connectionId
        val newConnectionId = if (pid.isNullOrBlank()) oldConnectionId else "local:$applicationName:$pid"
        val userHeaders = existing.headerMap.toMap()
        val userRemark = existing.remark
        val userPrintSqlType = existing.printSqlType

        removeConnectionInfo(oldConnectionId)
        existing.client.stop()
        existing.closeStateListener()

        val replacement = createConnectionInfo(
            applicationName = applicationName,
            pid = pid,
            host = host,
            port = port,
            httpPort = httpPort,
            connectionId = newConnectionId,
            source = ConnectionSource.LOCAL,
            remark = remark ?: userRemark,
        )
        replacement.headerMap.clear()
        replacement.headerMap.putAll(userHeaders)
        replacement.printSqlType = userPrintSqlType
        migrateConnectionScopedSettings(oldConnectionId, newConnectionId)
        upsertConnectionInfo(replacement)
        return replacement
    }

    private fun migrateConnectionScopedSettings(oldConnectionId: String, newConnectionId: String) {
        if (oldConnectionId == newConnectionId) {
            return
        }
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val methodAroundName = settingState.getDefaultMethodAroundName(oldConnectionId)
        settingState.setDefaultMethodAroundName(newConnectionId, methodAroundName)
        settingState.setDefaultMethodAroundName(oldConnectionId, null)
        rebindGroovyConsoleConnections(oldConnectionId, newConnectionId)
    }

    /**
     * 同名本地应用可能同时存在多个 PID，不能因为展示名相同就关掉另一个 JVM 的连接。
     */
    private fun shouldReplaceSameApplicationConnection(
        sameApplication: ConnectionInfo,
        connectionId: String,
        pid: String?,
    ): Boolean {
        return sameApplication.connectionId == connectionId || sameApplication.pid == pid
    }

    private fun sameConnectionApplication(info: ConnectionInfo, applicationName: String): Boolean {
        if (info.applicationName == applicationName) {
            return true
        }
        return info.source == ConnectionSource.LOCAL &&
                DebugToolsAttachUtils.localApplicationNameMatches(info.applicationName, applicationName)
    }

    /**
     * 创建应用连接运行态但不写入列表，供远程连接成功后再展示。
     */
    fun createConnectionInfo(
        applicationName: String,
        pid: String?,
        host: String,
        port: Int,
        httpPort: Int? = null,
        connectionId: String = applicationName,
        source: ConnectionSource = ConnectionSource.LOCAL,
        remark: String? = null,
        k8sMetadata: K8sConnectionMetadata? = null,
    ): ConnectionInfo {
        val config = ClientConfig().apply {
            this.host = host
            this.port = port
        }
        val client = DebugToolsTcpClient(config, ClientDispatcherFactory.createDefault(project))
        val info = ConnectionInfo(
            connectionId = connectionId,
            applicationName = applicationName,
            pid = pid,
            source = source,
            host = host,
            port = port,
            httpPort = httpPort,
            remark = remark,
            // 连接 Header 只保存当前连接自己的覆盖项，全局 Header 在发起请求时动态合并。
            headerMap = linkedMapOf(),
            client = client,
            k8sMetadata = k8sMetadata,
        )
        info.stateListener = client.addStateListener { state ->
            notifyConnectionRuntimeChanged(info.connectionId, state)
            if (state == ClientConnectState.CONNECTED) {
                MethodInvokeResponseService.getInstance(project).recoverPendingResponses(info.connectionId)
            }
        }
        info.channelActiveListener = client.addChannelActiveListener {
            MethodInvokeResponseService.getInstance(project).recoverPendingResponses(info.connectionId)
        }
        return info
    }

    /**
     * 关闭并移除当前项目内的指定连接。
     */
    @Synchronized
    fun closeConnection(connectionId: String): ConnectionInfo? {
        val removed = removeConnectionInfo(connectionId) ?: return null
        removed.client.stop()
        removed.closeStateListener()
        return removed
    }

    /**
     * 停止指定连接的 client，但保留应用连接记录用于后续查看和重连。
     */
    @Synchronized
    fun stopConnection(connectionId: String): ConnectionInfo? {
        val info = connectionInfos[connectionId] ?: return null
        info.client.stop()
        info.closeStateListener()
        notifyConnectionInfosChanged()
        return info
    }

    /**
     * IDEA 启动的本地进程结束时停止旧 client，保留卡片供用户手动重连或新 PID 接管。
     */
    @Synchronized
    fun stopLocalConnectionByPid(pid: String): ConnectionInfo? {
        val info = connectionInfos.values.firstOrNull { candidate ->
            candidate.source == ConnectionSource.LOCAL && candidate.pid == pid
        } ?: return null
        info.client.stop()
        info.closeStateListener()
        notifyConnectionInfosChanged()
        return info
    }

    /**
     * 断开指定连接的本地 client，但保留应用连接记录用于后续重连。
     */
    @Synchronized
    fun disconnectConnection(connectionId: String): ConnectionInfo? {
        val info = connectionInfos[connectionId] ?: return null
        info.client.disconnect()
        info.closeStateListener()
        notifyConnectionInfosChanged()
        return info
    }

    /**
     * 更新指定连接自己的 Header 配置，不影响全局 Header。
     */
    @Synchronized
    fun setConnectionHeaders(connectionId: String, headers: Map<String, String>) {
        val info = connectionInfos[connectionId] ?: return
        info.headerMap.clear()
        info.headerMap.putAll(headers)
        notifyConnectionInfosChanged()
    }

    /**
     * 关闭当前项目所有连接。
     */
    @Synchronized
    fun closeAllConnections() {
        removeAllConnectionInfos().forEach { info ->
            info.client.stop()
            info.closeStateListener()
        }
    }

    /**
     * 使用指定连接发送 packet，避免多连接场景误用项目级当前连接。
     */
    fun send(connectionId: String, packet: Packet) {
        getConnectionInfo(connectionId)!!.client.send(packet)
    }

    /**
     * 移除指定连接运行态。
     */
    @Synchronized
    fun removeConnectionInfo(connectionId: String): ConnectionInfo? {
        val removed = connectionInfos.remove(connectionId) ?: return null
        notifyConnectionStructureChanged()
        return removed
    }

    /**
     * 清空连接运行态并返回旧连接，调用方负责关闭 client。
     */
    @Synchronized
    fun removeAllConnectionInfos(): List<ConnectionInfo> {
        val removed = connectionInfos.values.toList()
        connectionInfos.clear()
        notifyConnectionStructureChanged()
        return removed
    }

    fun getDefaultClassLoader(connectionId: String): AllClassLoaderRes.Item? {
        return getConnectionInfo(connectionId)?.defaultClassLoader
    }

    fun setDefaultClassLoader(connectionId: String, classLoader: AllClassLoaderRes.Item?) {
        getConnectionInfo(connectionId)?.defaultClassLoader = classLoader
    }

    /**
     * 获取连接或旧入口对应的 SQL 打印模式运行态。
     */
    fun getPrintSqlType(connectionId: String): PrintSqlType? {
        return getConnectionInfo(connectionId)?.printSqlType
    }

    /**
     * 写入连接或旧入口对应的 SQL 打印模式运行态，不同步全局设置。
     */
    fun setPrintSqlType(connectionId: String, printSqlType: PrintSqlType) {
        getConnectionInfo(connectionId)?.printSqlType = printSqlType
    }

    @Deprecated("刷新 UI 由绑定 connectionId 的控件自行触发，此方法仅保留旧入口编译过渡。")
    fun refreshCurrentConnectionControls() = Unit

    /**
     * 订阅连接列表变化，返回 Disposable 便于 UI 生命周期结束时移除监听。
     */
    fun addConnectionInfosListener(listener: () -> Unit): Disposable {
        connectionInfosListeners.add(listener)
        return Disposable {
            connectionInfosListeners.remove(listener)
        }
    }

    /**
     * 订阅连接结构变化。运行态心跳重连不触发，避免方法调用页重建 ClassLoader 选择。
     */
    fun addConnectionStructureListener(listener: () -> Unit): Disposable {
        connectionStructureListeners.add(listener)
        return Disposable {
            connectionStructureListeners.remove(listener)
        }
    }

    /**
     * 订阅指定连接的运行态变化。只在需要按 CONNECTED 等状态补刷局部控件时使用。
     */
    fun addConnectionRuntimeListener(listener: (String, ClientConnectState) -> Unit): Disposable {
        connectionRuntimeListeners.add(listener)
        return Disposable {
            connectionRuntimeListeners.remove(listener)
        }
    }

    /**
     * 订阅 IDEA Run 上下文变化。只给 Attach JVM 列表这类诊断视图使用。
     */
    fun addRunContextListener(listener: () -> Unit): Disposable {
        runContextListeners.add(listener)
        return Disposable {
            runContextListeners.remove(listener)
        }
    }

    /**
     * 通知连接运行态变化，供 client 状态事件驱动 UI 刷新。
     */
    fun notifyConnectionRuntimeChanged(connectionId: String, state: ClientConnectState) {
        notifyConnectionInfosChanged()
        connectionRuntimeListeners.forEach { listener ->
            listener(connectionId, state)
        }
    }

    fun getUrl(connectionId: String, uri: String): String {
        val info = requireNotNull(getConnectionInfo(connectionId)) {
            "Connection not found: $connectionId"
        }
        return buildHttpUrl(info.host, info.httpPort, uri)
    }

    fun getUrl(host: String?, httpPort: Int?, uri: String): String {
        return buildHttpUrl(host, httpPort, uri)
    }

    fun setShortenCommandLine(pid: String, mainName: String) {
        shortenCommandLineMap[pid] = mainName
    }

    fun getShortenCommandLine(pid: String, defaultValue: String): String {
        return shortenCommandLineMap[pid] ?: defaultValue
    }

    fun removeShortenCommandLine(pid: String) {
        shortenCommandLineMap.remove(pid)
    }

    fun refreshShortenCommandLine(pidSet: Set<String>) {
        shortenCommandLineMap.keys.retainAll(pidSet)
    }

    fun clearShortenCommandLine() {
        shortenCommandLineMap.clear()
    }

    /**
     * 尝试取得指定 PID 的 attach 执行权，同一时刻只允许一个调用成功。
     */
    fun tryStartLocalAttach(pid: String): Boolean {
        return attachingLocalPids.add(pid)
    }

    /**
     * 结束指定 PID 的 attach，允许失败后再次尝试。
     */
    fun finishLocalAttach(pid: String) {
        attachingLocalPids.remove(pid)
    }

    fun setRunContext(pid: String, context: RunContext) {
        runContextMap[pid] = context
        notifyRunContextChanged()
    }

    fun getRunContext(pid: String): RunContext? {
        return runContextMap[pid]
    }

    /**
     * 返回 IDEA 启动进程上下文快照，供 JVM 列表在 Attach API 失明时兜底展示。
     */
    fun getRunContexts(): Map<String, RunContext> {
        return runContextMap.toMap()
    }

    fun removeRunContext(pid: String) {
        if (runContextMap.remove(pid) != null) {
            notifyRunContextChanged()
        }
    }

    fun refreshRunContext(pidSet: Set<String>) {
        runContextMap.keys.retainAll(pidSet)
    }

    fun bindGroovyConsoleConnection(filePath: String, connectionId: String) {
        groovyConsoleConnectionIds[filePath] = connectionId
    }

    fun getGroovyConsoleConnectionId(filePath: String): String? {
        return groovyConsoleConnectionIds[filePath]
    }

    fun rebindGroovyConsoleConnections(oldConnectionId: String, newConnectionId: String) {
        if (oldConnectionId == newConnectionId) {
            return
        }
        groovyConsoleConnectionIds.replaceAll { _, currentConnectionId ->
            if (currentConnectionId == oldConnectionId) newConnectionId else currentConnectionId
        }
    }

    /**
     * 清理所有项目级运行态数据
     */
    fun clearAllRuntimeState() {
        closeAllConnections()
        traceMethods.clear()
        attachingLocalPids.clear()
        notifyConnectionStructureChanged()
    }

    override fun dispose() {
        closeAllConnections()
        attachingLocalPids.clear()
    }

    /**
     * 通知连接管理页读取最新连接列表。
     */
    private fun notifyConnectionInfosChanged() {
        connectionInfosListeners.forEach { listener ->
            listener()
        }
    }

    /**
     * 连接集合或目标信息发生变化时，通知所有连接 UI 和只关心结构的调用页。
     */
    private fun notifyConnectionStructureChanged() {
        notifyConnectionInfosChanged()
        connectionStructureListeners.forEach { listener ->
            listener()
        }
    }

    private fun notifyRunContextChanged() {
        runContextListeners.forEach { listener ->
            listener()
        }
    }

    private fun buildHttpUrl(host: String?, port: Int?, uri: String): String {
        return "http://${host ?: "127.0.0.1"}:$port$uri"
    }

    enum class ConnectionSource {
        LOCAL,
        REMOTE,
    }

    /**
     * IDEA 运行配置启动时可见的诊断上下文。
     */
    data class RunContext(
        val mainClassName: String?,
        val configurationName: String?,
        val configurationModuleName: String?,
        val mainClassModuleName: String?,
        val projectName: String?,
    )

    data class K8sConnectionMetadata(
        val context: String? = null,
        val namespace: String,
        val podName: String,
        val targetName: String,
        val container: String? = null,
        val remoteTcpPort: Int = 12345,
        val remoteHttpPort: Int = 22222,
    )

    /** WSL 进程身份独立于 Windows PID，重连和结束清理均按启动实例执行。 */
    data class WslConnectionMetadata(val distribution: String, val startupId: String, val agentInstanceId: String)

    /**
     * 当前 Project 内单个连接的运行态。
     */
    class ConnectionInfo(
        var connectionId: String,
        var applicationName: String,
        var pid: String?,
        var source: ConnectionSource,
        var host: String,
        var port: Int,
        var httpPort: Int?,
        var remark: String? = null,
        val headerMap: MutableMap<String, String> = linkedMapOf(),
        var client: DebugToolsTcpClient,
        var defaultClassLoader: AllClassLoaderRes.Item? = null,
        var printSqlType: PrintSqlType? = null,
        var k8sMetadata: K8sConnectionMetadata? = null,
    ) {
        var wslMetadata: WslConnectionMetadata? = null
        internal var stateListener: AutoCloseable? = null

        internal var channelActiveListener: AutoCloseable? = null

        internal fun closeStateListener() {
            stateListener?.close()
            stateListener = null
            channelActiveListener?.close()
            channelActiveListener = null
        }
    }

    companion object {

        fun getInstance(project: Project): ProjectState {
            return project.getService(ProjectState::class.java)
        }
    }

}
