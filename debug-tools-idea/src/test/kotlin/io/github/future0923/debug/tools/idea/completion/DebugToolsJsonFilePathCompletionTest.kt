package io.github.future0923.debug.tools.idea.completion

import com.intellij.json.psi.JsonObject
import com.intellij.codeInsight.lookup.LookupElementPresentation
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.ui.editor.MainJsonEditor

/**
 * 校验参数 JSON 中的文件路径补全入口。
 */
class DebugToolsJsonFilePathCompletionTest : BasePlatformTestCase() {

    fun testFilePathCompletionCanBeMatchedByFileKeyword() {
        val lookupElement = DebugToolsJsonFilePathCompletion.lookupElement()

        assertTrue(lookupElement.allLookupStrings.contains("file"))
        assertTrue(lookupElement.allLookupStrings.contains("path"))
        assertTrue(lookupElement.allLookupStrings.contains(DebugToolsJsonFilePathCompletion.lookupString()))
    }

    fun testJsonEntityFileFieldSuggestsFilePathCompletion() {
        val javaFile = myFixture.configureByText(
            "Demo.java",
            """
                package demo;

                import java.io.File;

                class Demo {
                    void invoke(DTO dto) {
                    }
                }

                class DTO {
                    private File file;
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val parameterList = javaFile.classes.first { it.name == "Demo" }.methods.single().parameterList
        val jsonFile = myFixture.configureByText(
            MainJsonEditor.FILE_NAME,
            """
                {
                    "dto": {
                        "type": "json_entity",
                        "content": {
                            "file": "<caret>"
                        }
                    }
                }
            """.trimIndent(),
        )
        val fieldType = DebugToolsJsonPsiTypeResolver.resolveContentValueType(
            parameterList,
            JsonCompletionContext.ContentValue(
                requireNotNull((jsonFile.firstChild as? JsonObject)?.findProperty("dto")),
                listOf("file"),
            ),
        )
        assertEquals("File", fieldType?.presentableText)
        val position = requireNotNull(jsonFile.findElementAt(myFixture.editor.caretModel.offset - 1))
        val context = DebugToolsJsonCompletionContextResolver.resolve(position)
        assertTrue("context=$context", context is JsonCompletionContext.ContentValue)
        val contentValueContext = context as JsonCompletionContext.ContentValue
        assertEquals(listOf("file"), contentValueContext.valuePath)
        val actualFieldType = DebugToolsJsonPsiTypeResolver.resolveContentValueType(parameterList, contentValueContext)
        assertEquals("File", actualFieldType?.presentableText)

        val lookupElements = DebugToolsJsonCompletionUtil.resolveLookupElements(position, parameterList)
        val lookupStrings = lookupElements.flatMap { it.allLookupStrings }

        assertTrue("lookupStrings=$lookupStrings", lookupStrings.contains("file"))
        assertTrue("lookupStrings=$lookupStrings", lookupStrings.contains(DebugToolsJsonFilePathCompletion.lookupString()))
    }

    fun testJsonEntityMultipartFileFieldSuggestsFilePathCompletion() {
        myFixture.addFileToProject(
            "org/springframework/web/multipart/MultipartFile.java",
            """
                package org.springframework.web.multipart;

                public interface MultipartFile {
                }
            """.trimIndent(),
        )
        val javaFile = myFixture.configureByText(
            "Demo.java",
            """
                package demo;

                import org.springframework.web.multipart.MultipartFile;

                class Demo {
                    void invoke(DTO dto) {
                    }
                }

                class DTO {
                    private MultipartFile file;
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val parameterList = javaFile.classes.first { it.name == "Demo" }.methods.single().parameterList
        val jsonFile = myFixture.configureByText(
            MainJsonEditor.FILE_NAME,
            """
                {
                    "dto": {
                        "type": "json_entity",
                        "content": {
                            "file": "<caret>"
                        }
                    }
                }
            """.trimIndent(),
        )
        val position = requireNotNull(jsonFile.findElementAt(myFixture.editor.caretModel.offset - 1))

        val lookupElements = DebugToolsJsonCompletionUtil.resolveLookupElements(position, parameterList)
        val lookupStrings = lookupElements.flatMap { it.allLookupStrings }

        assertTrue("lookupStrings=$lookupStrings", lookupStrings.contains("file"))
        assertTrue("lookupStrings=$lookupStrings", lookupStrings.contains(DebugToolsJsonFilePathCompletion.lookupString()))
    }

    fun testClassContentSuggestsProjectClassName() {
        myFixture.addFileToProject(
            "demo/UserDTO.java",
            """
                package demo;

                public class UserDTO {
                }
            """.trimIndent(),
        )
        val javaFile = myFixture.configureByText(
            "Demo.java",
            """
                package demo;

                class Demo {
                    void invoke(Class<?> clazz) {
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val parameterList = javaFile.classes.first { it.name == "Demo" }.methods.single().parameterList
        val jsonFile = myFixture.configureByText(
            MainJsonEditor.FILE_NAME,
            """
                {
                    "clazz": {
                        "type": "class",
                        "content": "<caret>"
                    }
                }
            """.trimIndent(),
        )
        val position = requireNotNull(jsonFile.findElementAt(myFixture.editor.caretModel.offset - 1))
        val context = DebugToolsJsonCompletionContextResolver.resolve(position)
        assertTrue("context=$context", context is JsonCompletionContext.ContentValue)
        val classType = DebugToolsJsonPsiTypeResolver.resolveContentValueType(
            parameterList,
            context as JsonCompletionContext.ContentValue,
        )
        assertEquals("Class<?>", classType?.presentableText)

        val userClass = JavaPsiFacade.getInstance(project).findClass(
            "demo.UserDTO",
            GlobalSearchScope.allScope(project),
        )
        assertNotNull(userClass)
        val emptyPrefixLookupElements = DebugToolsJsonLookupFactory.ClassValueCompletionProvider.lookupElements(
            sequenceOf(userClass!!),
            "",
        )
        assertTrue("emptyPrefixLookupElements=$emptyPrefixLookupElements", emptyPrefixLookupElements.isEmpty())

        val lookupElements = DebugToolsJsonLookupFactory.ClassValueCompletionProvider.lookupElements(
            sequenceOf(userClass),
            "Us",
        )
        val lookupStrings = lookupElements.flatMap { it.allLookupStrings }
        val presentation = LookupElementPresentation()
        lookupElements.single().renderElement(presentation)

        assertEquals("demo.UserDTO", lookupElements.single().lookupString)
        assertEquals("UserDTO", presentation.itemText)
        assertEquals("demo", presentation.typeText)
        assertTrue("lookupStrings=$lookupStrings", lookupStrings.contains("demo.UserDTO"))
        assertTrue("lookupStrings=$lookupStrings", lookupStrings.contains("UserDTO"))
    }

    fun testJsonEntityClassFieldSuggestsProjectClassName() {
        myFixture.addFileToProject(
            "demo/UserDTO.java",
            """
                package demo;

                public class UserDTO {
                }
            """.trimIndent(),
        )
        val javaFile = myFixture.configureByText(
            "Demo.java",
            """
                package demo;

                class Demo {
                    void invoke(DTO dto) {
                    }
                }

                class DTO {
                    private Class<?> clazz;
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val parameterList = javaFile.classes.first { it.name == "Demo" }.methods.single().parameterList
        val jsonFile = myFixture.configureByText(
            MainJsonEditor.FILE_NAME,
            """
                {
                    "dto": {
                        "type": "json_entity",
                        "content": {
                            "clazz": "<caret>"
                        }
                    }
                }
            """.trimIndent(),
        )
        val position = requireNotNull(jsonFile.findElementAt(myFixture.editor.caretModel.offset - 1))
        val context = DebugToolsJsonCompletionContextResolver.resolve(position)
        assertTrue("context=$context", context is JsonCompletionContext.ContentValue)
        val classType = DebugToolsJsonPsiTypeResolver.resolveContentValueType(
            parameterList,
            context as JsonCompletionContext.ContentValue,
        )
        assertEquals("Class<?>", classType?.presentableText)

        val userClass = JavaPsiFacade.getInstance(project).findClass(
            "demo.UserDTO",
            GlobalSearchScope.allScope(project),
        )
        assertNotNull(userClass)
        val lookupElements = DebugToolsJsonLookupFactory.ClassValueCompletionProvider.lookupElements(
            sequenceOf(userClass!!),
            "Us",
        )
        val lookupStrings = lookupElements.flatMap { it.allLookupStrings }
        val presentation = LookupElementPresentation()
        lookupElements.single().renderElement(presentation)

        assertEquals("demo.UserDTO", lookupElements.single().lookupString)
        assertEquals("UserDTO", presentation.itemText)
        assertEquals("demo", presentation.typeText)
        assertTrue("lookupStrings=$lookupStrings", lookupStrings.contains("demo.UserDTO"))
        assertTrue("lookupStrings=$lookupStrings", lookupStrings.contains("UserDTO"))
    }
}
