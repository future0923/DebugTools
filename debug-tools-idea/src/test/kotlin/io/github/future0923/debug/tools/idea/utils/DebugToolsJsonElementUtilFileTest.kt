package io.github.future0923.debug.tools.idea.utils

import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.common.enums.RunContentType
import io.github.future0923.debug.tools.idea.setting.GenParamType

/**
 * 校验文件参数默认生成空路径，便于继续用文件选择器填充。
 */
class DebugToolsJsonElementUtilFileTest : BasePlatformTestCase() {

    fun testMultipartFileGeneratesEmptyFileContent() {
        myFixture.addFileToProject(
            "org/springframework/web/multipart/MultipartFile.java",
            """
                package org.springframework.web.multipart;

                public interface MultipartFile {
                }
            """.trimIndent(),
        )
        val file = myFixture.configureByText(
            "Demo.java",
            """
                package demo;

                import org.springframework.web.multipart.MultipartFile;

                class Demo {
                    void invoke(MultipartFile file) {
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val method = file.classes.first { it.name == "Demo" }.methods.single()

        val jsonObject = DebugToolsJsonElementUtil.toParamNameListNew(method.parameterList, GenParamType.ALL)
        val fileContent = jsonObject.getObj("file", null) as io.github.future0923.debug.tools.base.hutool.json.JSONObject

        assertEquals(
            "",
            DebugToolsJsonElementUtil.toJson(
                method.parameterList.parameters.single().type,
                GenParamType.ALL,
                DebugToolsJsonElementUtil.DeepHolder(),
            ),
        )
        assertEquals(RunContentType.FILE.type, fileContent.getObj("type", null))
        assertEquals("", fileContent.getObj("content", null))
    }

    fun testClassParameterGeneratesEmptyClassNameContent() {
        val file = myFixture.configureByText(
            "Demo.java",
            """
                package demo;

                class Demo {
                    void invoke(Class<?> clazz) {
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val method = file.classes.first { it.name == "Demo" }.methods.single()

        val jsonObject = DebugToolsJsonElementUtil.toParamNameListNew(method.parameterList, GenParamType.ALL)
        val classContent = jsonObject.getObj("clazz", null) as io.github.future0923.debug.tools.base.hutool.json.JSONObject

        assertEquals(
            "",
            DebugToolsJsonElementUtil.toJson(
                method.parameterList.parameters.single().type,
                GenParamType.ALL,
                DebugToolsJsonElementUtil.DeepHolder(),
            ),
        )
        assertEquals(RunContentType.CLASS.type, classContent.getObj("type", null))
        assertEquals("", classContent.getObj("content", null))
    }
}
