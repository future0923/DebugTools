package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Computable

/**
 * 统一封装阻塞读操作，避免直接绑定新平台才提供的 ReadAction API。
 */
object DebugToolsReadAction {

    fun <T> compute(action: () -> T): T {
        return ApplicationManager.getApplication().runReadAction(Computable { action() })
    }
}
