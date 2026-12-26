package io.github.future0923.debug.tools.idea.line

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiIdentifier
import com.intellij.psi.PsiModifier
import io.github.future0923.debug.tools.base.hutool.core.collection.CollUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.base.utils.HotswapIgnoreStaticFieldUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import java.io.File

/**
 * 热重载忽略字段 LineMarker
 *
 * @author future0923
 */
class IgnoreStaticFieldLineMarkerProvider : LineMarkerProvider {

    override fun getLineMarkerInfo(psiElement: PsiElement): LineMarkerInfo<*>? {
        if (psiElement !is PsiIdentifier) {
            return null
        }
        val field = psiElement.parent as? PsiField ?: return null
        if (!field.hasModifierProperty(PsiModifier.STATIC)) {
            return null
        }

        val containingClass = field.containingClass ?: return null
        val project = psiElement.project
        val settingState = DebugToolsGlobalSettingState.getInstance()
        if (StrUtil.isBlank(settingState.ignoreStaticFieldConfName)) {
            return null
        }
        val ruleMap = settingState.ignoreStaticFieldRuleMap
        if (CollUtil.isEmpty(ruleMap)) {
            return null
        }

        val className = containingClass.qualifiedName
        val fieldName = field.name
        if (!HotswapIgnoreStaticFieldUtils.isIgnored(className, fieldName, ruleMap)) {
            return null
        }

        return LineMarkerInfo(
            psiElement,
            psiElement.textRange,
            DebugToolsIcons.Hotswap.Ignore,
            { DebugToolsBundle.message("action.hotswap.ignore.static.field.gutter") },
            { _, _ ->
                ApplicationManager.getApplication().executeOnPooledThread {
                    val pathName = settingState.ignoreStaticFieldPathMap[settingState.ignoreStaticFieldConfName]
                    if (StrUtil.isNotBlank(pathName)) {
                        HotswapIgnoreStaticFieldUtils.remove(File(pathName), className, fieldName)
                        settingState.reloadIgnoreStaticFieldByPath(project)
                        ApplicationManager.getApplication().invokeLater {
                            val file = psiElement.containingFile
                            if (file == null || !file.isValid) {
                                return@invokeLater
                            }
                            DebugToolsPlatformCompat.restartCodeAnalyzer(project)
                        }
                    }
                }
            },
            GutterIconRenderer.Alignment.RIGHT
        ) { DebugToolsBundle.message("action.hotswap.ignore.static.field.gutter") }
    }
}
