package io.github.future0923.debug.tools.idea.mcp.tools.runandinvoke

import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm.AttachLocalMcpRequest
import io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm.AttachLocalMcpService
import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.*
import io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration.*
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.*
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** 完整编排只在后台运行，所有步骤固定同一连接，重载终态成功后才能调用。 */
internal object RunAndInvokeMcpService {
    fun run(project: Project, rawArguments: String): CompletableFuture<RunAndInvokeMcpResult> =
        CompletableFuture.supplyAsync({
            val request = RunAndInvokeOptions.parse(rawArguments)
            execute(request, ProjectBackend(project))
        }, AppExecutorUtil.getAppExecutorService())

    /** 可注入真实步骤的状态机，测试需验证实际执行顺序及失败短路。 */
    internal fun execute(request: RunAndInvokeOptions, backend: Backend): RunAndInvokeMcpResult {
        val steps = mutableListOf<RunStep>()
        var hotswap: CompileAndReloadModifiedFilesMcpResult? = null
        var invoked: DebugToolsMcpInvokeResult? = null
        var logs: Any? = null
        var sql: Any? = null
        var failure: DebugToolsMcpError? = null
        var phase = "status"
        try {
            val target = backend.select(request, steps)
            steps += RunStep("status", "SUCCESS", target)
            phase = "spring"
            if (request.springReadiness != "SKIP") {
                val ready = backend.ready(request)
                val nonSpring = request.springReadiness == "AUTO" && ready.state == "NO_SPRING_CONTEXT" &&
                    !request.invoke.className.substringAfterLast('.').matches(Regex(".*(Controller|Service|Repository|Component|Mapper)(Impl)?$"))
                if (!ready.ready && !nonSpring) throw WorkflowException(DebugToolsMcpError(
                    "SPRING_NOT_READY", ready.message ?: ready.state, retryable = ready.retryable,
                    nextAction = if (ready.retryable) "WAIT_FOR_SPRING" else "INSPECT_TARGET", details = ready,
                ))
                steps += RunStep("spring", if (nonSpring) "SKIPPED" else "SUCCESS", ready.state)
            } else steps += RunStep("spring", "SKIPPED", "Explicitly skipped")
            phase = "hotswap"
            hotswap = backend.reload(request)
            if (!hotswap.success || hotswap.status != "SUCCESS") throw WorkflowException(DebugToolsMcpError(
                hotswap.errorCode ?: "HOTSWAP_PENDING", hotswap.error ?: hotswap.message,
                retryable = hotswap.status in setOf("REQUESTED", "COMPILING", "RELOADING", "TIMEOUT"),
                nextAction = "GET_HOTSWAP_OPERATION", details = hotswap,
            ))
            steps += RunStep("hotswap", "SUCCESS", hotswap.message)
            phase = "invoke"
            val since = System.currentTimeMillis()
            invoked = backend.invoke(request.invoke.copy(connectionId = target))
            steps += RunStep("invoke", if (invoked.success) "SUCCESS" else "FAILED", invoked.throwable)
            if (!invoked.success) failure = DebugToolsMcpError("INVOCATION_FAILED", invoked.throwable ?: "Invocation failed")
            if (invoked.resultFetchStatus == "FAILED") {
                steps += RunStep("result", "FAILED", invoked.resultFetchError)
                if (failure == null) failure = DebugToolsMcpError("RESULT_FETCH_FAILED", invoked.resultFetchError ?: "Result fetch failed")
            }
            for ((kind, requested) in listOf("logs" to request.verifyLogs, "sql" to request.verifySql)) {
                if (!requested) continue
                try {
                    val data = backend.evidence(kind, since)
                    if (kind == "logs") logs = data else sql = data
                    steps += RunStep(kind, "SUCCESS", "Time-window evidence; concurrent traffic may be included")
                } catch (error: Exception) {
                    val code = if (kind == "logs") "LOGS_UNAVAILABLE" else "SQL_HISTORY_UNAVAILABLE"
                    steps += RunStep(kind, "FAILED", error.message, code)
                    if (failure == null) failure = DebugToolsMcpError(code, error.message ?: code)
                }
            }
        } catch (error: Exception) {
            failure = when (error) {
                is WorkflowException -> error.failure
                is McpToolException -> error.failure
                is AgentHttpException -> DebugToolsMcpError(error.code, error.message.orEmpty(), details = error.details)
                is IllegalArgumentException -> DebugToolsMcpError("INVALID_ARGUMENT", error.message.orEmpty())
                else -> DebugToolsMcpError("INTERNAL_ERROR", error.message.orEmpty())
            }
            steps += RunStep(phase, "FAILED", failure.message, failure.code)
        }
        return RunAndInvokeMcpResult(failure == null && invoked?.success == true, steps, invoked, hotswap, failure, logs, sql)
    }

    internal interface Backend {
        fun select(request: RunAndInvokeOptions, steps: MutableList<RunStep>): String
        fun ready(request: RunAndInvokeOptions): SpringReadiness.Result
        fun reload(request: RunAndInvokeOptions): CompileAndReloadModifiedFilesMcpResult
        fun invoke(request: DebugToolsMcpInvokeRequest): DebugToolsMcpInvokeResult
        fun evidence(kind: String, since: Long): Any?
    }

    /** 项目实现将选中的 ConnectionInfo 固定到流程结束，连接替换后明确失败。 */
    private class ProjectBackend(private val project: Project) : Backend {
        private val state = ProjectState.getInstance(project)
        private lateinit var selected: ProjectState.ConnectionInfo

        override fun select(request: RunAndInvokeOptions, steps: MutableList<RunStep>): String {
            val resolution = McpTargetResolver.connection(project, request.invoke.connectionId)
            selected = when (resolution) {
                is McpTargetResolver.TargetResolution.Value -> resolution.value
                is McpTargetResolver.TargetResolution.Error -> {
                    if (resolution.error.code != "NO_CONNECTION") throw WorkflowException(resolution.error)
                    when {
                        request.allowAttach -> {
                            val attach = AttachLocalMcpService.attach(project, AttachLocalMcpRequest(
                                pid = request.pid!!, waitForConnectionMillis = request.waitMillis,
                            ))
                            if (!attach.success || attach.connectionId == null) throw WorkflowException(DebugToolsMcpError("ATTACH_FAILED", attach.message))
                            val connection = requireConnection(attach.connectionId)
                            if (connection.pid != request.pid) throw WorkflowException(DebugToolsMcpError("TARGET_MISMATCH", "Attached PID does not match requested PID"))
                            steps += RunStep("attach", "SUCCESS", connection.connectionId)
                            connection
                        }
                        request.allowStart -> start(request, steps)
                        else -> throw WorkflowException(resolution.error)
                    }
                }
            }
            return selected.connectionId
        }

        private fun start(request: RunAndInvokeOptions, steps: MutableList<RunStep>): ProjectState.ConnectionInfo {
            val result = ExecuteDebugToolsRunConfigurationMcpService.execute(project,
                ExecuteDebugToolsRunConfigurationMcpRequest(request.runConfigurationName!!))
            if (!result.success) throw WorkflowException(DebugToolsMcpError("START_FAILED", result.message))
            steps += RunStep("start", "REQUESTED", result.configurationName)
            if (result.requiresManualAttach) throw WorkflowException(DebugToolsMcpError(
                "MANUAL_ATTACH_REQUIRED", "Started configuration requires explicit PID attachment", nextAction = "LIST_ATTACHABLE_JVMS"))
            val deadline = System.nanoTime() + request.waitMillis * 1_000_000
            do {
                val matching = state.getConnectionInfos().filter { info ->
                    info.client.isActive && info.pid?.let { state.getRunContext(it)?.configurationName } == result.configurationName
                }
                if (matching.size == 1) return matching.single()
                if (matching.size > 1) throw WorkflowException(DebugToolsMcpError("CONNECTION_AMBIGUOUS", "Multiple instances started with this configuration",
                    availableOptions = matching.map { DebugToolsMcpOption(it.connectionId, it.applicationName, "connection") }))
                checkLive()
                Thread.sleep(100)
            } while (System.nanoTime() < deadline)
            throw WorkflowException(DebugToolsMcpError("CONNECTION_TIMEOUT", "No connection for the requested run configuration became active", retryable = true))
        }

        override fun ready(request: RunAndInvokeOptions): SpringReadiness.Result = SpringReadiness.await(request.waitMillis,
            probe = { timeout -> AgentHttpClient.request(current(), "/spring/ready", timeoutMillis = timeout) },
            cancelled = { project.isDisposed || Thread.currentThread().isInterrupted })

        override fun reload(request: RunAndInvokeOptions): CompileAndReloadModifiedFilesMcpResult {
            val connection = current()
            val session = CompileAndReloadModifiedFilesMcpService.sessionForTarget(project, connection.pid, request.sessionName)
            return CompileAndReloadModifiedFilesMcpService.compileAndReload(project,
                CompileAndReloadModifiedFilesMcpRequest(sessionName = session, compileBeforeReload = request.compileBeforeReload,
                    waitMillis = request.waitMillis, operationId = request.operationId))
        }

        override fun invoke(request: DebugToolsMcpInvokeRequest): DebugToolsMcpInvokeResult {
            current()
            val result = DebugToolsMcpMethodInvokeService.getInstance(project).invokeJavaMethodAsync(InvocationTargetBinding.bind(project,request))
                .get(request.timeoutMillis.coerceAtLeast(1) + 1000, TimeUnit.MILLISECONDS)
            current()
            return DebugToolsMcpMethodInvokeService.enrichResult(project, request, result)
        }

        override fun evidence(kind: String, since: Long): Any? = AgentHttpClient.requireSuccess(AgentHttpClient.request(
            current(), if (kind == "logs") "/logs/recent" else "/sql/recent",
            mapOf("limit" to if (kind == "logs") 100 else 50, "since" to since),
        ))

        private fun requireConnection(id: String): ProjectState.ConnectionInfo = when (val result = McpTargetResolver.connection(project, id)) {
            is McpTargetResolver.TargetResolution.Value -> result.value
            is McpTargetResolver.TargetResolution.Error -> throw WorkflowException(result.error)
        }

        private fun current(): ProjectState.ConnectionInfo {
            checkLive()
            val current = requireConnection(selected.connectionId)
            if (current !== selected) throw WorkflowException(DebugToolsMcpError("TARGET_CHANGED", "Connection was replaced during this workflow"))
            return current
        }

        private fun checkLive() {
            if (project.isDisposed || Thread.currentThread().isInterrupted) throw WorkflowException(DebugToolsMcpError("CANCELLED", "Project closed or workflow interrupted"))
        }
    }
}

/** 先校验整个请求，再执行启动/附着等有副作用的步骤。 */
internal data class RunAndInvokeOptions(
    val invoke: DebugToolsMcpInvokeRequest,
    val sessionName: String? = null,
    val compileBeforeReload: Boolean? = null,
    val waitMillis: Long = 30_000,
    val operationId: String? = null,
    val springReadiness: String = "AUTO",
    val allowStart: Boolean = false,
    val runConfigurationName: String? = null,
    val allowAttach: Boolean = false,
    val pid: String? = null,
    val verifyLogs: Boolean = false,
    val verifySql: Boolean = false,
) {
    companion object {
        fun parse(raw: String): RunAndInvokeOptions {
            val values = DebugToolsJsonUtils.toBean(raw, Map::class.java)
            fun text(key: String) = values[key]?.toString()?.takeIf { it.isNotBlank() }
            fun flag(key: String): Boolean {
                require(values[key] == null || values[key] is Boolean) { "$key must be a boolean" }
                return values[key] == true
            }
            val request = RunAndInvokeOptions(DebugToolsMcpArgumentReader.invokeJavaMethodRequest(arrayOf(raw)),
                text("sessionName"), values["compileBeforeReload"]?.let { flag("compileBeforeReload") },
                (values["waitMillis"] as? Number)?.toLong()?.coerceIn(0, 120_000) ?: 30_000,
                text("operationId"), text("springReadiness") ?: "AUTO", flag("allowStart"), text("runConfigurationName"),
                flag("allowAttach"), text("pid"), flag("verifyLogs"), flag("verifySql"))
            require(!request.allowStart || request.runConfigurationName != null) { "allowStart requires runConfigurationName" }
            require(!request.allowAttach || request.pid != null) { "allowAttach requires pid" }
            require(request.springReadiness in setOf("AUTO", "REQUIRED", "SKIP")) { "Invalid springReadiness mode" }
            return request
        }
    }
}

internal class WorkflowException(val failure: DebugToolsMcpError) : RuntimeException(failure.message)
internal data class RunAndInvokeMcpResult(val success: Boolean, val steps: List<RunStep>, val invokeResult: DebugToolsMcpInvokeResult?, val hotswap: CompileAndReloadModifiedFilesMcpResult?, val error: DebugToolsMcpError?, val logs: Any? = null, val sql: Any? = null)
internal data class RunStep(val name: String, val status: String, val message: String?, val errorCode: String? = null)
