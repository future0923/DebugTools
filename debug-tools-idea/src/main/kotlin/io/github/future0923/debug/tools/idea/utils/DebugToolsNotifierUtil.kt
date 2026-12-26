package io.github.future0923.debug.tools.idea.utils

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.project.Project

/**
 * DebugTools 通知气泡工具。
 */
object DebugToolsNotifierUtil {

    fun notifyError(project: Project?, content: String) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("DebugTools")
            .createNotification(content, NotificationType.ERROR)
            .notify(project)
    }

    fun notifyInfo(project: Project?, content: String) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("DebugTools")
            .createNotification(content, NotificationType.INFORMATION)
            .notify(project)
    }

    fun notifyInfo(project: Project?, content: String, action: NotificationAction) {
        notifyInfo(project, content, listOf(action))
    }

    fun notifyInfo(project: Project?, content: String, actions: List<NotificationAction>) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("DebugTools")
            .createNotification(content, NotificationType.INFORMATION)
            .apply {
                actions.forEach { addAction(it) }
            }
            .notify(project)
    }
}
