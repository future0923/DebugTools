package io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles

import com.intellij.debugger.DebuggerManagerEx
import com.intellij.debugger.settings.DebuggerSettings
import com.intellij.debugger.ui.HotSwapUI
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import io.github.future0923.debug.tools.idea.utils.DebugToolsHotSwapCompat
import io.github.future0923.debug.tools.idea.wsl.WslAutoAttachService
import com.intellij.execution.process.ProcessHandler

/**
 * 通过 IDEA Java Debugger 触发“Compile and Reload Modified Files”。
 */
object CompileAndReloadModifiedFilesMcpService {

    /** 操作只在所属项目可见。 */
    fun getOperation(project: Project, operationId: String?): CompileAndReloadModifiedFilesMcpResult? =
        HotSwapOperations.getInstance(project).get(operationId)?.result

    /** 编排按 JVM pid 绑定调试会话；无法证明匹配时要求明确会话，禁止取第一项。 */
    internal fun sessionForTarget(project: Project, pid: String?, requestedName: String?): String {
        val sessions = attachedSessionInfos(project)
        fun fail(code: String, message: String): Nothing = throw io.github.future0923.debug.tools.idea.mcp.core.McpToolException(
            io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpError(code, message,
                availableOptions = sessions.map { io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpOption(it.name, it.name, "debuggerSession") }))
        if (sessions.isEmpty()) fail("NO_DEBUGGER_SESSION", "No attached Java debugger session is available")
        fun processId(session: Any): String? {
            val process = invokeNoArg(session, "getProcess") ?: return null
            val handler = invokeNoArg(process, "getProcessHandler") ?: return null
            // WSL 的真实 PID 来自已校验的 agent 握手，不向 IJent 代理索取宿主 PID。
            if (handler is ProcessHandler) WslAutoAttachService.getInstance(project).processIdFor(handler)?.let { return it }
            val osProcess = invokeNoArg(handler, "getProcess") as? Process ?: return null
            return runCatching { osProcess.pid().toString() }.getOrNull()
        }
        if (!requestedName.isNullOrBlank()) {
            val session = sessions.filter { it.name == requestedName }.singleOrNull()
                ?: fail(if (sessions.none { it.name == requestedName }) "SESSION_NOT_FOUND" else "SESSION_AMBIGUOUS", "Select an exact unique attached debugger session")
            val actualPid = processId(session.session)
            if (pid != null && actualPid != null && actualPid != pid) fail("TARGET_MISMATCH", "Debugger session belongs to another JVM")
            return session.name
        }
        val matching = if (pid == null) emptyList() else sessions.filter { processId(it.session) == pid }
        return matching.singleOrNull()?.name
            ?: fail("SESSION_AMBIGUOUS", "Cannot associate debugger session with selected connection; pass sessionName")
    }

    /**
     * 按请求选择 Java debugger session，并交给 IDEA HotSwap UI 执行编译和热重载。
     */
    fun compileAndReload(
        project: Project,
        request: CompileAndReloadModifiedFilesMcpRequest,
    ): CompileAndReloadModifiedFilesMcpResult {
        val operations = HotSwapOperations.getInstance(project)
        if (!request.operationId.isNullOrBlank()) {
            return operations.get(request.operationId)?.let { operation ->
                check(request.sessionName == null || operation.result.sessionName == request.sessionName) { "TARGET_MISMATCH: Operation belongs to another session" }
                operation.await(request.waitMillis ?: 0)
            }
                ?: failureResult(request, false, "HotSwap operation not found in this project", emptyList(), "HOTSWAP_OPERATION_NOT_FOUND")
        }
        check(!ApplicationManager.getApplication().isDispatchThread) { "HotSwap waiting must run off EDT" }
        val sessions = attachedSessionInfos(project)
        if (sessions.isEmpty()) {
            return failureResult(
                request = request,
                compileBeforeReload = compileBeforeReload(request),
                message = "No attached Java debugger session is available for hotswap",
                availableSessionNames = emptyList(),
                errorCode = "NO_DEBUGGER_SESSION",
            )
        }
        val target = selectSession(sessions, request)
            ?: return failureResult(
                request = request,
                compileBeforeReload = compileBeforeReload(request),
                message = ambiguousSessionMessage(request, sessions),
                availableSessionNames = sessions.map { it.name },
                errorCode = if (request.sessionName.isNullOrBlank()) "SESSION_AMBIGUOUS" else "SESSION_NOT_FOUND",
            )
        val compileBeforeReload = compileBeforeReload(request)
        val (operation, created) = operations.begin(target.name, compileBeforeReload)
        if (created) {
            runCatching {
                runOnEdtAndWait {
                    val lifetime = DebugToolsHotSwapCompat.start(project, target.session, compileBeforeReload,
                        operation::update, { status, message -> operation.finish(status, message) })
                    operation.completion.whenComplete { _, _ -> Disposer.dispose(lifetime) }
                }
            }.onFailure { operation.finish("FAILED", it.cause?.message ?: it.message) }
        }
        return operation.await(request.waitMillis ?: 0)
    }

    private fun attachedSessionInfos(project: Project): List<SessionInfo> {
        return debuggerSessions(project)
            .mapNotNull { session ->
                if (!isAttached(session)) {
                    return@mapNotNull null
                }
                SessionInfo(
                    session = session,
                    name = sessionName(session) ?: session.toString(),
                )
            }
    }

    private fun debuggerSessions(project: Project): List<Any> {
        val debuggerManager = DebuggerManagerEx.getInstanceEx(project)
        val sessions = debuggerManager.javaClass.methods
            .firstOrNull { method -> method.name == "getSessions" && method.parameterCount == 0 }
            ?.invoke(debuggerManager) as? Iterable<*>
            ?: return emptyList()
        return sessions.filterNotNull()
    }

    private fun isAttached(session: Any): Boolean {
        return invokeNoArg(session, "isAttached") as? Boolean == true
    }

    private fun sessionName(session: Any): String? {
        return (invokeNoArg(session, "getSessionName") as? String)
            ?.takeIf { it.isNotBlank() }
    }

    private fun selectSession(
        sessions: List<SessionInfo>,
        request: CompileAndReloadModifiedFilesMcpRequest,
    ): SessionInfo? {
        val sessionName = request.sessionName
        if (!sessionName.isNullOrBlank()) {
            return sessions.filter { it.name == sessionName }.singleOrNull()
        }
        return sessions.singleOrNull()
    }

    private fun compileBeforeReload(request: CompileAndReloadModifiedFilesMcpRequest): Boolean {
        return request.compileBeforeReload ?: DebuggerSettings.getInstance().COMPILE_BEFORE_HOTSWAP
    }

    private fun ambiguousSessionMessage(
        request: CompileAndReloadModifiedFilesMcpRequest,
        sessions: List<SessionInfo>,
    ): String {
        return if (request.sessionName.isNullOrBlank()) {
            "Multiple attached Java debugger sessions are available; pass sessionName to choose one"
        } else {
            "Java debugger session not found: ${request.sessionName}. Available sessions: ${sessions.joinToString { it.name }}"
        }
    }

    private fun failureResult(
        request: CompileAndReloadModifiedFilesMcpRequest,
        compileBeforeReload: Boolean,
        message: String,
        availableSessionNames: List<String>,
        errorCode: String = "HOTSWAP_FAILED",
    ): CompileAndReloadModifiedFilesMcpResult {
        return CompileAndReloadModifiedFilesMcpResult(
            success = false,
            sessionName = request.sessionName,
            compileBeforeReload = compileBeforeReload,
            message = message,
            availableSessionNames = availableSessionNames,
            errorCode = errorCode,
        )
    }

    private fun runOnEdtAndWait(action: () -> Unit) {
        val application = ApplicationManager.getApplication()
        if (application.isDispatchThread) {
            action()
            return
        }
        application.invokeAndWait { action() }
    }

    private fun reloadChangedClasses(project: Project, session: Any, compileBeforeReload: Boolean) {
        val hotSwapUi = HotSwapUI.getInstance(project)
        invokeReloadChangedClasses(hotSwapUi, session, compileBeforeReload)
    }

    /**
     * 在反射边界查找并调用 HotSwap API，不能用 void 方法的 null 返回值判断 API 是否存在。
     */
    internal fun invokeReloadChangedClasses(hotSwapUi: Any, session: Any, compileBeforeReload: Boolean) {
        val reloadMethod = hotSwapUi.javaClass.methods
            .firstOrNull { method ->
                method.name == "reloadChangedClasses" &&
                    method.parameterCount == 2 &&
                    method.parameterTypes[0].isInstance(session) &&
                    method.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            ?: error("Java Debugger HotSwap reloadChangedClasses API is not available")
        reloadMethod.invoke(hotSwapUi, session, compileBeforeReload)
    }

    private fun invokeNoArg(target: Any, methodName: String): Any? {
        return runCatching {
            val method = target.javaClass.methods.firstOrNull { method ->
                method.name == methodName && method.parameterCount == 0
            } ?: return null
            method.invoke(target)
        }.getOrNull()
    }

    private data class SessionInfo(
        val session: Any,
        val name: String,
    )
}
