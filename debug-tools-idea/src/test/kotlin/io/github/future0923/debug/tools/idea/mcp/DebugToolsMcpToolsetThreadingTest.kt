package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpInvokeResult
import io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm.AttachLocalMcpRequest
import io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm.AttachLocalMcpResult
import io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm.AttachLocalMcpService
import io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration.ExecuteDebugToolsRunConfigurationMcpResult
import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.CompileAndReloadModifiedFilesMcpResult
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations.DebugToolsRunConfigurationInfo
import io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations.ListDebugToolsRunConfigurationsMcpResult
import io.github.future0923.debug.tools.idea.mcp.tools.listattachablejvms.ListAttachableJvmsResult
import io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO
import io.github.future0923.debug.tools.idea.runner.HotswapDebugExecutor
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验 MCP Tool 通过动态 provider 注册，并用协程挂起等待目标 JVM 响应。
 */
class DebugToolsMcpToolsetThreadingTest {

    @Test
    fun `mcp provider is registered dynamically without plugin descriptor`() {
        val pluginXml = Path.of("src/main/resources/META-INF/plugin.xml").readText()
        val mcpSources = mcpSourceText()

        assertFalse(pluginXml.contains("com.intellij.mcpServer"))
        assertFalse(pluginXml.contains("<mcpServer.mcpToolset"))
        assertFalse(pluginXml.contains("<mcpServer.mcpToolsProvider"))
        assertTrue(mcpSources.contains("com.intellij.mcpServer.mcpToolsProvider"))
        assertTrue(mcpSources.contains("MCP_TOOLS_PROVIDER_CLASS"))
    }

    @Test
    fun `project resolver falls back to single open project`() {
        val mcpSources = mcpSourceText()

        assertTrue(mcpSources.contains("ProjectManager.getInstance().openProjects"))
        assertTrue(mcpSources.contains("singleOrNull()"))
    }

    @Test
    fun `invoke java method awaits future without blocking mcp call thread`() {
        val mcpSources = mcpSourceText()

        assertFalse(mcpSources.contains(".get()"))
        assertFalse(mcpSources.contains(".join()"))
        assertTrue(mcpSources.contains("COROUTINE_SUSPENDED"))
        assertTrue(mcpSources.contains(".whenComplete"))
        assertTrue(mcpSources.contains("continuation.resume"))
    }

    @Test
    fun `invoke java method returns structured result`() {
        val mcpSources = mcpSourceText()
        val result = DebugToolsMcpInvokeResult(
            success = true,
            applicationName = "demo",
            className = "demo.UserService",
            methodName = "find",
            parameterTypes = listOf("java.lang.String"),
            resultClassType = "OBJECT",
            result = "User(pid = 1)",
            throwable = null,
            offsetPath = "/result",
            traceOffsetPath = "/trace",
            durationMillis = 15L,
        )

        assertTrue(result.success)
        assertEquals("demo", result.applicationName)
        assertEquals("demo.UserService", result.className)
        assertEquals("find", result.methodName)
        assertEquals(listOf("java.lang.String"), result.parameterTypes)
        assertEquals("OBJECT", result.resultClassType)
        assertEquals("User(pid = 1)", result.result)
        assertNull(result.throwable)
        assertEquals("/result", result.offsetPath)
        assertEquals("/trace", result.traceOffsetPath)
        assertEquals(15L, result.durationMillis)
        assertTrue(mcpSources.contains("DebugToolsJsonUtils.toJsonStr(result)"))
        assertTrue(mcpSources.contains("createTextResult"))
    }

    @Test
    fun `invoke java method schema exposes all run dto options`() {
        val mcpSources = mcpSourceText()

        listOf(
            "connectionId",
            "className",
            "methodName",
            "parameterTypes",
            "argsJson",
            "headers",
            "xxlJobParam",
            "traceMethodDTO",
            "traceMethod",
            "traceMaxDepth",
            "traceMyBatis",
            "traceSQL",
            "traceSkipStartGetSetCheckBox",
            "traceBusinessPackageRegexp",
            "traceIgnorePackageRegexp",
            "methodAroundContent",
            "methodAroundName",
            "methodAroundContentIdentity",
            "classLoaderIdentity",
            "timeoutMillis",
        ).forEach { parameterName ->
            assertTrue("$parameterName should be exposed in MCP schema", mcpSources.contains("\"$parameterName\""))
        }
        assertTrue(mcpSources.contains("linkedSetOf(\"className\", \"methodName\")"))
    }

    @Test
    fun `mcp descriptions explain direct invoke and attach workflow`() {
        val mcpSources = mcpSourceText()

        assertTrue(mcpSources.contains("If a DebugTools connection is already active, call this tool directly"))
        assertTrue(mcpSources.contains("If no active connection exists, call list_attachable_jvms, then attach_local_jvm"))
        assertTrue(mcpSources.contains("When multiple active connections exist, connectionId is required"))
        assertTrue(mcpSources.contains("Discover local JVM processes before attach_local_jvm"))
        assertTrue(mcpSources.contains("Usually omit attachName"))
        assertTrue(mcpSources.contains("Generate DebugTools method argument JSON template"))
        assertTrue(mcpSources.contains("List current DebugTools connections"))
        assertTrue(mcpSources.contains("GET /allClassLoader"))
        assertTrue(mcpSources.contains("POST /classLoader/hasClass"))
        assertTrue(mcpSources.contains("invoke_java_method.classLoaderIdentity"))
        assertTrue(mcpSources.contains("DebugToolsHotswapToolset"))
        assertTrue(mcpSources.contains("Hotswap"))
        assertTrue(mcpSources.contains("Compile and Reload Modified Files"))
        assertTrue(mcpSources.contains("If exactly one loader can load the target class"))
        assertTrue(mcpSources.contains("If multiple loaders can load the target class, ask the user to choose instead of guessing"))
        assertTrue(mcpSources.contains("same argument JSON produced by the DebugTools UI"))
        assertTrue(mcpSources.contains("Use parameter names such as name and age when they are available"))
        assertTrue(mcpSources.contains("arg0 and arg1"))
        assertTrue(mcpSources.contains("type values include simple, json_entity, enum, bean, lambda, request, response, file, and class"))
        assertTrue(mcpSources.contains("call generate_method_args_template first and use its argsJson result"))
    }

    @Test
    fun `provider exposes invoke and list attachable jvms tools`() {
        val mcpSources = mcpSourceText()

        assertTrue(mcpSources.contains("createInvokeJavaMethodTool"))
        assertTrue(mcpSources.contains("createListAttachableJvmsTool"))
        assertTrue(mcpSources.contains("createAttachLocalJvmTool"))
        assertTrue(mcpSources.contains("createListDebugToolsConnectionsTool"))
        assertTrue(mcpSources.contains("createListDebugToolsRunConfigurationsTool"))
        assertTrue(mcpSources.contains("createExecuteDebugToolsRunConfigurationTool"))
        assertTrue(mcpSources.contains("createCompileAndReloadModifiedFilesTool"))
        assertTrue(mcpSources.contains("createListMethodAroundScriptsTool"))
        assertTrue(mcpSources.contains("createGetMethodAroundScriptTool"))
        assertTrue(mcpSources.contains("\"invoke_java_method\""))
        assertTrue(mcpSources.contains("\"list_attachable_jvms\""))
        assertTrue(mcpSources.contains("\"attach_local_jvm\""))
        assertTrue(mcpSources.contains("\"list_debug_tools_run_configurations\""))
        assertTrue(mcpSources.contains("\"execute_debug_tools_run_configuration\""))
        assertTrue(mcpSources.contains("\"compile_and_reload_modified_files\""))
        assertTrue(mcpSources.contains("\"list_method_around_scripts\""))
        assertTrue(mcpSources.contains("\"get_method_around_script\""))
        assertFalse(mcpSources.contains("\"list_debug_tools_classloaders\""))
    }

    @Test
    fun `hotswap tools use independent toolset category`() {
        val mcpSources = mcpSourceText()

        assertTrue(mcpSources.contains("DebugToolsMethodInvocationToolset"))
        assertTrue(mcpSources.contains("DebugToolsHotswapToolset"))
        assertTrue(mcpSources.contains("io.github.future0923.debug.tools.idea.mcp.DebugToolsHotswapToolset"))
        assertTrue(mcpSources.contains("DEBUG_TOOLS_HOTSWAP_TOOLSET_NAME"))
        assertTrue(mcpSources.contains("DEBUG_TOOLS_HOTSWAP_TOOLSET_FQN"))
    }

    @Test
    fun `hotswap run configuration tools expose structured results`() {
        val listResult = ListDebugToolsRunConfigurationsMcpResult(
            count = 1,
            configurations = listOf(
                DebugToolsRunConfigurationInfo(
                    name = "SpringBootThreeApplication",
                    typeName = "Spring Boot",
                    typeDisplayName = "Spring Boot",
                    mainClassName = "demo.SpringBootThreeApplication",
                    moduleName = "demo-module",
                )
            )
        )
        val executeResult = ExecuteDebugToolsRunConfigurationMcpResult(
            success = true,
            configurationName = "SpringBootThreeApplication",
            executorId = HotswapDebugExecutor.EXECUTOR_ID,
            autoAttachEnabled = true,
            requiresManualAttach = false,
            nextAction = "LIST_DEBUG_TOOLS_CONNECTIONS",
            expectedMainClassName = "demo.SpringBootThreeApplication",
            expectedModuleName = "demo-module",
            message = "DebugTools run configuration start requested",
            availableConfigurationNames = emptyList(),
        )

        assertEquals(1, listResult.count)
        assertEquals("SpringBootThreeApplication", listResult.configurations.single().name)
        assertEquals("demo.SpringBootThreeApplication", listResult.configurations.single().mainClassName)
        assertTrue(executeResult.success)
        assertEquals(HotswapDebugExecutor.EXECUTOR_ID, executeResult.executorId)
        assertTrue(executeResult.autoAttachEnabled)
        assertFalse(executeResult.requiresManualAttach)
        assertEquals("LIST_DEBUG_TOOLS_CONNECTIONS", executeResult.nextAction)
        assertEquals("demo.SpringBootThreeApplication", executeResult.expectedMainClassName)
    }

    @Test
    fun `compile and reload modified files tool is exposed in hotswap toolset`() {
        val mcpSources = mcpSourceText()
        val result = CompileAndReloadModifiedFilesMcpResult(
            success = true,
            sessionName = "DemoApplication",
            compileBeforeReload = true,
            message = "Compile and reload modified files requested",
            availableSessionNames = emptyList(),
        )

        assertTrue(result.success)
        assertEquals("DemoApplication", result.sessionName)
        assertTrue(result.compileBeforeReload)
        assertTrue(result.availableSessionNames.isEmpty())
        assertTrue(mcpSources.contains("CompileAndReloadModifiedFilesMcpResult"))
        assertTrue(mcpSources.contains("compile_and_reload_modified_files"))
        assertTrue(mcpSources.contains("DEBUG_TOOLS_HOTSWAP_TOOLSET_NAME"))
        assertTrue(mcpSources.contains("\"compileBeforeReload\""))
        assertTrue(mcpSources.contains("\"sessionName\""))
        assertTrue(mcpSources.contains("HotSwapUI.getInstance(project)"))
        assertTrue(mcpSources.contains("reloadChangedClasses"))
        assertTrue(mcpSources.contains("IDEA Java Debugger HotSwap"))
        assertTrue(mcpSources.contains("not based on VCS/git modified files"))
        assertTrue(mcpSources.contains("multiple attached Java debugger sessions"))
    }

    @Test
    fun `list attachable jvms returns structured jvm descriptors`() {
        val mcpSources = mcpSourceText()
        val result = ListAttachableJvmsResult(
            count = 1,
            jvms = listOf(
                VirtualMachineDescriptorDTO(
                    pid = "1001",
                    displayName = "demo.Application",
                    attachName = "demo.Application",
                    configurationName = "Demo",
                    moduleName = "demo-module",
                    projectName = "debug-tools",
                )
            ),
        )

        assertEquals(1, result.count)
        assertEquals("1001", result.jvms.single().pid)
        assertEquals("demo.Application", result.jvms.single().displayName)
        assertEquals("Demo", result.jvms.single().configurationName)
        assertTrue(mcpSources.contains("DebugToolsAttachUtils.vmList(project)"))
        assertTrue(mcpSources.contains("ListAttachableJvmsResult"))
    }

    @Test
    fun `attach local jvm request resolves attach name from listed pid`() {
        val mcpSources = mcpSourceText()
        val target = AttachLocalMcpService.resolveAttachTarget(
            request = AttachLocalMcpRequest(pid = "1001", attachName = null),
            descriptors = listOf(
                VirtualMachineDescriptorDTO(
                    pid = "1001",
                    displayName = "demo.Application",
                    attachName = "demo.Application",
                )
            ),
        )

        assertEquals("1001", target.pid)
        assertEquals("demo.Application", target.attachName)
        assertTrue(mcpSources.contains("DebugToolsAttachUtils.attachLocal("))
        assertTrue(mcpSources.contains("waitForConnectionMillis"))
        val result = AttachLocalMcpResult(
            success = true,
            pid = "1001",
            attachName = "demo.Application",
            message = "Attach requested and connection established",
            connectionId = "local:demo.Application:1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22222,
        )
        assertEquals("local:demo.Application:1001", result.connectionId)
        assertEquals("127.0.0.1", result.host)
        assertTrue(mcpSources.contains("AttachLocalMcpResult"))
    }

    @Test
    fun `mcp schemas expose optional project path for ambiguous project recovery`() {
        val mcpSources = mcpSourceText()

        listOf(
            "list_debug_tools_connections",
            "list_attachable_jvms",
            "attach_local_jvm",
            "generate_method_args_template",
            "invoke_java_method",
            "list_debug_tools_run_configurations",
            "execute_debug_tools_run_configuration",
            "compile_and_reload_modified_files",
        ).forEach { toolName ->
            assertTrue("$toolName should be present", mcpSources.contains("\"$toolName\""))
        }
        assertTrue(mcpSources.contains("\"projectPath\""))
        assertTrue(mcpSources.contains("Optional IntelliJ project path"))
    }

    private fun mcpSourceText(): String {
        return mcpSourceFiles(Path.of("src/main/kotlin/io/github/future0923/debug/tools/idea/mcp"))
            .sortedBy { it.toString() }
            .joinToString(separator = "\n") { it.readText() }
    }

    private fun mcpSourceFiles(directory: Path): List<Path> {
        return directory.listDirectoryEntries().flatMap { path ->
            when {
                path.isRegularFile() && path.toString().endsWith(".kt") -> listOf(path)
                path.toFile().isDirectory -> mcpSourceFiles(path)
                else -> emptyList()
            }
        }
    }
}
