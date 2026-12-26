package io.github.future0923.debug.tools.idea.line

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiIdentifier
import com.intellij.psi.PsiMethod
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokePresenter
import io.github.future0923.debug.tools.idea.ui.main.ClassDataContext
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil

/**
 * Java 方法行头快速调试入口，与右键 Quick Debug 一样只负责打开方法调试页签。
 */
class QuickDebugLineMarkerProvider : LineMarkerProvider {

    override fun getLineMarkerInfo(psiElement: PsiElement): LineMarkerInfo<*>? {
        if (psiElement !is PsiIdentifier) {
            return null
        }
        val psiMethod = psiElement.parent as? PsiMethod ?: return null
        if (psiMethod.containingClass == null) {
            return null
        }

        val project = psiElement.project
        val settingState = DebugToolsGlobalSettingState.getInstance()
        if (!settingState.lineMarkerVisible) {
            return null
        }

        return LineMarkerInfo(
            psiElement,
            psiElement.textRange,
            DebugToolsIcons.Request_Full,
            { DebugToolsBundle.message("action.quick.debug.text") },
            { _, _ ->
                ReadAction.nonBlocking<MethodDataContext> {
                    val psiClass = psiMethod.containingClass
                        ?: throw IllegalArgumentException("idea arg error (class is null)")
                    val classDataContext = ClassDataContext(psiClass)
                    MethodDataContext(classDataContext, psiMethod)
                }
                    .withDocumentsCommitted(project)
                    .finishOnUiThread(ModalityState.any()) { methodDataContext ->
                        if (methodDataContext != null) {
                            MethodInvokePresenter.open(project, methodDataContext)
                        }
                    }
                    .submit(AppExecutorUtil.getAppExecutorService())
                    .onError { throwable ->
                        log.error("debug tools invoke exception", throwable)
                        DebugToolsNotifierUtil.notifyError(
                            project,
                            "invoke exception ${throwable.message}"
                        )
                    }
            },
            GutterIconRenderer.Alignment.RIGHT
        ) { DebugToolsBundle.message("action.quick.debug.text") }
    }

    companion object {
        private val log = Logger.getInstance(QuickDebugLineMarkerProvider::class.java)
    }
}
