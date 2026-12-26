package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import io.github.future0923.debug.tools.idea.toolwindow.DebugToolsToolWindowService
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import java.util.LinkedHashMap

/**
 * 项目级方法调用 Session 管理器，统一处理创建、迁移和真正关闭。
 */
@Service(Service.Level.PROJECT)
class MethodInvokeSessionService(
    private val project: Project,
) : Disposable {

    private val sessions = LinkedHashMap<String, MethodInvokeSession>()
    private var disposed = false

    fun createSession(
        methodDataContext: MethodDataContext,
        hostType: MethodInvokeHostType,
    ): MethodInvokeSession {
        check(!disposed && !project.isDisposed) { "Method invoke session service is disposed" }
        val session = MethodInvokeSession(project, methodDataContext, hostType, this)
        sessions[session.sessionId] = session
        Disposer.register(this, session)
        return session
    }

    fun showDialog(session: MethodInvokeSession): MethodInvokeDialog? {
        if (!isActive(session)) return null
        var createdDialog: MethodInvokeDialog? = null
        return runCatching {
            MethodInvokeDialog(project, session).also { dialog ->
                createdDialog = dialog
                session.dialog = dialog
                session.hostType = MethodInvokeHostType.DIALOG
                dialog.show()
            }
        }.onFailure {
            createdDialog?.let { dialog -> Disposer.dispose(dialog.disposable) }
            closeSession(session)
        }.getOrNull()
    }

    fun transferToOtherHost(session: MethodInvokeSession) {
        if (!beginTransfer(session)) return
        when (session.hostType) {
            MethodInvokeHostType.DIALOG -> dockSession(session)
            MethodInvokeHostType.TOOL_WINDOW -> popOutSession(session)
        }
    }

    fun dockSession(session: MethodInvokeSession) {
        if (!session.transferring && !beginTransfer(session)) return
        val sourceDialog = session.dialog
        DebugToolsToolWindowService.getInstance(project).dockMethodSession(session) { docked ->
            if (docked && isActive(session)) {
                session.hostType = MethodInvokeHostType.TOOL_WINDOW
                session.dialog = null
                sourceDialog?.closeAfterTransfer()
            }
            finishTransfer(session)
        }
    }

    fun popOutSession(session: MethodInvokeSession) {
        if (!session.transferring && !beginTransfer(session)) return
        val toolWindowService = DebugToolsToolWindowService.getInstance(project)
        val released = toolWindowService.releaseMethodSession(session.sessionId)
        if (released == null) {
            finishTransfer(session)
            return
        }
        var createdDialog: MethodInvokeDialog? = null
        val dialog = runCatching {
            MethodInvokeDialog(project, session).also {
                createdDialog = it
                session.dialog = it
                session.hostType = MethodInvokeHostType.DIALOG
                it.show()
            }
        }.getOrNull()
        if (dialog == null) {
            // 弹出失败仍属于 Host 迁移，关闭已创建的外壳时不能释放 Session。
            createdDialog?.let {
                runCatching(it::closeAfterTransfer)
                Disposer.dispose(it.disposable)
            }
            session.dialog = null
            session.hostType = MethodInvokeHostType.TOOL_WINDOW
            toolWindowService.restoreMethodSession(released)
        }
        finishTransfer(session)
    }

    fun closeSession(session: MethodInvokeSession) {
        if (sessions.remove(session.sessionId) != null && !session.disposed) {
            Disposer.dispose(session)
        }
    }

    internal fun onDialogClosed(
        session: MethodInvokeSession,
        dialog: MethodInvokeDialog,
        transferred: Boolean,
    ) {
        if (session.dialog === dialog) {
            session.dialog = null
        }
        if (!transferred) {
            closeSession(session)
        }
    }

    internal fun activeSessionCountForTest(): Int = sessions.size

    private fun beginTransfer(session: MethodInvokeSession): Boolean {
        if (!isActive(session) || session.transferring) return false
        session.transferring = true
        return true
    }

    private fun finishTransfer(session: MethodInvokeSession) {
        if (!session.disposed) {
            session.transferring = false
            session.panel.refreshTransferAction()
        }
    }

    private fun isActive(session: MethodInvokeSession): Boolean {
        return !disposed &&
            !project.isDisposed &&
            !session.disposed &&
            sessions[session.sessionId] === session
    }

    override fun dispose() {
        disposed = true
        sessions.clear()
    }

    companion object {
        fun getInstance(project: Project): MethodInvokeSessionService =
            DebugToolsPlatformCompat.service(project, MethodInvokeSessionService::class.java)
    }
}
