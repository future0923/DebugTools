package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import junit.framework.TestCase

/**
 * 校验 Spring Boot HTTP 配置解析只提取端口和上下文路径这两个 HTTP 转换默认值。
 */
class SpringBootHttpConfigResolverTest : TestCase() {

    fun testParsesPortAndContextPathFromBootstrapYaml() {
        val config = SpringBootHttpConfigResolver.parseYaml(
            """
                server:
                  port: 8091
                  servlet:
                    context-path: "api"
                spring:
                  profiles:
                    active: test
            """.trimIndent()
        )

        assertEquals(SpringBootHttpConfig(port = 8091, contextPath = "/api", activeProfile = "test"), config)
    }

    fun testProfileConfigOverridesBaseConfig() {
        val merged = SpringBootHttpConfigResolver.merge(
            SpringBootHttpConfig(port = 8080, contextPath = "/base", activeProfile = "test"),
            SpringBootHttpConfig(port = 8091, contextPath = "/api", activeProfile = null),
        )

        assertEquals(SpringBootHttpConfig(port = 8091, contextPath = "/api", activeProfile = "test"), merged)
    }
}
