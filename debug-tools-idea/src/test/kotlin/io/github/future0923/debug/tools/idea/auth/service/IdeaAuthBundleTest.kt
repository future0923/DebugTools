package io.github.future0923.debug.tools.idea.auth.service

import java.nio.file.Path
import java.util.Properties
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 授权功能新增文案时，要求英文和中文资源同步维护。
 */
class IdeaAuthBundleTest {

    @Test
    fun `auth bundle keys exist in English and Chinese resources`() {
        val english = loadProperties("src/main/resources/messages/DebugToolsBundle_en.properties")
        val chinese = loadProperties("src/main/resources/messages/DebugToolsBundle_zh.properties")

        authKeys.forEach { key ->
            assertTrue("Missing English auth bundle key: $key", english.containsKey(key))
            assertTrue("Missing Chinese auth bundle key: $key", chinese.containsKey(key))
        }
    }

    @Test
    fun `auth bundle key sets stay aligned`() {
        val english = loadProperties("src/main/resources/messages/DebugToolsBundle_en.properties")
        val chinese = loadProperties("src/main/resources/messages/DebugToolsBundle_zh.properties")

        val englishAuthKeys = english.keys.map { it.toString() }.filter { it.startsWith("auth.") }.toSet()
        val chineseAuthKeys = chinese.keys.map { it.toString() }.filter { it.startsWith("auth.") }.toSet()

        assertEquals(englishAuthKeys, chineseAuthKeys)
    }

    private fun loadProperties(path: String): Properties {
        return Properties().apply {
            Path.of(path).toFile().inputStream().use { load(it) }
        }
    }

    private companion object {
        val authKeys = setOf(
            "auth.account.login",
            "auth.account.profile",
            "auth.account.logout",
            "auth.account.description",
            "auth.account.display.anonymous",
            "auth.login.failed",
            "auth.login.failed.missing.parameters",
            "auth.login.failed.state.mismatch",
            "auth.login.failed.timeout",
            "auth.login.succeeded",
            "auth.session.expired",
            "auth.callback.success.title",
            "auth.callback.success.description",
            "auth.callback.failure.title",
            "auth.callback.failure.description",
        )
    }
}
