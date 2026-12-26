package io.github.future0923.debug.tools.idea.auth.service

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.streams.asSequence
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 授权恢复涉及网络请求，工具窗口初始化不能直接执行同步请求阻塞 EDT。
 */
class IdeaAuthThreadingTest {

    @Test
    fun `tool window schedules token restore instead of running synchronous network restore`() {
        val factory = Path.of("src/main/java/io/github/future0923/debug/tools/idea/toolwindow/DebugToolsToolWindowFactory.java")
            .toAbsolutePath()
            .normalize()
            .readText()

        assertFalse(
            "ToolWindow 初始化不能直接调用同步 restoreFromToken，否则 URL 不通时会卡住 IDEA UI",
            factory.contains(".restoreFromToken(project)")
        )
        assertTrue(
            "ToolWindow 初始化应调度后台恢复登录态",
            factory.contains(".restoreFromTokenAsync(project)")
        )
        assertFalse(
            "检查更新应在项目打开阶段触发，不要依赖用户打开 ToolWindow",
            factory.contains(".checkUpdateAsync(")
        )
    }

    @Test
    fun `project startup schedules daily active report separately from update check`() {
        val startup = Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/startup/DebugToolsStartupActivity.kt")
            .toAbsolutePath()
            .normalize()
            .readText()

        assertTrue(
            "项目打开后应启动独立日活上报，不依赖检查更新接口统计日活",
            startup.contains("IdeaDailyActiveService.getInstance().start()")
        )
        assertTrue(
            "项目打开后仍应保留检查更新逻辑",
            startup.contains(".checkUpdateAsync(project, false)")
        )
        assertTrue(
            "项目打开后应立即调度登录态恢复，账号入口不能等用户打开 ToolWindow 才显示已登录",
            startup.contains(".restoreFromTokenAsync(project)")
        )
    }

    @Test
    fun `auth restore uses local user and idea refresh instead of missing profile api`() {
        val source = Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/auth/service/IdeaAuthService.kt")
            .toAbsolutePath()
            .normalize()
            .readText()

        assertFalse(
            "账号后端没有 /api/v1/auth/profile，恢复登录态不能依赖这个不存在的接口",
            source.contains("/api/v1/auth/profile")
        )
        assertTrue(
            "恢复登录态应先读取本地用户信息用于立即显示账号状态",
            source.contains("IdeaTokenStorage.loadUser()")
        )
        assertTrue(
            "后端 refresh token 是一次性轮换的，刷新流程必须串行化",
            source.contains("refreshLock")
        )
    }

    @Test
    fun `update notification exposes ide plugins and browser actions`() {
        val source = Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/auth/service/IdeaAuthService.kt")
            .toAbsolutePath()
            .normalize()
            .readText()

        assertTrue(
            "发现新版本时通知里应带本机插件商店动作",
            source.contains("NotificationAction.createSimple(DebugToolsBundle.message(\"auth.update.action.open.ide.plugins\")")
        )
        assertTrue(
            "发现新版本时通知里应带浏览器打开动作",
            source.contains("NotificationAction.createSimple(DebugToolsBundle.message(\"auth.update.action.open.browser\")")
        )
        assertTrue(
            "本机插件商店动作应通过兼容封装打开 IDE 插件设置页，避免中文环境按展示名匹配失败",
            source.contains("DebugToolsPlatformCompat.openIdePluginManager(project)")
        )
        assertTrue(
            "浏览器动作应打开后端返回的 Marketplace 地址",
            source.contains("BrowserUtil.browse(marketplaceUrl)")
        )

        val compatSource = Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/utils/DebugToolsPlatformCompat.kt")
            .toAbsolutePath()
            .normalize()
            .readText()

        assertTrue(
            "插件设置页应优先使用固定 ID，避免中文/英文设置页展示名差异",
            compatSource.contains("PLUGIN_MANAGER_CONFIGURABLE_ID = \"preferences.pluginManager\"") &&
                compatSource.contains("ConfigurableWithId") &&
                compatSource.contains("configurable.id == PLUGIN_MANAGER_CONFIGURABLE_ID")
        )
        assertFalse(
            "不要把固定 ID 传给 showSettingsDialog(project, String)，该入口按设置页展示名匹配",
            compatSource.contains("showSettingsDialog(project, PLUGIN_MANAGER_CONFIGURABLE_ID)") ||
                compatSource.contains("showSettingsDialog(project, \"preferences.pluginManager\")")
        )
        assertFalse(
            "插件设置页定位不能依赖 IntelliJ Platform 内部 API",
            compatSource.contains("ConfigurableExtensionPointUtil")
        )
    }

    @Test
    fun `logout action schedules account logout instead of running synchronous password safe access`() {
        val actionGroup = Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/auth/action/IdeaAccountActionGroup.kt")
            .toAbsolutePath()
            .normalize()
            .readText()

        assertFalse(
            "账号登出 action 在 EDT 执行，不能直接调用同步 logout 触发 PasswordSafe 访问",
            actionGroup.contains(".logout()")
        )
        assertTrue(
            "账号登出 action 应调度后台登出流程",
            actionGroup.contains(".logoutAsync()")
        )
    }

    @Test
    fun `auth user-visible text is loaded from bundle`() {
        val sourceRoot = Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/auth")
            .toAbsolutePath()
            .normalize()
        val forbiddenTexts = listOf(
            "登录 DebugTools",
            "个人设置",
            "插件设置",
            "登出",
            "DebugTools account",
            "IDEA 登录失败",
            "DebugTools IDEA 登录成功",
            "DebugTools IDEA 登录失败",
            "授权已完成",
            "登录参数缺失",
            "DebugTools IDEA 已登录",
            "DebugTools 登录态已失效",
            "Login",
        )

        val violations = Files.walk(sourceRoot).use { stream ->
            stream.asSequence()
                .filter { it.toString().endsWith(".kt") }
                .flatMap { path ->
                    val text = path.readText()
                    forbiddenTexts.mapNotNull { forbidden ->
                        if (text.contains("\"$forbidden")) {
                            "${sourceRoot.relativize(path)}: $forbidden"
                        } else {
                            null
                        }
                    }
                }
                .toList()
        }

        assertTrue(
            "授权功能用户可见文本必须走 DebugToolsBundle.message:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }
}
