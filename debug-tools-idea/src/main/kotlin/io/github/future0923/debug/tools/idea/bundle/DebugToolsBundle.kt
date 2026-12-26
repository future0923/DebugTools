package io.github.future0923.debug.tools.idea.bundle

import com.intellij.DynamicBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.LanguageSetting
import org.jetbrains.annotations.PropertyKey
import java.text.MessageFormat
import java.util.*

/**
 * DebugTools 国际化消息入口，按插件设置选择语言资源。
 */
class DebugToolsBundle private constructor() : DynamicBundle(BUNDLE) {

    companion object {
        private const val BUNDLE = "messages.DebugToolsBundle"

        /**
         * 从当前语言设置对应的 ResourceBundle 读取消息。
         */
        fun message(
            @PropertyKey(resourceBundle = BUNDLE)
            key: String,
            vararg params: Any?
        ): String {
            val language: LanguageSetting = DebugToolsGlobalSettingState.getInstance().language
            val classLoader = DebugToolsBundle::class.java.classLoader
            val resourceBundle = ResourceBundle.getBundle(BUNDLE, language.locale, classLoader)
            val pattern = resourceBundle.getString(key)
            return if (params.isEmpty()) pattern else MessageFormat(pattern).format(params)
        }
    }
}
