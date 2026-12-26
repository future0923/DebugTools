package io.github.future0923.debug.tools.idea.search

import com.intellij.ide.util.gotoByName.ChooseByNameItemProvider
import com.intellij.ide.util.gotoByName.ChooseByNameModel
import com.intellij.ide.util.gotoByName.ChooseByNamePopup
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.text.StringUtil
import io.github.future0923.debug.tools.base.hutool.core.util.BooleanUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState

/**
 * HTTP URL 搜索弹窗，负责把用户输入规范化为可匹配的路径。
 */
class HttpUrlChooseByNamePopup protected constructor(
    private val projectRef: Project?,
    model: ChooseByNameModel,
    provider: ChooseByNameItemProvider,
    oldPopup: ChooseByNamePopup?,
    predefinedText: String?,
    mayRequestOpenInCurrentWindow: Boolean,
    initialIndex: Int
) : ChooseByNamePopup(
    projectRef,
    model,
    provider,
    oldPopup,
    predefinedText,
    mayRequestOpenInCurrentWindow,
    initialIndex
) {

    override fun transformPattern(pattern: String): String {
        return getTransformedPattern(projectRef, pattern, model)
    }

    override fun getMemberPattern(): String? {
        val enteredText = trimmedText
        val index = enteredText.lastIndexOf('#')
        if (index == -1) {
            return null
        }
        val name = enteredText.substring(index + 1).trim()
        return if (StringUtil.isEmptyOrSpaces(name)) null else name
    }

    companion object {
        val CHOOSE_BY_NAME_POPUP_IN_PROJECT_KEY: Key<HttpUrlChooseByNamePopup> = Key("ChooseByNamePopup")

        private const val LOCALHOST_REGEX = "(http(s?)://)?(localhost)(:\\d+)?"
        private const val HOST_AND_PORT_REGEX =
            "^((http|https)://)?(([a-zA-Z0-9]([a-zA-Z0-9\\-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,6}|((25[0-5]|2[0-4]\\d|[0-1]?\\d\\d?)\\.){3}(25[0-5]|2[0-4]\\d|[0-1]?\\d\\d?))(:\\d{1,5})?"
        private const val NUMBER_REGEX = "\\d+"

        /**
         * 复用项目内旧弹窗实例，避免重复弹窗同时存在。
         */
        fun createPopup(
            project: Project?,
            model: ChooseByNameModel,
            provider: ChooseByNameItemProvider,
            predefinedText: String?,
            mayRequestOpenInCurrentWindow: Boolean,
            initialIndex: Int
        ): HttpUrlChooseByNamePopup {
            if (!StringUtil.isEmptyOrSpaces(predefinedText)) {
                return HttpUrlChooseByNamePopup(
                    project,
                    model,
                    provider,
                    null,
                    predefinedText,
                    mayRequestOpenInCurrentWindow,
                    initialIndex
                )
            }

            val oldPopup = project?.getUserData(CHOOSE_BY_NAME_POPUP_IN_PROJECT_KEY)
            oldPopup?.close(false)

            val newPopup = HttpUrlChooseByNamePopup(
                project,
                model,
                provider,
                oldPopup,
                predefinedText,
                mayRequestOpenInCurrentWindow,
                initialIndex
            )
            project?.putUserData(CHOOSE_BY_NAME_POPUP_IN_PROJECT_KEY, newPopup)
            return newPopup
        }

        /**
         * 只有 HTTP URL 模型需要清理输入，普通 ChooseByName 模型保持原样。
         */
        fun getTransformedPattern(project: Project?, pattern: String, model: ChooseByNameModel): String {
            if (model !is HttpUrlFilteringGotoByModel) {
                return pattern
            }
            return HttpUrlSearchPattern.matchingPattern(project, pattern)
        }

        /**
         * 移除协议、主机、上下文路径和查询串，让用户可直接粘贴完整 URL 搜索。
         */
        fun removeRedundancyMarkup(project: Project?, pattern: String): String {
            var localPattern = pattern
            localPattern = localPattern.replaceFirst(LOCALHOST_REGEX.toRegex(), "")
            localPattern = localPattern.replaceFirst(HOST_AND_PORT_REGEX.toRegex(), "")

            if (project != null) {
                val settingState = DebugToolsGlobalSettingState.getInstance()
                var removeContextPath = settingState.removeContextPath
                if (StrUtil.isNotBlank(removeContextPath)) {
                    removeContextPath = StrUtil.replace(removeContextPath, "，", StrUtil.COMMA)
                    removeContextPath = StrUtil.replace(removeContextPath, StrUtil.CRLF, StrUtil.COMMA)
                    removeContextPath = StrUtil.replace(removeContextPath, StrUtil.CR, StrUtil.COMMA)
                    removeContextPath = StrUtil.replace(removeContextPath, StrUtil.LF, StrUtil.COMMA)
                    for (contextPath0 in StrUtil.split(removeContextPath, StrUtil.COMMA)) {
                        var contextPath = contextPath0
                        if (StrUtil.isNotBlank(contextPath)) {
                            if (!contextPath.endsWith(StrUtil.SLASH)) {
                                contextPath += StrUtil.SLASH
                            }
                            if (localPattern.startsWith(StrUtil.SLASH) && !contextPath.startsWith(StrUtil.SLASH)) {
                                localPattern = StrUtil.removePrefix(localPattern, StrUtil.SLASH + contextPath)
                                continue
                            }
                            if (!localPattern.startsWith(StrUtil.SLASH) && contextPath.startsWith(StrUtil.SLASH)) {
                                localPattern =
                                    StrUtil.removePrefix(localPattern, StrUtil.removePrefix(contextPath, StrUtil.SLASH))
                                continue
                            }
                            localPattern = StrUtil.removePrefix(localPattern, contextPath)
                        }
                    }
                }
                if (BooleanUtil.isTrue(settingState.searchReplaceNumber)) {
                    localPattern = normalize(localPattern)
                }
            }
            if (localPattern.contains("?")) {
                localPattern = localPattern.substring(0, localPattern.indexOf("?"))
            }
            return localPattern
        }

        /**
         * 将纯数字路径段替换为 {}，用于匹配 Spring PathVariable。
         */
        fun normalize(url: String): String {
            if (StrUtil.isBlank(url)) {
                return url
            }
            val parts = url.split(StrUtil.SLASH)
            val result = StringBuilder()
            for (part in parts) {
                if (part.isEmpty()) {
                    continue
                }
                result.append(StrUtil.SLASH)
                if (part.matches(NUMBER_REGEX.toRegex())) {
                    result.append(StrUtil.EMPTY_JSON)
                } else {
                    result.append(part)
                }
            }
            return if (result.isEmpty()) StrUtil.SLASH else result.toString()
        }
    }
}
