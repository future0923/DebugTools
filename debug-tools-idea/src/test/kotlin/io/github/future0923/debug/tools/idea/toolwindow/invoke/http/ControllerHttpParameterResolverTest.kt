package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * 校验 HTTP 模式按 Spring 参数语义拆分 Path/Query/Header/Body。
 */
class ControllerHttpParameterResolverTest : BasePlatformTestCase() {

    fun testResolvesSpringHttpParametersByUsage() {
        val method = (myFixture.configureByText(
            "DemoController.java",
            """
                package demo;

                import org.springframework.web.bind.annotation.*;

                @RestController
                class DemoController {
                    @PostMapping("/demo/{id}")
                    String hello(
                            @PathVariable Long id,
                            @RequestParam("dry_run") Boolean dryRun,
                            @RequestHeader("X-Trace-Id") String traceId,
                            @RequestBody Request req) {
                        return null;
                    }
                }

                class Request {
                    public String name;
                }
            """.trimIndent(),
        ) as PsiJavaFile).classes.first { it.name == "DemoController" }.methods.single()

        val parameters = ControllerHttpParameterResolver.resolve(method)

        assertEquals(listOf(HttpInputParameter("id", "id")), parameters.path)
        assertEquals(listOf(HttpInputParameter("dryRun", "dry_run")), parameters.query)
        assertEquals(listOf(HttpInputParameter("traceId", "X-Trace-Id")), parameters.header)
        assertEquals(HttpInputParameter("req", "req"), parameters.body)
    }

    fun testResolvesMultipartRequestParamsAsFormDataBody() {
        val method = (myFixture.configureByText(
            "UploadController.java",
            """
                package demo;

                import org.springframework.http.MediaType;
                import org.springframework.web.bind.annotation.*;
                import org.springframework.web.multipart.MultipartFile;

                @RestController
                class UploadController {
                    @PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
                    String upload(
                            @RequestParam String username,
                            @RequestParam Integer age,
                            @RequestParam MultipartFile file) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile).classes.first { it.name == "UploadController" }.methods.single()

        val parameters = ControllerHttpParameterResolver.resolve(method)

        assertTrue(parameters.query.isEmpty())
        assertNull(parameters.body)
        assertEquals(
            listOf(
                HttpInputParameter("username", "username"),
                HttpInputParameter("age", "age"),
                HttpInputParameter("file", "file", HttpFormDataValueType.FILE),
            ),
            parameters.formData,
        )
    }

    fun testPlainPostRequestParamsStayQueryWhenConsumesMissing() {
        val method = (myFixture.configureByText(
            "SearchController.java",
            """
                package demo;

                import org.springframework.web.bind.annotation.*;

                @RestController
                class SearchController {
                    @PostMapping("/search")
                    String search(@RequestParam String keyword, @RequestParam Integer page) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile).classes.first { it.name == "SearchController" }.methods.single()

        val parameters = ControllerHttpParameterResolver.resolve(method)

        assertEquals(
            listOf(
                HttpInputParameter("keyword", "keyword"),
                HttpInputParameter("page", "page"),
            ),
            parameters.query,
        )
        assertTrue(parameters.formData.isEmpty())
        assertTrue(parameters.urlencoded.isEmpty())
        assertNull(parameters.body)
    }

    fun testResolvesUrlencodedConsumesRequestParamsAsUrlencodedBody() {
        val method = (myFixture.configureByText(
            "LoginController.java",
            """
                package demo;

                import org.springframework.http.MediaType;
                import org.springframework.web.bind.annotation.*;

                @RestController
                class LoginController {
                    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                    String login(@RequestParam String username, @RequestParam String password) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile).classes.first { it.name == "LoginController" }.methods.single()

        val parameters = ControllerHttpParameterResolver.resolve(method)

        assertTrue(parameters.query.isEmpty())
        assertTrue(parameters.formData.isEmpty())
        assertEquals(
            listOf(
                HttpInputParameter("username", "username"),
                HttpInputParameter("password", "password"),
            ),
            parameters.urlencoded,
        )

        val input = ControllerHttpParameterResolver.inputFromDebugToolsParamJson(
            parameters,
            """
                {
                  "username": {"type": "simple", "content": "future"},
                  "password": {"type": "simple", "content": "secret"}
                }
            """.trimIndent(),
        )
        assertEquals(ControllerHttpBodyMode.URLENCODED, input.body.mode)
        assertEquals(mapOf("username" to "future", "password" to "secret"), input.body.form)
    }

    fun testClassLevelUrlencodedConsumesAppliesToRequestParams() {
        val method = (myFixture.configureByText(
            "LoginController.java",
            """
                package demo;

                import org.springframework.http.MediaType;
                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping(path = "/auth", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                class LoginController {
                    @PostMapping("/login")
                    String login(@RequestParam String username) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile).classes.first { it.name == "LoginController" }.methods.single()

        val parameters = ControllerHttpParameterResolver.resolve(method)

        assertTrue(parameters.query.isEmpty())
        assertEquals(listOf(HttpInputParameter("username", "username")), parameters.urlencoded)
    }

    fun testMethodConsumesOverridesClassLevelConsumes() {
        val method = (myFixture.configureByText(
            "UploadController.java",
            """
                package demo;

                import org.springframework.http.MediaType;
                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping(path = "/api", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
                class UploadController {
                    @PostMapping(path = "/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                    String token(@RequestParam String username) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile).classes.first { it.name == "UploadController" }.methods.single()

        val parameters = ControllerHttpParameterResolver.resolve(method)

        assertTrue(parameters.formData.isEmpty())
        assertEquals(listOf(HttpInputParameter("username", "username")), parameters.urlencoded)
    }

    fun testMultipartFileRequestParamUsesFormDataWithoutConsumes() {
        val method = (myFixture.configureByText(
            "UploadController.java",
            """
                package demo;

                import org.springframework.web.bind.annotation.*;
                import org.springframework.web.multipart.MultipartFile;

                @RestController
                class UploadController {
                    @PostMapping("/upload")
                    String upload(@RequestParam MultipartFile file) {
                        return null;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile).classes.first { it.name == "UploadController" }.methods.single()

        val parameters = ControllerHttpParameterResolver.resolve(method)

        assertTrue(parameters.query.isEmpty())
        assertEquals(
            listOf(HttpInputParameter("file", "file", HttpFormDataValueType.FILE)),
            parameters.formData,
        )
    }
}
