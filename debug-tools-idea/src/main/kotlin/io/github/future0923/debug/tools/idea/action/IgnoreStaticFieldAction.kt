package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.UserDataHolder
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiModifier
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.base.hutool.core.collection.CollUtil
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.base.utils.HotswapIgnoreStaticFieldUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import io.github.future0923.debug.tools.idea.utils.IgnoreStaticFieldConfUtils
import java.nio.charset.StandardCharsets

/**
 * 热重载忽略静态字段
 */
class IgnoreStaticFieldAction : AnAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.hotswap.ignore.static.field")
        templatePresentation.icon = DebugToolsIcons.Hotswap.Ignore
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = requireNotNull(e.project) { "idea arg error (project is null)" }
        val editor = requireNotNull(e.getData(CommonDataKeys.EDITOR)) { "idea arg error (editor is null)" }

        ReadAction.nonBlocking<DTO> {
            val psiField = findField(e, editor)
                ?: throw IllegalArgumentException("idea arg error (method is null)")
            val psiClass = psiField.containingClass
                ?: throw IllegalArgumentException("idea arg error (class is null)")
            DTO(
                className = psiClass.qualifiedName.orEmpty(),
                fieldName = psiField.name
            )
        }
            .withDocumentsCommitted(project)
            .submit(AppExecutorUtil.getAppExecutorService())
            .onSuccess { dto ->
                val settingState = DebugToolsGlobalSettingState.getInstance()
                val confName = settingState.ignoreStaticFieldConfName.takeUnless(StrUtil::isBlank) ?: "default"
                IgnoreStaticFieldConfUtils.ensureDefaultConfExists()
                val filePath = settingState.ignoreStaticFieldPathMap[confName]
                    ?: IgnoreStaticFieldConfUtils.buildConfigFilePath(confName)

                FileUtil.appendLines(
                    listOf("${dto.className}#${dto.fieldName}"),
                    filePath,
                    StandardCharsets.UTF_8
                )
                settingState.ignoreStaticFieldConfName = confName
                settingState.ignoreStaticFieldPathMap[confName] = filePath
                settingState.reloadIgnoreStaticFieldByPath(project)
                ApplicationManager.getApplication().invokeLater {
                    DebugToolsPlatformCompat.restartCodeAnalyzer(project)
                }
            }
    }

    override fun update(e: AnActionEvent) {
        val project = e.project ?: run {
            e.presentation.isEnabledAndVisible = false
            return
        }
        val editor = e.getData(CommonDataKeys.EDITOR) ?: run {
            e.presentation.isEnabledAndVisible = false
            return
        }
        val file = e.getData(CommonDataKeys.PSI_FILE)
        val field = PsiTreeUtil.getParentOfType(getElement(editor, file), PsiField::class.java) ?: run {
            e.presentation.isEnabledAndVisible = false
            return
        }
        if (!field.hasModifierProperty(PsiModifier.STATIC) || field.containingClass == null) {
            e.presentation.isEnabledAndVisible = false
            return
        }

        val settingState = DebugToolsGlobalSettingState.getInstance()
        val ruleMap = settingState.ignoreStaticFieldRuleMap
        val enabled = if (CollUtil.isEmpty(ruleMap)) {
            true
        } else {
            val className = field.containingClass?.qualifiedName
            val fieldName = field.name
            !HotswapIgnoreStaticFieldUtils.isIgnored(className, fieldName, ruleMap)
        }

        if (enabled && e.dataContext is UserDataHolder) {
            (e.dataContext as UserDataHolder).putUserData(USER_DATE_ELEMENT_KEY, field)
        }
        e.presentation.isEnabledAndVisible = enabled
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    private fun findField(e: AnActionEvent, editor: Editor): PsiField? {
        val dataContext = e.dataContext
        if (dataContext is UserDataHolder) {
            dataContext.getUserData(USER_DATE_ELEMENT_KEY)?.let { return it }
        }
        val file = e.getData(CommonDataKeys.PSI_FILE)
        return PsiTreeUtil.getParentOfType(getElement(editor, file), PsiField::class.java)
    }

    private data class DTO(
        val className: String,
        val fieldName: String
    )

    companion object {
        private val USER_DATE_ELEMENT_KEY = Key.create<PsiField>("user.psi.Field")

        private fun getElement(editor: Editor?, file: PsiFile?): PsiElement? {
            if (editor == null || file == null) {
                return null
            }
            return file.findElementAt(editor.caretModel.offset)
        }
    }
}
