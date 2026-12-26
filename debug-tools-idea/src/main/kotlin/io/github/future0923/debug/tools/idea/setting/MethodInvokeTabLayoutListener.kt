package io.github.future0923.debug.tools.idea.setting

import com.intellij.util.messages.Topic

/**
 * 通知已打开的方法调用工作台刷新页签布局。
 */
fun interface MethodInvokeTabLayoutListener {

    fun tabLayoutChanged(layout: MethodInvokeTabLayout)

    companion object {
        val TOPIC: Topic<MethodInvokeTabLayoutListener> = Topic.create(
            "DebugTools Method Invoke Tab Layout",
            MethodInvokeTabLayoutListener::class.java,
        )
    }
}
