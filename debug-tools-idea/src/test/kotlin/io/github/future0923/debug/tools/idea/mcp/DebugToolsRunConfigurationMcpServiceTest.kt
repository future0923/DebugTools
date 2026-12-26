package io.github.future0923.debug.tools.idea.mcp

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration.ExecuteDebugToolsRunConfigurationMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration.ExecuteDebugToolsRunConfigurationMcpService
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations.DebugToolsRunConfigurationInfo
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations.ListDebugToolsRunConfigurationsMcpRequest
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations.ListDebugToolsRunConfigurationsMcpSchema
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations.ListDebugToolsRunConfigurationsMcpService
import io.github.future0923.debug.tools.idea.runner.HotswapDebugExecutor
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState

class DebugToolsRunConfigurationMcpServiceTest : BasePlatformTestCase() {

    fun testExecuteSchemaRequiresConfigurationName() {
        val mcpSources = mcpSourceText()

        assertEquals(linkedSetOf("configurationName"), ExecuteDebugToolsRunConfigurationMcpSchema.requiredProperties)
        assertTrue(ExecuteDebugToolsRunConfigurationMcpSchema.INPUT_SCHEMA_JSON.contains("\"configurationName\""))
        assertTrue(ExecuteDebugToolsRunConfigurationMcpSchema.INPUT_SCHEMA_JSON.contains("\"projectPath\""))
        assertTrue(mcpSources.contains("requiredStringValue(\"configurationName\")"))
    }

    fun testListSchemaExposesOptionalProjectPathAndFilters() {
        assertTrue(ListDebugToolsRunConfigurationsMcpSchema.INPUT_SCHEMA_JSON.contains("\"projectPath\""))
        assertTrue(ListDebugToolsRunConfigurationsMcpSchema.INPUT_SCHEMA_JSON.contains("\"moduleName\""))
        assertTrue(ListDebugToolsRunConfigurationsMcpSchema.INPUT_SCHEMA_JSON.contains("\"mainClassNameContains\""))
        assertTrue(ListDebugToolsRunConfigurationsMcpSchema.INPUT_SCHEMA_JSON.contains("\"typeDisplayName\""))
    }

    fun testListReturnsRunManagerConfigurationsWithoutHotswapFiltering() {
        val result = ListDebugToolsRunConfigurationsMcpService.fromConfigurationInfos(
            listOf(
                DebugToolsRunConfigurationInfo(
                    name = "Plain Application",
                    typeName = "Application",
                    typeDisplayName = "Application",
                    mainClassName = "demo.PlainApplication",
                    moduleName = "demo-module",
                )
            )
        )

        assertEquals(1, result.count)
        assertEquals("Plain Application", result.configurations.single().name)
    }

    fun testListFiltersRunManagerConfigurationsByOptionalRequestFields() {
        val result = ListDebugToolsRunConfigurationsMcpService.fromConfigurationInfos(
            configurations = listOf(
                DebugToolsRunConfigurationInfo(
                    name = "SpringBootThreeApplication",
                    typeName = "Spring Boot Application",
                    typeDisplayName = "Spring Boot",
                    mainClassName = "io.github.demo.SpringBootThreeApplication",
                    moduleName = "debug-tools-test-spring-boot-three",
                ),
                DebugToolsRunConfigurationInfo(
                    name = "SpringBootMybatis",
                    typeName = "Spring Boot Application",
                    typeDisplayName = "Spring Boot",
                    mainClassName = "io.github.demo.SpringBootMybatis",
                    moduleName = "debug-tools-test-spring-boot-mybatis",
                ),
                DebugToolsRunConfigurationInfo(
                    name = "Plain Application",
                    typeName = "Application",
                    typeDisplayName = "Application",
                    mainClassName = "demo.PlainApplication",
                    moduleName = "demo-module",
                ),
            ),
            request = ListDebugToolsRunConfigurationsMcpRequest(
                moduleName = "debug-tools-test-spring-boot-three",
                mainClassNameContains = "SpringBootThree",
                typeDisplayName = "Spring Boot",
            ),
        )

        assertEquals(1, result.count)
        assertEquals("SpringBootThreeApplication", result.configurations.single().name)
    }

    fun testExecuteMissingConfigurationReturnsAvailableNames() {
        val result = ExecuteDebugToolsRunConfigurationMcpService.missingConfigurationResult(
            configurationName = "Missing",
            availableConfigurationNames = listOf("SpringBootThreeApplication"),
        )

        assertFalse(result.success)
        assertEquals("Missing", result.configurationName)
        assertEquals(HotswapDebugExecutor.EXECUTOR_ID, result.executorId)
        assertEquals(listOf("SpringBootThreeApplication"), result.availableConfigurationNames)
        assertTrue(result.message.contains("Run configuration not found"))
    }

    fun testExecuteUnsupportedRunnerUsesHotswapExecutorId() {
        val result = ExecuteDebugToolsRunConfigurationMcpService.unsupportedRunnerResult("Gradle Task")

        assertFalse(result.success)
        assertEquals("Gradle Task", result.configurationName)
        assertEquals(HotswapDebugExecutor.EXECUTOR_ID, result.executorId)
        assertTrue(result.message.contains("does not support DebugTools Hotswap"))
    }

    fun testExecuteSuccessIncludesCurrentAutoAttachSetting() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val original = settingState.autoAttach
        try {
            settingState.autoAttach = true

            val result = ExecuteDebugToolsRunConfigurationMcpService.successResult("SpringBootThreeApplication")

            assertTrue(result.success)
            assertEquals("SpringBootThreeApplication", result.configurationName)
            assertEquals(HotswapDebugExecutor.EXECUTOR_ID, result.executorId)
            assertTrue(result.autoAttachEnabled)
            assertTrue(result.message.contains("start requested"))
            assertFalse(result.requiresManualAttach)
            assertEquals("LIST_DEBUG_TOOLS_CONNECTIONS", result.nextAction)
        } finally {
            settingState.autoAttach = original
        }
    }

    fun testExecuteSuccessRecommendsAttachWhenAutoAttachDisabled() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val original = settingState.autoAttach
        try {
            settingState.autoAttach = false

            val result = ExecuteDebugToolsRunConfigurationMcpService.successResult(
                configurationName = "SpringBootThreeApplication",
                mainClassName = "io.github.demo.SpringBootThreeApplication",
                moduleName = "debug-tools-test-spring-boot-three",
            )

            assertTrue(result.success)
            assertFalse(result.autoAttachEnabled)
            assertTrue(result.requiresManualAttach)
            assertEquals("LIST_ATTACHABLE_JVMS", result.nextAction)
            assertEquals("io.github.demo.SpringBootThreeApplication", result.expectedMainClassName)
            assertEquals("debug-tools-test-spring-boot-three", result.expectedModuleName)
        } finally {
            settingState.autoAttach = original
        }
    }

    private fun mcpSourceText(): String {
        return java.nio.file.Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/mcp")
            .toFile()
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .joinToString(separator = "\n") { it.readText() }
    }
}
