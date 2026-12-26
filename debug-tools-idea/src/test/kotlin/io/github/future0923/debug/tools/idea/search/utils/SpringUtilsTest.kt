package io.github.future0923.debug.tools.idea.search.utils

import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState

/**
 * 校验 Spring 组合注解声明的类级路径能够参与 HTTP URL 搜索。
 */
class SpringUtilsTest : BasePlatformTestCase() {

    private var originalSearchLibrary = true

    override fun setUp() {
        super.setUp()
        originalSearchLibrary = DebugToolsGlobalSettingState.getInstance().searchLibrary
        DebugToolsGlobalSettingState.getInstance().searchLibrary = false
    }

    override fun tearDown() {
        try {
            DebugToolsGlobalSettingState.getInstance().searchLibrary = originalSearchLibrary
        } finally {
            super.tearDown()
        }
    }

    fun testCombinesClassLevelComposedRequestMappingWithMethodPath() {
        addSpringAnnotationStubs()
        val file = myFixture.configureByText(
            "FlowController.java",
            """
                package demo;

                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;
                import org.springframework.core.annotation.AliasFor;
                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;

                @Target(ElementType.TYPE)
                @Retention(RetentionPolicy.RUNTIME)
                @RestController
                @RequestMapping
                @interface RestController_V1 {
                    @AliasFor(annotation = RequestMapping.class, attribute = "value")
                    String[] value() default {};

                    @AliasFor(annotation = RequestMapping.class, attribute = "path")
                    String[] path() default {};
                }

                @RestController_V1("/flow")
                class FlowController {
                    @GetMapping("{flowId}/jobs")
                    public void getJobsInFlow() {
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val controller = file.classes.first { it.name == "FlowController" }

        val requests = SpringUtils.getRequests(controller, module)

        assertEquals(1, requests.size)
        assertEquals(HttpMethod.GET, requests.single().method)
        assertEquals("/flow/{flowId}/jobs", requests.single().path)
        assertEquals("demo.FlowController", requests.single().ownerQualifiedName)
        assertEquals(module.name, requests.single().moduleName)
    }

    fun testIgnoresUnrelatedAnnotationWithStandardControllerShortName() {
        addSpringAnnotationStubs()
        myFixture.addFileToProject(
            "unrelated/RestController.java",
            "package unrelated; public @interface RestController {}",
        )
        myFixture.configureByText(
            "WrongController.java",
            """
                package demo;

                import org.springframework.web.bind.annotation.GetMapping;
                import unrelated.RestController;

                @RestController
                class WrongController {
                    @GetMapping("/wrong")
                    public void wrong() {
                    }
                }
            """.trimIndent(),
        )

        val requests = SpringUtils.getSpringRequestByModule(project, module)

        assertTrue(requests.isEmpty())
    }

    fun testIgnoresUnrelatedAnnotationSharingComposedControllerShortName() {
        addSpringAnnotationStubs()
        myFixture.addFileToProject(
            "composed/ApiController.java",
            """
                package composed;

                import org.springframework.web.bind.annotation.RestController;

                @RestController
                public @interface ApiController {
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "unrelated/ApiController.java",
            "package unrelated; public @interface ApiController {}",
        )
        myFixture.configureByText(
            "WrongComposedController.java",
            """
                package demo;

                import org.springframework.web.bind.annotation.GetMapping;
                import unrelated.ApiController;

                @ApiController
                class WrongComposedController {
                    @GetMapping("/wrong-composed")
                    public void wrong() {
                    }
                }
            """.trimIndent(),
        )

        val requests = SpringUtils.getSpringRequestByModule(project, module)

        assertTrue(requests.isEmpty())
    }

    /**
     * 提供组合注解解析所需的最小 Spring 类型，避免测试依赖 Spring 插件实现。
     */
    private fun addSpringAnnotationStubs() {
        myFixture.addFileToProject(
            "org/springframework/core/annotation/AliasFor.java",
            """
                package org.springframework.core.annotation;

                public @interface AliasFor {
                    Class<?> annotation();
                    String attribute();
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "org/springframework/web/bind/annotation/RequestMethod.java",
            """
                package org.springframework.web.bind.annotation;

                public enum RequestMethod {
                    GET, POST, PUT, DELETE, PATCH
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "org/springframework/web/bind/annotation/RequestMapping.java",
            """
                package org.springframework.web.bind.annotation;

                public @interface RequestMapping {
                    String[] value() default {};
                    String[] path() default {};
                    RequestMethod[] method() default {};
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "org/springframework/web/bind/annotation/GetMapping.java",
            """
                package org.springframework.web.bind.annotation;

                @RequestMapping(method = RequestMethod.GET)
                public @interface GetMapping {
                    String[] value() default {};
                    String[] path() default {};
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "org/springframework/web/bind/annotation/RestController.java",
            """
                package org.springframework.web.bind.annotation;

                public @interface RestController {
                }
            """.trimIndent(),
        )
    }
}
