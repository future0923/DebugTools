package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.UserDataHolder
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokePresenter
import io.github.future0923.debug.tools.idea.ui.main.ClassDataContext
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil

/**
 * Java 方法右键快速调试入口。
 */
class QuickDebugAction : AnAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.quick.debug.text")
        templatePresentation.icon = DebugToolsIcons.Request
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project
        val editor = e.getData(CommonDataKeys.EDITOR)
        if (project == null || editor == null) {
            throw IllegalArgumentException("idea arg error (project or editor is null)")
        }
        // PSI 定位与参数 JSON 生成都放到后台读动作，避免右键动作阻塞 UI 线程。
        ReadAction.nonBlocking<MethodDataContext> {
            var psiMethod: PsiMethod? = null
            if (e.dataContext is UserDataHolder) {
                psiMethod = (e.dataContext as UserDataHolder).getUserData(USER_DATE_ELEMENT_KEY)
            }
            if (psiMethod == null) {
                val file = e.getData(CommonDataKeys.PSI_FILE)
                psiMethod = PsiTreeUtil.getParentOfType(getElement(editor, file), PsiMethod::class.java)
                    ?: throw IllegalArgumentException("idea arg error (method is null)")
            }
            val psiClass = psiMethod.parent as PsiClass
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
                DebugToolsNotifierUtil.notifyError(project, "invoke exception " + throwable.message)
            }
    }

    override fun update(e: AnActionEvent) {
        val project = e.project
        val editor = e.getData(CommonDataKeys.EDITOR)
        val file = e.getData(CommonDataKeys.PSI_FILE)
        val method = PsiTreeUtil.getParentOfType(getElement(editor, file), PsiMethod::class.java)
        val enabled = project != null && editor != null && method != null
        if (enabled && e.dataContext is UserDataHolder) {
            (e.dataContext as UserDataHolder).putUserData(USER_DATE_ELEMENT_KEY, method)
        }
        e.presentation.isEnabledAndVisible = enabled
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    companion object {
        private val log = Logger.getInstance(QuickDebugAction::class.java)
        private val USER_DATE_ELEMENT_KEY = Key.create<PsiMethod>("user.psi.Element")

        /**
         * 获取光标位置的 PSI 元素，供 update 和 actionPerformed 共用。
         */
        fun getElement(editor: Editor?, file: PsiFile?): PsiElement? {
            if (editor == null || file == null) {
                return null
            }
            val caretModel = editor.caretModel
            val position = caretModel.offset
            return file.findElementAt(position)
        }
    }
}
