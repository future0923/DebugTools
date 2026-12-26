package io.github.future0923.debug.tools.idea.mcp

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate.GenerateMethodArgsTemplateMcpRequest
import io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate.GenerateMethodArgsTemplateMcpResult
import io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate.GenerateMethodArgsTemplateMcpService
import io.github.future0923.debug.tools.idea.setting.GenParamType
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import kotlin.io.path.readText

class GenerateMethodArgsTemplateMcpServiceTest : BasePlatformTestCase() {

    fun testGeneratesTemplateFromClassAndMethodParameterNames() {
        myFixture.addFileToProject(
            "demo/TestController.java",
            """
                package demo;

                public class TestController {
                    public java.lang.String test(java.lang.String name, java.lang.Integer age) {
                        return name + age;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile

        val result = GenerateMethodArgsTemplateMcpService.generate(
            project,
            GenerateMethodArgsTemplateMcpRequest(
                className = "demo.TestController",
                methodName = "test",
                parameterTypes = listOf("java.lang.String", "java.lang.Integer"),
                genParamType = GenParamType.ALL.name,
            )
        )

        assertTrue(result.success)
        assertEquals("demo.TestController", result.className)
        assertEquals("test", result.methodName)
        assertEquals(listOf("name", "age"), result.parameterNames)
        assertEquals(listOf("java.lang.String", "java.lang.Integer"), result.parameterTypes)
        val args = DebugToolsJsonUtils.toRunContentDTOMap(result.argsJson)
        assertTrue(args.containsKey("name"))
        assertTrue(args.containsKey("age"))
        assertNotNull(args["name"]!!.type)
        assertNotNull(args["age"]!!.type)
        assertNull(result.errorMessage)
    }

    fun testRequiresParameterTypesForOverloadedMethods() {
        myFixture.addFileToProject(
            "demo/TestController.java",
            """
                package demo;

                public class TestController {
                    public String test(String name) { return name; }
                    public String test(Integer age) { return String.valueOf(age); }
                }
            """.trimIndent(),
        ) as PsiJavaFile

        val result = GenerateMethodArgsTemplateMcpService.generate(
            project,
            GenerateMethodArgsTemplateMcpRequest(
                className = "demo.TestController",
                methodName = "test",
            )
        )

        assertFalse(result.success)
        assertTrue(result.errorMessage!!.contains("parameterTypes"))
    }

    fun testGeneratesTemplateFromBackgroundThread() {
        myFixture.addFileToProject(
            "demo/BackgroundController.java",
            """
                package demo;

                public class BackgroundController {
                    public java.lang.String test(java.lang.String name) {
                        return name;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile

        val result = ApplicationManager.getApplication().executeOnPooledThread(
            Callable<GenerateMethodArgsTemplateMcpResult> {
                GenerateMethodArgsTemplateMcpService.generate(
                    project,
                    GenerateMethodArgsTemplateMcpRequest(
                        className = "demo.BackgroundController",
                        methodName = "test",
                        genParamType = GenParamType.ALL.name,
                    )
                )
            }
        ).get(10, TimeUnit.SECONDS)

        assertTrue(result.errorMessage.orEmpty(), result.success)
        assertEquals(listOf("name"), result.parameterNames)
        assertTrue(result.argsJson.contains("\"name\""))
    }

    fun testMcpTemplateGenerationDoesNotEvaluateMethodParameterListOutsideReadAction() {
        val source = Path.of(
            "src/main/kotlin/io/github/future0923/debug/tools/idea/mcp/tools/generatemethodargstemplate/GenerateMethodArgsTemplateMcpService.kt"
        ).readText()
        val generateBody = source.substringAfter("fun generate(")
            .substringBefore("    private fun resolveGenParamType")

        assertFalse(
            "method.parameterList must not be evaluated as a getJsonText argument before entering read action",
            generateBody.contains("getJsonText(method.parameterList")
        )
    }
}
