package io.github.future0923.debug.tools.idea.completion

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * 校验参数 JSON 路径能正确映射回 Java 字段。
 */
class DebugToolsJsonPsiTypeResolverTest : BasePlatformTestCase() {

    fun testResolvesFieldInsideListElementContent() {
        val parameterList = createMethodParameterList()

        val field = DebugToolsJsonPsiTypeResolver.resolveNestedField(
            parameterList,
            "request",
            listOf("performanceDTOList", "dealBusinessId"),
        )

        assertNotNull(field)
        assertEquals("dealBusinessId", field!!.name)
        assertEquals("PerformanceDTO", field.containingClass?.name)
    }

    fun testResolvesFieldInsideArrayElementContent() {
        val parameterList = createMethodParameterList()

        val field = DebugToolsJsonPsiTypeResolver.resolveNestedField(
            parameterList,
            "request",
            listOf("performanceDTOArray", "dealBusinessId"),
        )

        assertNotNull(field)
        assertEquals("dealBusinessId", field!!.name)
        assertEquals("PerformanceDTO", field.containingClass?.name)
    }

    fun testRecordComponentParamDocIsUsedAsFieldSummary() {
        val file = myFixture.configureByText(
            "RecordDemo.java",
            """
                package demo;

                class RecordDemo {
                    void invoke(TestMethodQueryParam queryParam) {
                    }
                }

                /**
                 * 测试方法 查询参数。
                 *
                 * @param interval 间隔天数，表示查询最近多少天的任务（默认值为 2）
                 */
                record TestMethodQueryParam(Integer interval) {
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val demoClass = file.classes.first { it.name == "RecordDemo" }

        val field = DebugToolsJsonPsiTypeResolver.resolveNestedField(
            demoClass.methods.single().parameterList,
            "queryParam",
            listOf("interval"),
        )

        assertNotNull(field)
        assertEquals("间隔天数，表示查询最近多少天的任务（默认值为 2）", DebugToolsJsonDocUtil.javaDocSummary(field!!))
    }

    /**
     * 构造带集合和数组字段的最小 Java PSI，模拟参数 JSON 中 content 的嵌套路径。
     */
    private fun createMethodParameterList() = createDemoClass().methods.single().parameterList

    private fun createDemoClass(): PsiClass {
        val file = myFixture.configureByText(
            "Demo.java",
            """
                package demo;

                import java.util.List;

                class Demo {
                    void invoke(Request request) {
                    }
                }

                class Request {
                    private List<PerformanceDTO> performanceDTOList;
                    private PerformanceDTO[] performanceDTOArray;
                }

                class PerformanceDTO {
                    /**
                     * 成交业务 ID
                     */
                    private Long dealBusinessId;
                }
            """.trimIndent(),
        ) as PsiJavaFile
        return file.classes.first { it.name == "Demo" }
    }
}
