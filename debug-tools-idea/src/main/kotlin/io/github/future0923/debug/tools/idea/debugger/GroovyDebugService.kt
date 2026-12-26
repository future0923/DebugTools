package io.github.future0923.debug.tools.idea.debugger

import com.intellij.debugger.DebuggerManager
import com.intellij.debugger.engine.DebugProcess
import com.intellij.debugger.engine.DebugProcessListener
import com.intellij.debugger.engine.managerThread.DebuggerCommand
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiClassOwner
import com.intellij.psi.PsiFileFactory
import com.intellij.xdebugger.XDebuggerManager
import com.sun.jdi.StringReference
import io.github.future0923.debug.tools.base.hutool.http.HttpRequest
import io.github.future0923.debug.tools.common.protocal.packet.request.RunGroovyScriptRequestPacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsGroovyDebuggerCompat
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** 先验证目标 JVM、安装源码映射及断点，再通过原执行协议运行脚本。 */
object GroovyDebugService {
    private const val RUNTIME_CLASS = "io.github.future0923.debug.tools.server.http.handler.GroovyDebugHttpHandler"
    private val managerKey = Key.create<GroovyDebugPositionManager>("DebugTools.GroovyPositionManager")
    private val log = Logger.getInstance(GroovyDebugService::class.java)

    /** 从 EDT 获取会话快照，其余网络、PSI 和 JDI 工作各自在后台或 debugger manager thread 执行。 */
    fun debug(project: Project, file: VirtualFile, connectionId: String, packet: RunGroovyScriptRequestPacket) {
        val sessions = XDebuggerManager.getInstance(project).debugSessions
            .filter { !it.isStopped && !it.isSuspended }
        val processes = sessions.mapNotNull {
            DebuggerManager.getInstance(project).getDebugProcess(it.debugProcess.processHandler)
        }.filter { it.isAttached }
        if (processes.isEmpty()) {
            showError(project, DebugToolsBundle.message("error.groovy.debug.session.required"))
            return
        }
        val fileUrl = file.url
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                if (project.isDisposed) return@executeOnPooledThread
                val runtimeId = runtimeId(project, connectionId)
                // 同时查询候选会话，必须用目标 JVM 内的随机标识匹配，不能猜测应用名或当前选中会话。
                val candidates = processes.map { process ->
                    process to onManagerThread(process) { matchesRuntime(process, runtimeId) }
                }
                val matching = candidates.filter { (_, result) ->
                    try {
                        result.get(10, TimeUnit.SECONDS)
                    } catch (e: Exception) {
                        result.cancel(false)
                        log.debug("Could not inspect a Groovy debug candidate", e)
                        false
                    }
                }.map { it.first }
                if (matching.size != 1) {
                    throw DebugFailure(DebugToolsBundle.message("error.groovy.debug.target.not.attached"))
                }
                val process = matching.single()
                val source = DebugToolsReadAction.compute {
                    val psi = PsiFileFactory.getInstance(project).createFileFromText(file.name, file.fileType, packet.script)
                    val owner = psi as? PsiClassOwner
                        ?: throw DebugFailure(DebugToolsBundle.message("error.groovy.debug.plugin.required"))
                    GroovyDebugSource.create(fileUrl, packet.script, owner.packageName, owner.classes.mapNotNull { it.qualifiedName })
                }
                onManagerThread(process) {
                    if (project.isDisposed || !process.isAttached) {
                        throw DebugFailure(DebugToolsBundle.message("error.groovy.debug.target.not.attached"))
                    }
                    val manager = process.getUserData(managerKey) ?: GroovyDebugPositionManager(process).also { created ->
                        process.appendPositionManager(created)
                        process.putUserData(managerKey, created)
                        process.addDebugProcessListener(object : DebugProcessListener {
                            override fun processDetached(detachedProcess: DebugProcess, closedByUser: Boolean) {
                                created.clear()
                                detachedProcess.putUserData(managerKey, null)
                                detachedProcess.removeDebugProcessListener(this)
                            }
                        })
                    }
                    DebugToolsReadAction.compute {
                        val document = FileDocumentManager.getInstance().getCachedDocument(file)
                        if (!file.isValid || (document != null && document.text != packet.script)) {
                            throw DebugFailure(DebugToolsBundle.message("error.groovy.debug.source.changed"))
                        }
                    }
                    manager.register(source)
                    DebugToolsGroovyDebuggerCompat.refreshBreakpoints(process, fileUrl)
                }.get(15, TimeUnit.SECONDS)
                if (project.isDisposed || !process.isAttached) return@executeOnPooledThread
                packet.debugSourceName = source.sourceName
                packet.debugRuntimeId = runtimeId
                SocketSendUtils.sendThrowException(project, connectionId, packet)
            } catch (e: ProcessCanceledException) {
                throw e
            } catch (e: Exception) {
                log.warn("Groovy debug preparation failed", e)
                val message = if (e is DebugFailure) e.message.orEmpty()
                    else DebugToolsBundle.message("error.groovy.debug.prepare.failed", e.cause?.message ?: e.message.orEmpty())
                ApplicationManager.getApplication().invokeLater {
                    if (!project.isDisposed) showError(project, message)
                }
            }
        }
    }

    private fun runtimeId(project: Project, connectionId: String): String {
        val url = ProjectState.getInstance(project).getUrl(connectionId, "/groovy/debug/runtime")
        HttpRequest.get(url).timeout(5000).execute().use { response ->
            val id = response.body().trim()
            if (response.status != 200 || runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false).not()) {
                throw DebugFailure(DebugToolsBundle.message("error.groovy.debug.agent.required"))
            }
            return id
        }
    }

    /** 只读取静态字段，不在目标 JVM 执行任何方法，也不要求先暂停应用线程。 */
    internal fun matchesRuntime(process: DebugProcess, runtimeId: String): Boolean {
        if (!process.isAttached) return false
        return process.virtualMachineProxy.classesByName(RUNTIME_CLASS).any { type ->
            val field = type.fieldByName("RUNTIME_ID")
            field != null && (type.getValue(field) as? StringReference)?.value() == runtimeId
        }
    }

    private fun <T> onManagerThread(process: DebugProcess, action: () -> T): CompletableFuture<T> {
        val result = CompletableFuture<T>()
        process.managerThread.invokeCommand(object : DebuggerCommand {
            override fun action() {
                if (result.isDone) return
                try {
                    result.complete(action())
                } catch (e: Throwable) {
                    result.completeExceptionally(e)
                }
            }
            override fun commandCancelled() {
                result.cancel(false)
            }
        })
        return result
    }

    private fun showError(project: Project, message: String) {
        Messages.showErrorDialog(project, message, DebugToolsBundle.message("dialog.title.execution.failed"))
    }

    private class DebugFailure(message: String) : RuntimeException(message)
}
