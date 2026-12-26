package io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.base.utils.DebugToolsDigestUtil
import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.common.enums.ResultClassType
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.common.protocal.packet.request.RunTargetMethodRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import io.github.future0923.debug.tools.base.hutool.http.HttpUtil
import io.github.future0923.debug.tools.common.enums.PrintResultType
import io.github.future0923.debug.tools.idea.mcp.core.MethodAroundScriptService
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import io.github.future0923.debug.tools.common.protocal.packet.request.RecoverRunTargetMethodResponseRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.request.CancelRunTargetMethodStreamRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpError
import io.github.future0923.debug.tools.idea.mcp.core.McpToolException

/**
 * 为 MCP Tool 提供非 UI 的 Java 方法调用链路。
 */
@Service(Service.Level.PROJECT)
class DebugToolsMcpMethodInvokeService(
    /**
     * 当前 MCP 调用归属的 IDE Project，用于读取连接状态和跟随项目生命周期释放。
     */
    private val project: Project,
) : Disposable {

    /**
     * 等待目标 JVM socket 响应的 MCP 调用表，key 是 `RunDTO.identity`。
     */
    private val pendingResponses = ConcurrentHashMap<String, CompletableFuture<DebugToolsMcpInvokeResult>>()

    /** 超时后仍保留完成响应句柄，晚到响应不应落入 UI 或导致再次执行业务。 */
    private val invocations = ConcurrentHashMap<String, InvocationRecord>()

    private class InvocationRecord(val connectionId: String, val pid: String?, val host: String, val port: Int, val agentInstanceId: String?) {
        val createdAt = System.currentTimeMillis()
        val response = CompletableFuture<DebugToolsMcpInvokeResult>()
        val stream = McpStreamBuffer()
        var streamDeadline: java.util.concurrent.ScheduledFuture<*>? = null
    }

    /**
     * 发起一次 MCP Java 方法调用，并返回异步执行结果。
     *
     * 方法会先解析 DebugTools 连接和 classLoader，再把 MCP 请求转换成现有
     * socket 协议使用的 `RunDTO`。请求发送成功后用 `identity` 放入等待表，
     * 等 `RunTargetMethodResponseHandler` 收到目标 JVM 响应后再完成 future。
     * 如果连接、参数构造、发送或等待超时失败，会返回失败结果而不是抛给 MCP Server。
     */
    fun invokeJavaMethodAsync(request: DebugToolsMcpInvokeRequest): CompletableFuture<DebugToolsMcpInvokeResult> {
        val resolved = resolveRequest(request)
        if (!resolved.success) {
            return CompletableFuture.completedFuture(resolved.toResult())
        }

        val connectionInfo = resolved.connectionInfo!!
        val runDTO = try {
            val script = MethodAroundScriptService.resolveContent(project, request.methodAroundName).getOrThrow()
            buildRunDTO(request, connectionInfo, resolved.classLoader!!, script)
        } catch (ex: Exception) {
            val message = if (!request.methodAroundName.isNullOrBlank()) {
                "SCRIPT_NOT_FOUND: ${ex.message.orEmpty()}"
            } else {
                "Failed to build invoke_java_method request: ${ex.message.orEmpty()}"
            }
            return CompletableFuture.completedFuture(
                DebugToolsMcpInvokeResult.failure(
                    className = request.className,
                    methodName = request.methodName,
                    parameterTypes = request.parameterTypes,
                    throwable = message,
                )
            )
        }
        val identity = runDTO.identity ?: return CompletableFuture.completedFuture(
            DebugToolsMcpInvokeResult.failure(
                className = request.className,
                methodName = request.methodName,
                parameterTypes = request.parameterTypes,
                throwable = "Failed to create request identity",
            )
        )

        val future = CompletableFuture<DebugToolsMcpInvokeResult>()
        synchronized(invocations) {
            val cutoff = System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(30)
            invocations.entries.removeIf { it.value.createdAt < cutoff && !pendingResponses.containsKey(it.key) }
            if (invocations.size >= 256) {
                val oldest = invocations.entries.filter { it.value.response.isDone }.minByOrNull { it.value.createdAt }
                if (oldest != null) invocations.remove(oldest.key)
                else return CompletableFuture.completedFuture(DebugToolsMcpInvokeResult.failure(request.className,
                    request.methodName, request.parameterTypes, "Too many pending invocations; inspect existing invocation IDs"))
            }
            invocations[identity] = InvocationRecord(connectionInfo.connectionId, connectionInfo.pid, connectionInfo.host, connectionInfo.port, request.agentInstanceId)
        }
        pendingResponses[identity] = future
        val timeoutMillis = request.timeoutMillis.coerceAtLeast(1)
        val timeoutTask = AppExecutorUtil.getAppScheduledExecutorService().schedule(
            {
                if (pendingResponses.remove(identity, future)) {
                    future.complete(
                        DebugToolsMcpInvokeResult.failure(
                            className = request.className,
                            methodName = request.methodName,
                            parameterTypes = request.parameterTypes,
                            throwable = "invoke_java_method timeout after ${timeoutMillis}ms; use get_invocation_result without invoking again",
                        ).copy(invocationId = identity, connectionId = connectionInfo.connectionId, agentInstanceId = request.agentInstanceId, targetBinding = if (request.agentInstanceId == null) "LEGACY_ENDPOINT_ONLY" else "AGENT_INSTANCE", status = "WAIT_TIMEOUT")
                    )
                }
            },
            timeoutMillis,
            TimeUnit.MILLISECONDS,
        )

        future.whenComplete { _, _ -> timeoutTask.cancel(false) }
        try {
            connectionInfo.client.send(RunTargetMethodRequestPacket(runDTO))
        } catch (ex: Exception) {
            pendingResponses.remove(identity)
            invocations.remove(identity)
            future.complete(
                DebugToolsMcpInvokeResult.failure(
                    className = request.className,
                    methodName = request.methodName,
                    parameterTypes = request.parameterTypes,
                    throwable = "Failed to send invoke_java_method request: ${ex.message.orEmpty()}",
                )
            )
        }
        return future
    }

    /**
     * 尝试消费目标 JVM 返回的方法调用响应。
     *
     * socket handler 收到 `RunTargetMethodResponsePacket` 后会先调用这里。
     * 如果 packet identity 命中 MCP 等待表，则完成对应 future 并返回 true，
     * 表示响应已经由 MCP 调用链消费；否则返回 false，让原有 UI 结果面板继续处理。
     */
    fun handleResponse(packet: RunTargetMethodResponsePacket): Boolean {
        val identity = packet.identity?.takeIf { it.isNotBlank() } ?: return false
        val record = invocations[identity] ?: return false
        val result = packet.toMcpResult().copy(invocationId = identity, connectionId = record.connectionId, agentInstanceId = record.agentInstanceId, targetBinding = if (record.agentInstanceId == null) "LEGACY_ENDPOINT_ONLY" else "AGENT_INSTANCE", status = "COMPLETED")
        record.response.complete(result)
        pendingResponses.remove(identity)?.complete(result)
        return true
    }

    /** 流式事件独立收集；首个事件即交还调用句柄，后续通过游标读取。 */
    fun handleStream(packet: RunTargetMethodStreamResponsePacket): Boolean {
        val identity = packet.identity ?: return false
        val record = invocations[identity] ?: return false
        synchronized(record) {
            val first = !record.stream.started()
            record.stream.append(packet)
            if (first && !record.stream.terminal()) {
                // 即使客户端不再轮询，也在五分钟后请求取消，防止无限订阅。
                record.streamDeadline = AppExecutorUtil.getAppScheduledExecutorService().schedule({
                    runCatching { cancelStream(identity, record.connectionId) }
                }, 5, TimeUnit.MINUTES)
            }
            if (record.stream.terminal()) record.streamDeadline?.cancel(false)
            pendingResponses.remove(identity)?.complete(
                DebugToolsMcpInvokeResult.failure(packet.className, packet.methodName, packet.methodParameterTypes ?: emptyList(), "")
                    .copy(success = packet.eventType?.name != "ERROR", throwable = packet.throwable,
                        invocationId = identity, connectionId = record.connectionId, agentInstanceId = record.agentInstanceId, targetBinding = if (record.agentInstanceId == null) "LEGACY_ENDPOINT_ONLY" else "AGENT_INSTANCE", status = "STREAM_AVAILABLE")
            )
        }
        return true
    }

    /** 读取本项目已收集事件，不触发业务方法或流订阅。 */
    internal fun readStream(identity: String, connectionId: String?, after: Long, limit: Int): Map<String, Any?> {
        val record = invocation(identity, connectionId)
        return record.stream.snapshot(after, limit) + mapOf("invocationId" to identity, "connectionId" to record.connectionId,
            "maxDurationMillis" to 300_000, "maxEvents" to 256)
    }

    /** 取消只发送订阅取消包；收到 CANCELLED 事件前不能宣称取消已经完成。 */
    internal fun cancelStream(identity: String, connectionId: String?): Map<String, Any?> {
        val record = invocation(identity, connectionId)
        if (!record.stream.started()) throw McpToolException(DebugToolsMcpError("STREAM_NOT_STARTED", "No stream event has been received for this invocation"))
        if (!record.stream.terminal()) activeTarget(record).client.send(CancelRunTargetMethodStreamRequestPacket(identity))
        return mapOf("invocationId" to identity, "cancelRequested" to !record.stream.terminal(), "stream" to record.stream.snapshot(0, 1))
    }

    /** 保留句柄限制在当前项目和原连接内，过期读取不能延长生命周期。 */
    private fun invocation(identity: String, connectionId: String?): InvocationRecord {
        val record = invocations[identity] ?: throw McpToolException(DebugToolsMcpError("INVOCATION_NOT_FOUND", "Invocation is unknown or expired in this project"))
        if (System.currentTimeMillis() - record.createdAt > TimeUnit.MINUTES.toMillis(30) && !pendingResponses.containsKey(identity)) {
            invocations.remove(identity, record)
            record.streamDeadline?.cancel(false)
            throw McpToolException(DebugToolsMcpError("INVOCATION_EXPIRED", "Invocation handle expired after 30 minutes"))
        }
        if (connectionId != null && connectionId != record.connectionId) throw McpToolException(DebugToolsMcpError("TARGET_MISMATCH", "Invocation belongs to another connection"))
        return record
    }

    private fun activeTarget(record: InvocationRecord, verifyRemote: Boolean = true): ProjectState.ConnectionInfo {
        val connection = ProjectState.getInstance(project).getConnectionInfo(record.connectionId)
            ?: throw McpToolException(DebugToolsMcpError("CONNECTION_NOT_FOUND", "Reconnect the original invocation target"))
        if (connection.pid != record.pid || connection.host != record.host || connection.port != record.port) {
            throw McpToolException(DebugToolsMcpError("TARGET_CHANGED", "Invocation target changed; request cannot be sent to a different JVM"))
        }
        if (!connection.client.isActive) throw McpToolException(DebugToolsMcpError("CONNECTION_INACTIVE", "Reconnect the invocation target", retryable = true))
        if (verifyRemote && record.agentInstanceId != null) {
            val response = io.github.future0923.debug.tools.idea.mcp.core.AgentHttpClient.request(connection, "/capabilities", emptyMap<String,Any>())
            io.github.future0923.debug.tools.idea.mcp.core.AgentHttpClient.requireSuccess(response)
            if (response.objectBody()["agentInstanceId"] != record.agentInstanceId) throw McpToolException(DebugToolsMcpError("TARGET_INSTANCE_CHANGED", "Original JVM instance was replaced; old invocation cannot be recovered from this target"))
        }
        return connection
    }

    /**
     * 项目释放时结束所有未完成的 MCP 等待。
     *
     * MCP 调用不能持有已释放 Project 的 pending future。这里统一返回失败结果，
     * 让调用方收到明确错误，而不是一直等到 timeout。
     */
    override fun dispose() {
        pendingResponses.values.forEach { future ->
            future.complete(
                DebugToolsMcpInvokeResult.failure(
                    className = null,
                    methodName = null,
                    parameterTypes = emptyList(),
                    throwable = "Project disposed before invoke_java_method completed",
                )
            )
        }
        pendingResponses.clear()
        invocations.forEach { (identity, record) ->
            record.streamDeadline?.cancel(false)
            if (record.stream.started() && !record.stream.terminal()) runCatching {
                activeTarget(record, verifyRemote = false).client.send(CancelRunTargetMethodStreamRequestPacket(identity))
            }
            record.response.cancel(false)
        }
        invocations.clear()
    }

    /** 查询本项目调用结果；只有缺少响应时发送补领包，不重发执行请求。 */
    internal fun recoverInvocation(identity: String, connectionId: String?, waitMillis: Long): Map<String, Any?> {
        val record = invocation(identity, connectionId)
        if (record.stream.started()) return readStream(identity, connectionId, 0, 100)
        if (!record.response.isDone) {
            val connection = activeTarget(record)
            connection.client.send(RecoverRunTargetMethodResponseRequestPacket(identity))
            if (waitMillis > 0) try {
                record.response.get(waitMillis.coerceAtMost(30_000), TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) { /* 服务器可能还在执行或已无缓存，不能据此宣布失败。 */ }
        }
        return mapOf("invocationId" to identity, "connectionId" to record.connectionId, "createdAt" to record.createdAt, "agentInstanceId" to record.agentInstanceId,
            "state" to if (record.response.isDone) "COMPLETED" else "UNKNOWN_OR_PENDING",
            "result" to record.response.getNow(null))
    }

    /**
     * 解析 MCP 请求需要使用的 DebugTools 连接和 classLoader。
     *
     * 未指定 connectionId 时只允许存在一个活跃连接；多个活跃连接必须让 MCP client
     * 显式传入 connectionId，避免把方法调用发到错误 JVM。classLoader 也必须能解析，
     * 否则目标 JVM 侧无法定位用户期望的方法环境。
     */
    private fun resolveRequest(request: DebugToolsMcpInvokeRequest): ResolvedRequest {
        val projectState = ProjectState.getInstance(project)
        val connectionInfo = if (request.connectionId.isNullOrBlank()) {
            val activeConnections = projectState.getConnectionInfos().filter { it.client.isActive }
            when (activeConnections.size) {
                0 -> return ResolvedRequest.failure("No active DebugTools connection found")
                1 -> activeConnections.single()
                else -> return ResolvedRequest.failure(
                    "Multiple active DebugTools connections found; pass connectionId explicitly: " +
                        activeConnections.joinToString { it.connectionId }
                )
            }
        } else {
            projectState.getConnectionInfo(request.connectionId)
                ?: return ResolvedRequest.failure("DebugTools connectionId not found: ${request.connectionId}")
        }

        if (!connectionInfo.client.isActive) {
            return ResolvedRequest.failure("DebugTools connection is not active: ${connectionInfo.connectionId}")
        }

        val classLoader = resolveClassLoader(connectionInfo, request.classLoaderIdentity)
            ?: return ResolvedRequest.failure("Default classLoader is not selected for connection: ${connectionInfo.connectionId}")

        return ResolvedRequest.success(connectionInfo, classLoader)
    }

    /**
     * 根据 MCP 入参选择目标 classLoader。
     *
     * 未传 `classLoaderIdentity` 时使用连接当前选中的默认 classLoader。
     * 传入 identity 时，如果不是默认 classLoader，也构造一个轻量 item 交给
     * DebugTools agent，由目标端按 identity 定位。
     */
    private fun resolveClassLoader(
        connectionInfo: ProjectState.ConnectionInfo,
        classLoaderIdentity: String?,
    ): AllClassLoaderRes.Item? {
        val defaultClassLoader = connectionInfo.defaultClassLoader
        if (classLoaderIdentity.isNullOrBlank()) {
            return defaultClassLoader
        }
        if (defaultClassLoader?.identity == classLoaderIdentity) {
            return defaultClassLoader
        }
        return AllClassLoaderRes.Item(defaultClassLoader?.name.orEmpty(), classLoaderIdentity)
    }

    /**
     * 把 MCP 请求转换成 DebugTools 既有 socket 协议的 `RunDTO`。
     *
     * `identity` 使用连接、目标方法和随机 UUID 生成，用于把后续 socket 响应
     * 精确匹配回本次 MCP 调用。`argsJson` 复用 DebugTools 原有参数 JSON 格式，
     * 避免为 MCP 另建一套调用协议。
     */
    private fun buildRunDTO(
        request: DebugToolsMcpInvokeRequest,
        connectionInfo: ProjectState.ConnectionInfo,
        classLoader: AllClassLoaderRes.Item,
        methodAroundScript: MethodAroundScriptService.ScriptContent?,
    ): RunDTO {
        return RunDTO().apply {
            identity = DebugToolsDigestUtil.md5(
                "${connectionInfo.connectionId}:${request.className}:${request.methodName}:${UUID.randomUUID()}"
            )
            expectedAgentInstanceId = request.agentInstanceId
            headers = mergeHeaders(
                requestHeaderMap = request.headers,
                connectionHeaderMap = connectionInfo.headerMap,
                globalHeaderMap = DebugToolsGlobalSettingState.getInstance().globalHeader,
            )
            this.classLoader = classLoader
            targetClassName = request.className
            targetMethodName = request.methodName
            targetMethodParameterTypes = request.parameterTypes
            targetMethodContent = DebugToolsJsonUtils.toRunContentDTOMap(request.argsJson.ifBlank { "{}" })
            xxlJobParam = request.xxlJobParam
            traceMethodDTO = request.traceMethodDTO
            methodAroundContent = request.methodAroundContent ?: methodAroundScript?.content
            methodAroundContentIdentity = request.methodAroundContentIdentity
                ?: request.methodAroundContent?.takeIf { it.isNotBlank() }?.let(DebugToolsDigestUtil::md5)
                ?: methodAroundScript?.identity
        }
    }

    /**
     * 合并 MCP 本次调用、当前连接和全局配置中的 header。
     *
     * 这里保持和普通 UI 调用一致的优先级：MCP 本次请求显式传入的 header 最高，
     * 其次是连接上配置的 header，最后才使用全局 header。使用 `LinkedHashMap`
     * 保留稳定顺序，便于测试和排查最终发给目标 JVM 的内容。
     */
    private fun mergeHeaders(
        requestHeaderMap: Map<String, String>,
        connectionHeaderMap: Map<String, String>,
        globalHeaderMap: Map<String, String>,
    ): Map<String, String> {
        return LinkedHashMap<String, String>(
            requestHeaderMap.size + connectionHeaderMap.size + globalHeaderMap.size
        ).apply {
            putAll(requestHeaderMap)
            connectionHeaderMap.forEach { (key, value) ->
                putIfAbsent(key, value)
            }
            globalHeaderMap.forEach { (key, value) ->
                putIfAbsent(key, value)
            }
        }
    }

    /**
     * MCP 请求解析后的内部结果。
     *
     * 成功时携带已经选定的 DebugTools 连接和 classLoader；失败时只携带错误文本。
     * 这个类型限制在 service 内部，避免把连接选择细节暴露给 MCP DTO。
     */
    private data class ResolvedRequest(
        /**
         * 请求是否成功解析到连接和 classLoader。
         */
        val success: Boolean,

        /**
         * 成功解析时选定的 DebugTools 连接信息。
         */
        val connectionInfo: ProjectState.ConnectionInfo?,

        /**
         * 成功解析时选定的目标 classLoader。
         */
        val classLoader: AllClassLoaderRes.Item?,

        /**
         * 解析失败时返回给 MCP client 的错误文本。
         */
        val throwable: String?,
    ) {
        /**
         * 把解析失败结果转换成 MCP 调用失败响应。
         *
         * 解析阶段还没有可靠的目标方法上下文，所以 class/method 信息留空，
         * 只返回明确的 throwable 文本给 MCP client。
         */
        fun toResult(): DebugToolsMcpInvokeResult {
            return DebugToolsMcpInvokeResult.failure(
                className = null,
                methodName = null,
                parameterTypes = emptyList(),
                throwable = throwable.orEmpty(),
            )
        }

        /**
         * `ResolvedRequest` 的工厂集合。
         *
         * 用命名工厂区分成功和失败路径，避免调用处直接构造带多个 null 的结果。
         */
        companion object {
            /**
             * 构造连接和 classLoader 均解析成功的结果。
             */
            fun success(
                connectionInfo: ProjectState.ConnectionInfo,
                classLoader: AllClassLoaderRes.Item,
            ): ResolvedRequest = ResolvedRequest(true, connectionInfo, classLoader, null)

            /**
             * 构造请求解析失败结果。
             */
            fun failure(throwable: String): ResolvedRequest = ResolvedRequest(false, null, null, throwable)
        }
    }

    /**
     * service 访问入口。
     *
     * 统一通过这里获取 project service，调用方不需要关心 IntelliJ 平台不同版本
     * 的 service API 差异。
     */
    companion object {
        /**
         * 获取 project-level MCP 调用服务。
         *
         * 通过 `DebugToolsPlatformCompat.service` 访问，避免直接使用新平台
         * Kotlin service 扩展导致旧 IDE verifier 兼容风险。
         */
        @JvmStatic
        fun getInstance(project: Project): DebugToolsMcpMethodInvokeService =
            DebugToolsPlatformCompat.service(project, DebugToolsMcpMethodInvokeService::class.java)

        @JvmStatic
        fun enrichResult(project: Project, request: DebugToolsMcpInvokeRequest, result: DebugToolsMcpInvokeResult): DebugToolsMcpInvokeResult {
            if (!result.success || request.resultView == "TO_STRING" || request.resultView == "NONE" || result.offsetPath.isNullOrBlank()) {
                return result.copy(resultFetchStatus = if (request.resultView == "NONE") "SKIPPED" else "NOT_REQUESTED")
            }
            return runCatching {
                val type = if (request.resultView == "DEBUG") PrintResultType.DEBUG.type else PrintResultType.JSON.type
                val state = ProjectState.getInstance(project)
                val connection = (request.connectionId ?: result.connectionId)?.let(state::getConnectionInfo)
                    ?: throw IllegalStateException("Connection is no longer available for result fetch")
                val body = HttpUtil.post(
                    state.getUrl(connection.connectionId, "/result/type"),
                    DebugToolsJsonUtils.toJsonStr(mapOf("offsetPath" to result.offsetPath, "printResultType" to type)),
                    5000,
                )
                result.copy(resultJson = body, resultFetchStatus = "SUCCESS")
            }.getOrElse { error -> result.copy(resultFetchStatus = "FAILED", resultFetchError = error.message) }
        }
    }
}

/**
 * MCP `invoke_java_method` 的入参模型。
 *
 * 字段与 `InvokeJavaMethodSchema.INPUT_SCHEMA_JSON` 保持对应。它表示 MCP client
 * 想调用哪个连接、哪个 classLoader、哪个目标类方法，以及传给现有 DebugTools
 * 参数解析逻辑的 JSON 内容。
 */
data class DebugToolsMcpInvokeRequest(
    /**
     * 目标 DebugTools 连接 ID；为空时要求项目中只有一个活跃连接。
     */
    val connectionId: String?,

    /**
     * 目标 JVM 中要调用的类全限定名。
     */
    val className: String,

    /**
     * 目标方法名。
     */
    val methodName: String,

    /**
     * 目标方法参数类型全限定名列表，按方法声明顺序排列。
     */
    val parameterTypes: List<String>,

    /**
     * DebugTools 既有参数 JSON，后续会转换为 `Map<String, RunContentDTO>`。
     */
    val argsJson: String,

    /**
     * 本次 MCP 调用显式传入的 header，优先级高于连接 header 和全局 header。
     */
    val headers: Map<String, String> = emptyMap(),

    /**
     * XXL-JOB 执行参数，会透传到目标 JVM 的 `RunDTO.xxlJobParam`。
     */
    val xxlJobParam: String? = null,

    /**
     * 方法 trace 配置，会透传到目标 JVM 控制 trace 开关、深度和包过滤规则。
     */
    val traceMethodDTO: TraceMethodDTO? = null,

    /**
     * Method Around Java 源码内容，用于在目标方法前后执行自定义 around 逻辑。
     */
    val methodAroundContent: String? = null,

    /** Name of a saved Method Around script in the current IDEA project. */
    val methodAroundName: String? = null,

    /**
     * Method Around 内容唯一标识；为空但传入内容时会自动使用内容 md5 生成。
     */
    val methodAroundContentIdentity: String? = null,

    /**
     * 可选目标 classLoader identity；为空时使用连接当前选中的默认 classLoader。
     */
    val classLoaderIdentity: String?,

    /**
     * 等待目标 JVM 响应的超时时间，单位毫秒。
     */
    val timeoutMillis: Long,

    val resultView: String = "TO_STRING",
    val agentInstanceId: String? = null,
)

/**
 * MCP `invoke_java_method` 的返回模型。
 *
 * 成功结果来自目标 JVM 的 `RunTargetMethodResponsePacket`；失败结果由本插件在
 * 参数校验、连接解析、发送失败、超时或项目释放时构造。字段设计尽量保留
 * DebugTools 原有 UI 结果中的上下文，方便 MCP client 展示或继续处理。
 */
data class DebugToolsMcpInvokeResult(
    /**
     * 调用是否成功；目标方法抛异常或本地校验失败都为 false。
     */
    val success: Boolean,

    /**
     * 目标应用名称，来自 DebugTools agent 响应。
     */
    val applicationName: String?,

    /**
     * 实际响应中的目标类名。
     */
    val className: String?,

    /**
     * 实际响应中的目标方法名。
     */
    val methodName: String?,

    /**
     * 实际响应中的方法参数类型列表。
     */
    val parameterTypes: List<String>,

    /**
     * 结果类型，例如普通对象、void 或其他 DebugTools 定义的结果分类。
     */
    val resultClassType: String?,

    /**
     * 目标方法返回值的可展示文本。
     */
    val result: String?,

    /**
     * 本地失败原因或目标 JVM 异常文本。
     */
    val throwable: String?,

    /**
     * 普通结果在 DebugTools 结果树中的偏移路径。
     */
    val offsetPath: String?,

    /**
     * trace 结果在 DebugTools 结果树中的偏移路径。
     */
    val traceOffsetPath: String?,

    /**
     * 目标方法执行耗时，单位毫秒。
     */
    val durationMillis: Long?,

    val resultJson: String? = null,
    val resultFetchStatus: String = "NOT_REQUESTED",
    val resultFetchError: String? = null,
    val invocationId: String? = null,
    val connectionId: String? = null,
    val status: String = if (success) "COMPLETED" else "FAILED",
    val agentInstanceId: String? = null,
    val targetBinding: String = if (agentInstanceId == null) "LEGACY_ENDPOINT_ONLY" else "AGENT_INSTANCE",
) {
    /**
     * `DebugToolsMcpInvokeResult` 的工厂集合。
     *
     * 当前只集中创建失败结果，成功结果由 socket 响应转换函数保留原始上下文。
     */
    companion object {
        /**
         * 创建 MCP 调用失败结果。
         *
         * 用于参数校验、连接解析、发送失败、超时和项目释放等无法获得正常
         * `RunTargetMethodResponsePacket` 的场景。
         */
        fun failure(
            className: String?,
            methodName: String?,
            parameterTypes: List<String>,
            throwable: String,
        ): DebugToolsMcpInvokeResult {
            return DebugToolsMcpInvokeResult(
                success = false,
                applicationName = null,
                className = className,
                methodName = methodName,
                parameterTypes = parameterTypes,
                resultClassType = null,
                result = null,
                throwable = throwable,
                offsetPath = null,
                traceOffsetPath = null,
                durationMillis = null,
            )
        }
    }
}

/**
 * 把 DebugTools socket 响应转换成 MCP 返回结构。
 *
 * 这里保留原响应中的结果、异常、偏移路径和耗时信息，让 MCP client 可以拿到
 * 与 IDE UI 接近的执行上下文。
 */
private fun RunTargetMethodResponsePacket.toMcpResult(): DebugToolsMcpInvokeResult {
    return DebugToolsMcpInvokeResult(
        success = throwable.isNullOrBlank(),
        applicationName = applicationName,
        className = className,
        methodName = methodName,
        parameterTypes = methodParameterTypes.orEmpty(),
        resultClassType = (resultClassType ?: ResultClassType.OBJECT).name,
        result = printResult,
        throwable = throwable,
        offsetPath = offsetPath,
        traceOffsetPath = traceOffsetPath,
        durationMillis = duration,
    )
}
