package io.github.future0923.debug.tools.idea.wsl

import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessOutputTypes
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.base.config.AgentArgs
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Future
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** 每个项目拥有自己的 WSL 启动会话；绑定进程、端口及临时文件的完整生命周期。 */
@Service(Service.Level.PROJECT)
class WslAutoAttachService(private val project: Project) : Disposable {
    private val sessions = ConcurrentHashMap<String, Session>()
    private val watchers = ConcurrentHashMap<ProcessHandler, ProcessListener>()
    private val disposed = AtomicBoolean()

    internal class Session(
        val target: DebugToolsWslTarget,
        val files: WslLaunchFiles,
        val autoConnect: Boolean,
    ) {
        val cancelled = AtomicBoolean()
        @Volatile var handler: ProcessHandler? = null
        @Volatile var ready: WslStartupProtocol.Ready? = null
        @Volatile var info: ProjectState.ConnectionInfo? = null
        var worker: Future<*>? = null
        var expiry: ScheduledFuture<*>? = null
    }

    /** 在后台启动准备阶段复制所有目标文件，失败时不向 VM 注入残缺参数。 */
    internal fun prepare(
        target: DebugToolsWslTarget,
        agentPath: String,
        args: AgentArgs,
        autoConnect: Boolean,
        files: WslLaunchFiles = WslLaunchFiles.create(target),
    ): Pair<Session, String> {
        try {
            check(!disposed.get())
            val targetAgent = files.copyAgent(Path.of(agentPath))
            args.ignoreSqlConfigPath = files.copyConfig(args.ignoreSqlConfigPath, "ignore-sql.conf")
            args.ignoreStaticFieldPath = files.copyConfig(args.ignoreStaticFieldPath, "ignore-static.conf")
            args.propertiesFilePath = files.copyConfig(args.propertiesFilePath, "agent.properties")
            // 服务在 Linux JVM 的 premain 内启动，不调用 Windows Attach API 或就绪文件。
            args.autoAttach = "false"
            args.server = autoConnect.toString()
            if (autoConnect) {
                args.tcpPort = "0"
                args.httpPort = "0"
            }
            val session = Session(target, files, autoConnect)
            check(!disposed.get())
            sessions[files.startupId] = session
            if (disposed.get()) {
                finish(session)
                error("Project is already disposed")
            }
            // 未关联到 handler 的失败准备随项目关闭清理，不能超时删除挂起 JVM 仍需加载的 jar。
            return session to targetAgent
        } catch (failure: Exception) {
            runCatching { files.cleanup() }
            throw failure
        }
    }

    /** 必须在 startNotify 前安装监听器，避免漏掉 premain 的快速握手输出。 */
    fun watchProcess(handler: ProcessHandler) {
        if (disposed.get() || sessions.isEmpty()) return
        synchronized(handler) {
            if (disposed.get() || handler.getUserData(WATCHED) != null) return
            val lines = WslStartupProtocol.Lines { line -> receiveLine(handler, line) }
            val listener = object : ProcessListener {
                override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                    if (outputType == ProcessOutputTypes.STDOUT) lines.accept(event.text)
                }
                override fun processTerminated(event: ProcessEvent) {
                    finishProcess(handler)
                    unwatch(handler)
                }
            }
            handler.putUserData(WATCHED, listener)
            watchers[handler] = listener
            handler.addProcessListener(listener)
            if (disposed.get()) { unwatch(handler); return }
        }
        // 不在 handler 锁内获取 session 锁，避免和输出回调形成锁顺序反转。
        val commandLine = (handler as? OSProcessHandler)?.commandLine.orEmpty()
        sessions.values.firstOrNull { commandLine.contains(it.files.startupId) }?.let { bind(handler, it) }
    }

    /** 协议解析只做轻量状态切换，HTTP 和文件处理均交给后台。 */
    internal fun receiveLine(handler: ProcessHandler, line: String) {
        val starting = line.indexOf(WslStartupProtocol.STARTING_PREFIX)
        if (starting >= 0) {
            val id = WslStartupProtocol.canonicalUuid(line.substring(starting + WslStartupProtocol.STARTING_PREFIX.length).trim())
            if (id != null) sessions[id]?.let { bind(handler, it) }
        }
        val ready = WslStartupProtocol.parseReady(line) ?: return
        val session = sessions[ready.startupId] ?: return
        if (!bind(handler, session)) return
        synchronized(session) {
            if (!session.autoConnect || session.ready != null || session.cancelled.get()) return
            session.ready = ready
            session.expiry?.cancel(false)
            session.worker = AppExecutorUtil.getAppExecutorService().submit { connect(session, ready) }
        }
    }

    /** 一个 handler 只绑定一个 UUID，同一 UUID 也不能被第二个运行实例接管。 */
    private fun bind(handler: ProcessHandler, session: Session): Boolean = synchronized(session) {
        if (session.cancelled.get() || handler.isProcessTerminated || disposed.get()) return false
        val firstBinding = session.handler == null
        synchronized(handler) {
            val bound = handler.getUserData(SESSION_ID)
            if (bound != null && bound != session.files.startupId) return false
            if (session.handler != null && session.handler !== handler) return false
            session.handler = handler
            handler.putUserData(SESSION_ID, session.files.startupId)
        }
        if (firstBinding && session.autoConnect && session.ready == null) {
            session.expiry = AppExecutorUtil.getAppScheduledExecutorService().schedule({
                if (!session.cancelled.get() && session.ready == null && !disposed.get() && !project.isDisposed) {
                    DebugToolsNotifierUtil.notifyError(project, DebugToolsBundle.message("error.wsl.connect.failed", session.target.distribution))
                }
            }, 120, TimeUnit.SECONDS)
        }
        true
    }

    /** 显式重连仍核对原 agent 身份，不会把旧卡片连接到端口复用后的其他 JVM。 */
    fun reconnect(startupId: String) {
        val session = sessions[startupId]
        if (session == null || session.cancelled.get() || session.ready == null) {
            DebugToolsNotifierUtil.notifyError(project, DebugToolsBundle.message("error.wsl.process.stopped"))
            return
        }
        synchronized(session) {
            if (session.worker?.isDone == false) return
            session.worker = AppExecutorUtil.getAppExecutorService().submit { connect(session, session.ready!!) }
        }
    }

    /** 调试器按关联的启动实例取得 Linux PID，不能再调用 IJent Process.pid。 */
    fun processIdFor(handler: ProcessHandler): String? {
        val id = handler.getUserData(SESSION_ID) ?: return null
        return sessions[id]?.ready?.pid
    }

    /** 即使进程刚结束也保留轻量 UUID 标记，避免进入 Windows 本地清理分支。 */
    fun manages(handler: ProcessHandler): Boolean = handler.getUserData(SESSION_ID) != null

    /** 先验证 HTTP 实例身份，再连接其 TCP 端口；localhost 冲突时回退到发行版 IP。 */
    private fun connect(session: Session, ready: WslStartupProtocol.Ready) {
        try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45)
            var addresses: List<String>? = null
            while (!session.cancelled.get() && !disposed.get() && System.nanoTime() < deadline) {
                // 不使用 sequence 协程构造器，避免生成旧 IDE Kotlin 运行时没有的辅助类引用。
                for (stage in 0..1) {
                    val hosts = if (stage == 0) listOf("127.0.0.1", "::1") else {
                        if (addresses == null) addresses = runCatching { session.target.ipv4Addresses() }.getOrDefault(emptyList())
                        addresses.orEmpty()
                    }
                    for (host in hosts) {
                        if (session.cancelled.get() || disposed.get()) return
                        if (matchesEndpoint(host, ready) && connectTcp(session, ready, host)) return
                    }
                }
                TimeUnit.MILLISECONDS.sleep(500)
            }
            if (!session.cancelled.get() && !disposed.get() && !project.isDisposed) {
                DebugToolsNotifierUtil.notifyError(project, DebugToolsBundle.message("error.wsl.connect.failed", session.target.distribution))
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (error: Exception) {
            LOG.debug("WSL automatic connection failed", error)
            if (!session.cancelled.get() && !disposed.get() && !project.isDisposed) {
                DebugToolsNotifierUtil.notifyError(project, DebugToolsBundle.message("error.wsl.connect.failed", session.target.distribution))
            }
        }
    }

    /** 不接受重定向、过大响应或只有相同 PID 的其他实例。 */
    internal fun matchesEndpoint(host: String, ready: WslStartupProtocol.Ready): Boolean = runCatching {
        val connection = URI("http", null, host, ready.httpPort, "/capabilities", null, null).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 1000
        connection.readTimeout = 1000
        connection.instanceFollowRedirects = false
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != 200) return false
            val bytes = connection.inputStream.use { it.readNBytes(65_537) }
            if (bytes.size > 65_536) return false
            val data = DebugToolsJsonUtils.toBean(String(bytes, Charsets.UTF_8), Map::class.java)
            data["agentInstanceId"] == ready.agentInstanceId && data["processId"]?.toString() == ready.pid &&
                    data["instrumentationAvailable"] == true
        } finally { connection.disconnect() }
    }.getOrDefault(false)

    /** 网络回调必须再次检查会话存活，停止后到达的连接成功事件不再写回卡片。 */
    private fun connectTcp(session: Session, ready: WslStartupProtocol.Ready, host: String): Boolean {
        if (project.isDisposed) return false
        val state = ProjectState.getInstance(project)
        val id = "wsl:${session.target.distribution}:${ready.startupId}"
        val info = state.createConnectionInfo(ready.applicationName, ready.pid, host, ready.tcpPort, ready.httpPort,
            id, ProjectState.ConnectionSource.REMOTE, DebugToolsBundle.message("connection.wsl.remark", session.target.distribution))
        info.wslMetadata = ProjectState.WslConnectionMetadata(session.target.distribution, ready.startupId, ready.agentInstanceId)
        synchronized(session) {
            if (session.cancelled.get() || disposed.get()) {
                info.client.stop(); info.closeStateListener(); return false
            }
            session.info?.let { old ->
                info.headerMap.putAll(old.headerMap)
                info.remark = old.remark
                old.client.stop(); old.closeStateListener()
            }
            session.info = info
        }
        val connected = CompletableFuture<Boolean>()
        var success = false
        try {
            info.client.connect({
                synchronized(session) {
                    if (session.cancelled.get() || disposed.get() || project.isDisposed || session.info !== info) {
                        info.client.stop(); info.closeStateListener(); connected.complete(false)
                    } else {
                        state.upsertConnectionInfo(info)
                        connected.complete(true)
                    }
                }
            }, { connected.complete(false) })
            success = try { connected.get(3, TimeUnit.SECONDS) } catch (_: java.util.concurrent.TimeoutException) { false }
            return success
        } finally {
            if (!success) synchronized(session) {
                if (session.info === info) session.info = null
                info.client.stop(); info.closeStateListener()
            }
        }
    }

    /** 清理按会话身份完成，Linux PID 不参与 Windows 本地连接的清理。 */
    fun finishProcess(handler: ProcessHandler) {
        val id = handler.getUserData(SESSION_ID) ?: return
        sessions[id]?.let { finish(it) }
    }

    /** 幂等取消任务并停止所属 client，文件删除放到后台避免阻塞 IDE 回调。 */
    private fun finish(session: Session) {
        synchronized(session) {
            if (!session.cancelled.compareAndSet(false, true)) return
            sessions.remove(session.files.startupId, session)
            session.expiry?.cancel(false)
            session.worker?.cancel(true)
            session.handler?.let { unwatch(it) }
            session.info?.let { info ->
                if (!project.isDisposed) {
                    val state = ProjectState.getInstance(project)
                    if (state.getConnectionInfo(info.connectionId) === info) state.stopConnection(info.connectionId)
                }
                info.client.stop(); info.closeStateListener()
            }
        }
        AppExecutorUtil.getAppExecutorService().execute { runCatching { session.files.cleanup() }.onFailure { LOG.debug(it) } }
    }

    override fun dispose() {
        if (disposed.compareAndSet(false, true)) {
            sessions.values.toList().forEach(::finish)
            watchers.keys.toList().forEach(::unwatch)
        }
    }

    /** 移除属于当前项目的监听器，项目关闭后运行中的 handler 不再持有服务。 */
    private fun unwatch(handler: ProcessHandler) {
        watchers.remove(handler)?.let { listener ->
            handler.removeProcessListener(listener)
            if (handler.getUserData(WATCHED) === listener) handler.putUserData(WATCHED, null)
        }
    }

    companion object {
        private val LOG = Logger.getInstance(WslAutoAttachService::class.java)
        private val WATCHED = Key<ProcessListener>("DebugTools.wsl.processListener")
        private val SESSION_ID = Key<String>("DebugTools.wsl.startupId")
        /** 使用项目服务承载运行会话，不建立全局 Project 映射。 */
        fun getInstance(project: Project): WslAutoAttachService = project.getService(WslAutoAttachService::class.java)
    }
}
