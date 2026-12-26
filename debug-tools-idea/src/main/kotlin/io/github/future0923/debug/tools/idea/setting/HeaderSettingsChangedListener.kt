package io.github.future0923.debug.tools.idea.setting

import com.intellij.openapi.application.ApplicationManager
import com.intellij.util.messages.Topic

/**
 * 通知已打开的方法调用页刷新 Header 来源展示。
 */
fun interface HeaderSettingsChangedListener {

    fun headerSettingsChanged()

    companion object {
        val TOPIC: Topic<HeaderSettingsChangedListener> = Topic.create(
            "DebugTools Header Settings",
            HeaderSettingsChangedListener::class.java,
        )
    }
}

fun notifyHeaderSettingsChanged() {
    ApplicationManager.getApplication().messageBus
        .syncPublisher(HeaderSettingsChangedListener.TOPIC)
        .headerSettingsChanged()
}
