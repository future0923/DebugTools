package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiMethod
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.DebugToolsToolWindowService

/**
 * 快速调试动作常用的参数签名、连接检查和重复执行工具。
 */
object DebugToolsActionUtil {

    fun genCacheKey(psiClass: PsiClass, psiMethod: PsiMethod): String =
        genCacheKey(psiClass.qualifiedName, psiMethod.name, tryParamTypeNameList(psiMethod))

    fun genCacheKey(className: String?, methodName: String, paramTypeNameList: List<String>): String =
        className + "#" + methodName + "#" + paramTypeNameList.joinToString(StrUtil.COMMA)

    fun tryParamTypeNameList(psiMethod: PsiMethod): List<String> =
        DebugToolsReadAction.compute { toParamTypeNameList(psiMethod) }

    private fun toParamTypeNameList(psiMethod: PsiMethod): List<String> {
        val parameterList = psiMethod.parameterList
        val list = ArrayList<String>()
        for (i in 0 until parameterList.parametersCount) {
            val parameter = requireNotNull(parameterList.getParameter(i))
            val canonicalText = parameter.type.canonicalText
            list.add(StrUtil.subBefore(canonicalText, "<", false))
        }
        return list
    }

    fun checkAttachSocketError(project: Project, connectionId: String): Boolean {
        val info = ProjectState.getInstance(project).getConnectionInfo(connectionId)
        if (info == null) {
            Messages.showErrorDialog(
                DebugToolsBundle.message("error.run.attach.first"),
                DebugToolsBundle.message("dialog.title.execution.failed")
            )
            DebugToolsToolWindowService.getInstance(project).show()
            return true
        }
        if (!info.client.isActive) {
            Messages.showErrorDialog(
                DebugToolsBundle.message("error.attach.socket.status"),
                DebugToolsBundle.message("dialog.title.execution.failed")
            )
            DebugToolsToolWindowService.getInstance(project).show()
            return true
        }
        return false
    }

    fun showConnectionIdRequired(project: Project) {
        Messages.showErrorDialog(
            project,
            DebugToolsBundle.message("dialog.error.connection.id.required"),
            DebugToolsBundle.message("dialog.title.execution.failed")
        )
        DebugToolsToolWindowService.getInstance(project).show()
    }
}
