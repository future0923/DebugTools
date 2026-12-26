package io.github.future0923.debug.tools.idea.auth.action

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.auth.model.IdeaUserProfile
import io.github.future0923.debug.tools.idea.auth.service.IdeaAuthService
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle

/**
 * 校验账号下拉菜单只保留面向账号本身的入口。
 */
class IdeaAccountActionGroupTest : BasePlatformTestCase() {

    fun testAccountPopupOpensBelowAndLeftAligned() {
        val point = IdeaAccountToolbarAction.calculatePopupLocationForTest(
            componentHeight = 28,
        )

        assertEquals(0, point.x)
        assertEquals(32, point.y)
    }

    fun testLoggedInAccountMenuDoesNotShowPluginSettings() {
        val authService = IdeaAuthService.getInstance()
        val originalUser = authService.user()
        setCurrentUser(
            authService,
            IdeaUserProfile(
                email = "admin@example.com",
                nickname = "Admin",
            )
        )

        try {
            val actionNames = IdeaAccountActionGroup(project)
                .getChildren(null)
                .map { it.templatePresentation.text }

            assertEquals(
                listOf(
                    DebugToolsBundle.message("auth.account.profile"),
                    DebugToolsBundle.message("auth.account.logout"),
                ),
                actionNames,
            )
            assertFalse(actionNames.any { it?.contains("Settings", ignoreCase = true) == true })
        } finally {
            setCurrentUser(authService, originalUser)
        }
    }

    private fun setCurrentUser(authService: IdeaAuthService, user: IdeaUserProfile?) {
        val field = IdeaAuthService::class.java.getDeclaredField("currentUser")
        field.isAccessible = true
        field.set(authService, user)
    }
}
