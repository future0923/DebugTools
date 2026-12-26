package io.github.future0923.debug.tools.idea.patcher

import com.intellij.execution.Executor
import com.intellij.execution.configurations.JavaParameters
import com.intellij.execution.configurations.RunProfile
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.notification.Notification
import com.intellij.notification.NotificationsManager
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.base.config.AgentArgs
import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.base.enums.PrintSqlType
import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.runner.HotswapDebugExecutor
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.Icon

/**
 * 校验按需校验 JDK、注入 agent，并将全局运行设置下发给目标应用。
 */
class DebugToolsJavaProgramPatcherTest : BasePlatformTestCase() {

    fun testDefaultRunAndDebugNeverAccessJdkOrLoadAgent() {
        for (executorId in listOf("Run", "Debug")) {
            val state = DebugToolsGlobalSettingState()
            val parameters = NoJdkAccessParameters()
            parameters.vmParametersList.add("-Xmx512m")

            patch(executorId, state, parameters)

            assertEquals(listOf("-Xmx512m"), parameters.vmParametersList.list)
            assertNull(state.agentPath)
            assertNull(state.agentVersion)
        }
    }

    fun testAutoAttachAloneDoesNotCheckJdkOrPreloadAgent() {
        val state = DebugToolsGlobalSettingState().apply { autoAttach = true }
        val parameters = NoJdkAccessParameters()

        patch("Debug", state, parameters)

        assertTrue(parameters.vmParametersList.list.isEmpty())
        assertNull(state.agentPath)
    }

    fun testSqlPrintingPreloadsAgentWithoutCheckingJdkOrAddingHotswapOptions() {
        withAgentState { state, _ ->
            state.printSql = PrintSqlType.PRETTY
            val parameters = NoJdkAccessParameters()

            patch("Run", state, parameters)

            val args = injectedAgentArgs(parameters)
            assertEquals(PrintSqlType.PRETTY.type, args.printSql)
            assertFalse(java.lang.Boolean.parseBoolean(args.hotswap))
            assertEquals(1, parameters.vmParametersList.list.size)
        }
    }

    fun testSqlTracingPreloadsAgentWithoutCheckingJdk() {
        withAgentState { state, _ ->
            state.traceMethodDTO = TraceMethodDTO().apply {
                traceMethod = true
                traceSQL = true
            }
            val parameters = NoJdkAccessParameters()

            patch("Debug", state, parameters)

            assertEquals("true", injectedAgentArgs(parameters).traceSql)
            assertEquals(1, parameters.vmParametersList.list.size)
        }
    }

    fun testHotswapExecutorAndAutoHotswapCheckJdkAndPrepareRequiredOptions() {
        for (automatic in listOf(false, true)) {
            withAgentState { state, directory ->
                state.autoHotswap = automatic
                Files.writeString(directory.resolve("release"), "JAVA_VERSION=\"25.0.4.1\"\n")
                val parameters = JdkPathParameters(directory)

                patch(if (automatic) "Debug" else HotswapDebugExecutor.EXECUTOR_ID, state, parameters)

                assertEquals(1, parameters.pathReads)
                assertEquals("true", injectedAgentArgs(parameters).hotswap)
                assertEquals(automatic.toString(), injectedAgentArgs(parameters).autoHotswap)
                assertTrue(parameters.vmParametersList.list.contains("-XX:+AllowEnhancedClassRedefinition"))
                assertTrue(parameters.vmParametersList.list.contains("--enable-native-access=ALL-UNNAMED"))
            }
        }
    }

    fun testUnrecognizedJdkReportsErrorOnlyWhenStartingHotswap() {
        withAgentState { state, directory ->
            val parameters = JdkPathParameters(directory)

            patch(HotswapDebugExecutor.EXECUTOR_ID, state, parameters)

            assertEquals(1, parameters.pathReads)
            assertTrue(parameters.vmParametersList.list.isEmpty())
            assertNotification(DebugToolsBundle.message("error.runtime.jdk.version", directory.toString()))
        }
    }

    fun testUnsupportedHotswapJdkDoesNotInjectAgentOrChangeVmOptions() {
        withAgentState { state, directory ->
            Files.writeString(directory.resolve("release"), "JAVA_VERSION=\"23.0.2\"\n")
            val parameters = JdkPathParameters(directory)
            parameters.vmParametersList.add("-Xmx512m")

            patch(HotswapDebugExecutor.EXECUTOR_ID, state, parameters)

            assertEquals(listOf("-Xmx512m"), parameters.vmParametersList.list)
            assertNotification(DebugToolsBundle.message("error.hotswap.jdk.unsupported", "23.0.2"))
        }
    }

    fun testAppliesSqlSaveSettingsToAgentArgs() {
        val state = DebugToolsGlobalSettingState()
        state.autoSaveSql = true
        val agentArgs = AgentArgs()

        DebugToolsJavaProgramPatcher.applySqlSaveConfig(agentArgs, state)

        assertEquals("true", agentArgs.autoSaveSql)
        assertNull(agentArgs.sqlRetentionDays)
    }

    fun testAppliesBlockCommentsSettingsToAgentArgs() {
        val state = DebugToolsGlobalSettingState()
        state.compressSqlPreserveBlockComments = false
        val agentArgs = AgentArgs()

        DebugToolsJavaProgramPatcher.applyBlockCommentsConfig(agentArgs, state)

        assertEquals("false", agentArgs.compressSqlPreserveBlockComments)
    }

    fun testAppliesAutoHotswapSettingToAgentArgs() {
        val state = DebugToolsGlobalSettingState()
        state.autoHotswap = true
        val agentArgs = AgentArgs()

        DebugToolsJavaProgramPatcher.applyAutoHotswapConfig(agentArgs, state)

        assertEquals("true", agentArgs.autoHotswap)
    }

    fun testAutoHotswapRequiresStartupAgent() {
        val state = DebugToolsGlobalSettingState()
        state.autoHotswap = true

        assertTrue(DebugToolsJavaProgramPatcher.requiresStartupAgent("Default Debug", state))
    }

    fun testSqlHistoryContextUsesProjectHashAndMainClassFirst() {
        val context = DebugToolsJavaProgramPatcher.sqlHistoryContext(
            projectName = "order service",
            projectBasePath = "/Users/developer/work/order-service",
            configurationName = "Application",
            mainClassName = "com.foo.OrderApplication",
        )

        assertEquals("order service", context.projectName)
        assertEquals(DebugToolsJavaProgramPatcher.projectPathHash("/Users/developer/work/order-service"), context.projectPathHash)
        assertEquals("com.foo.OrderApplication", context.applicationName)
    }

    fun testSqlHistoryContextFallsBackToConfigurationNameWhenMainClassIsBlank() {
        val context = DebugToolsJavaProgramPatcher.sqlHistoryContext(
            projectName = "order service",
            projectBasePath = "/Users/developer/work/order-service",
            configurationName = "Application",
            mainClassName = " ",
        )

        assertEquals("Application", context.applicationName)
    }

    /** 直接执行实际参数修补入口，不依赖启动真实 IDE 运行配置。 */
    private fun patch(executorId: String, state: DebugToolsGlobalSettingState, parameters: JavaParameters) {
        val profile = object : RunProfile {
            override fun getName() = "TestApplication"
            override fun getIcon(): Icon? = null
            override fun getState(executor: Executor, environment: ExecutionEnvironment): RunProfileState? = null
        }
        DebugToolsJavaProgramPatcher().applyForConfiguration(executorId, profile, parameters, project, state)
    }

    /** agent 只用于校验注入的命令行，不执行或覆盖用户的真实 agent。 */
    private fun withAgentState(action: (DebugToolsGlobalSettingState, Path) -> Unit) {
        val directory = Files.createTempDirectory("debug-tools-patcher")
        val agentPath = Files.createFile(directory.resolve("test-agent.jar"))
        val state = DebugToolsGlobalSettingState().apply {
            agentVersion = ProjectConstants.VERSION
            this.agentPath = agentPath.toString()
        }
        try {
            action(state, directory)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    /** 校验完整注入结果，确保 SQL 分支仍能携带原有 agent 参数。 */
    private fun injectedAgentArgs(parameters: JavaParameters): AgentArgs {
        val parameter = parameters.vmParametersList.list.single { it.startsWith("-javaagent:") }
        return AgentArgs.parse(parameter.substringAfter('='))
    }

    /** 热重载才允许通过通知报告 JDK 问题。 */
    private fun assertNotification(content: String) {
        val notifications = NotificationsManager.getNotificationsManager()
            .getNotificationsOfType(Notification::class.java, project)
        assertTrue(notifications.joinToString { it.content }, notifications.any { it.content == content })
        notifications.filter { it.content == content }.forEach { it.expire() }
    }

    /** 任何 JDK 访问都立即使测试失败，防止普通运行重新引入隐式版本探测。 */
    private class NoJdkAccessParameters : JavaParameters() {
        override fun getJdkPath(): String = throw AssertionError("Unexpected JDK path lookup")
        override fun getJdk(): Sdk? = throw AssertionError("Unexpected JDK metadata lookup")
    }

    /** 用仅含 release 文件的目标 SDK 模拟 WSL JDK，禁止依赖本地 java 可执行文件。 */
    private class JdkPathParameters(private val directory: Path) : JavaParameters() {
        var pathReads = 0
        override fun getJdkPath(): String {
            pathReads++
            return directory.toString()
        }
    }
}
