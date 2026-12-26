package io.github.future0923.debug.tools.idea.line

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiIdentifier
import com.intellij.psi.PsiMethod
import io.github.future0923.debug.tools.base.hutool.core.collection.CollUtil
import io.github.future0923.debug.tools.base.utils.DebugToolsClassUtils
import io.github.future0923.debug.tools.common.protocal.packet.request.ChangeTraceMethodRequestPacket
import io.github.future0923.debug.tools.idea.action.CancelTraceMethodAction
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsIdeaClassUtil

/**
 * @author future0923
 */
class TraceLineMarkerProvider : LineMarkerProvider {

    override fun getLineMarkerInfo(psiElement: PsiElement): LineMarkerInfo<*>? {
        if (psiElement !is PsiIdentifier) {
            return null
        }
        val method = psiElement.parent as? PsiMethod ?: return null
        val containingClass = method.containingClass ?: return null

        val qualifierMethod = DebugToolsClassUtils.getQualifierMethod(
            containingClass.qualifiedName,
            method.name,
            DebugToolsIdeaClassUtil.getMethodDescriptor(method)
        )
        val projectState = ProjectState.getInstance(psiElement.project)
        val traceMethodSet = projectState.getTraceMethods()
        if (CollUtil.isEmpty(traceMethodSet) || !traceMethodSet.contains(qualifierMethod)) {
            return null
        }

        return LineMarkerInfo(
            psiElement,
            psiElement.textRange,
            DebugToolsIcons.Trace.Trace,
            { "Remove method from trace" },
            { _, _ ->
                CancelTraceMethodAction.cancelTraceMethod(
                    psiElement.project,
                    qualifierMethod,
                    ChangeTraceMethodRequestPacket().apply {
                        trace = false
                        className = containingClass.qualifiedName
                        methodName = method.name
                        methodDescription = DebugToolsIdeaClassUtil.getMethodDescriptor(method)
                    }
                )
            },
            GutterIconRenderer.Alignment.RIGHT
        ) { "Remove method from trace" }
    }
}
