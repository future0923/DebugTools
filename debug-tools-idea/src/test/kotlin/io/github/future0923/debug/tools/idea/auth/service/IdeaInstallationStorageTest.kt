package io.github.future0923.debug.tools.idea.auth.service

import com.intellij.ide.util.PropertiesComponent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.auth.model.IdeaUserProfile
import java.time.LocalDate

class IdeaInstallationStorageTest : BasePlatformTestCase() {

    fun testInstallationIdIsStable() {
        PropertiesComponent.getInstance().unsetValue("debug.tools.installation.id")

        val first = IdeaInstallationStorage.installationId()
        val second = IdeaInstallationStorage.installationId()

        assertTrue(first.isNotBlank())
        assertEquals(first, second)
    }

    fun testUpdateCheckRunsOncePerDay() {
        PropertiesComponent.getInstance().unsetValue("debug.tools.update.check.date")
        val today = LocalDate.of(2026, 5, 20)

        assertTrue(IdeaInstallationStorage.shouldCheckToday(today))
        IdeaInstallationStorage.markChecked(today)

        assertFalse(IdeaInstallationStorage.shouldCheckToday(today))
        assertTrue(IdeaInstallationStorage.shouldCheckToday(today.plusDays(1)))
    }

    fun testUpdateNotificationRunsOncePerVersion() {
        PropertiesComponent.getInstance().unsetValue("debug.tools.update.notified.version")

        assertTrue(IdeaInstallationStorage.shouldNotifyUpdateVersion("5.2.0"))
        IdeaInstallationStorage.markUpdateVersionNotified("5.2.0")

        assertFalse(IdeaInstallationStorage.shouldNotifyUpdateVersion("5.2.0"))
        assertTrue(IdeaInstallationStorage.shouldNotifyUpdateVersion("5.3.0"))
    }

    fun testDailyActiveReportDoesNotStoreLocalDailyGate() {
        val source = java.nio.file.Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/auth/service/IdeaDailyActiveService.kt")
            .toAbsolutePath()
            .normalize()
            .toFile()
            .readText()

        assertFalse(source.contains("shouldReportActiveToday"))
        assertFalse(source.contains("markActiveReported"))
    }

    fun testIdeaUserProfileIsStoredLocallyForStartupRestore() {
        IdeaTokenStorage.clearTokens()

        IdeaTokenStorage.saveUser(
            IdeaUserProfile(
                id = 7,
                email = "future@example.com",
                username = "future",
                nickname = "Future",
                role_code = "user",
                role_name = "普通用户",
            )
        )

        val user = IdeaTokenStorage.loadUser()
        assertNotNull(user)
        assertEquals(7, user!!.id)
        assertEquals("future@example.com", user.email)
        assertEquals("Future", user.nickname)

        IdeaTokenStorage.clearTokens()
        assertNull(IdeaTokenStorage.loadUser())
    }
}
