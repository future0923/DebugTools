package io.github.future0923.debug.tools.idea.auth.action

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.auth.config.DebugToolsEndpoint
import io.github.future0923.debug.tools.idea.auth.service.IdeaAuthService
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle

class IdeaAccountActionGroup(
    private val project: Project,
) : ActionGroup(), DumbAware {

    override fun update(e: AnActionEvent) {
        val authService = IdeaAuthService.getInstance()
        e.presentation.text = authService.displayName()
        e.presentation.description = DebugToolsBundle.message("auth.account.description")
        e.presentation.icon = AllIcons.General.User
    }

    override fun getChildren(e: AnActionEvent?): Array<AnAction> {
        val authService = IdeaAuthService.getInstance()
        val user = authService.user()
        if (user == null) {
            return arrayOf(LoginAction())
        }
        return arrayOf(
            ProfileAction(project),
            LogoutAction(),
        )
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    private class LoginAction : DumbAwareAction(
        DebugToolsBundle.message("auth.account.login"),
        DebugToolsBundle.message("auth.account.login"),
        AllIcons.General.User
    ) {
        override fun actionPerformed(e: AnActionEvent) {
            e.project?.let { IdeaAuthService.getInstance().startBrowserLogin(it) }
        }

        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
    }

    private class ProfileAction(private val project: Project) : DumbAwareAction(
        DebugToolsBundle.message("auth.account.profile"),
        DebugToolsBundle.message("auth.account.profile"),
        AllIcons.General.User
    ) {
        override fun actionPerformed(e: AnActionEvent) {
            BrowserUtil.browse(DebugToolsEndpoint.current.webUrl("/profile"))
        }

        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
    }

    private class LogoutAction : DumbAwareAction(
        DebugToolsBundle.message("auth.account.logout"),
        DebugToolsBundle.message("auth.account.logout"),
        AllIcons.Actions.Exit
    ) {
        override fun actionPerformed(e: AnActionEvent) {
            IdeaAuthService.getInstance().logoutAsync()
        }

        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
    }
}
