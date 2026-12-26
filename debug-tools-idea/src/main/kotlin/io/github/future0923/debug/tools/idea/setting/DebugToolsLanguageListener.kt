package io.github.future0923.debug.tools.idea.setting

import com.intellij.util.messages.Topic

/**
 * 通知已打开的 UI 刷新缓存的国际化文案。
 */
fun interface DebugToolsLanguageListener {

    fun languageChanged()

    companion object {
        val TOPIC: Topic<DebugToolsLanguageListener> = Topic.create(
            "DebugTools Language",
            DebugToolsLanguageListener::class.java,
        )
    }
}
