package io.github.future0923.debug.tools.idea.ui.main

import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarFile

/** 使用最终 agent 中的真实扩展，在隔离的 Spring 5/6 与 Sa-Token 环境验证上下文生命周期。 */
class PackagedWebContextTest {
    @Test
    fun `servlet request context follows checkbox and headers and clears sa token`() {
        verifyContext("servlet", "Servlet")
    }

    @Test
    fun `jakarta request context follows checkbox and headers and clears sa token`() {
        verifyContext("jakarta", "Jakarta")
    }

    private fun verifyContext(api: String, utilSuffix: String) {
        val agent = Path.of("src/main/resources" + IdeaPluginProjectConstants.AGENT_JAR_PATH).toAbsolutePath()
        val directory = Files.createTempDirectory("debug-tools-web-context-")
        val extension = directory.resolve("extension.jar")
        val originalHome = System.getProperty("user.home")
        try {
            // AgentConfig 会创建缓存配置，测试只写自己的临时用户目录。
            System.setProperty("user.home", directory.toString())
            JarFile(agent.toFile()).use { jar ->
                val entry = jar.getJarEntry("lib/debug-tools-extension-spring-$api.jar")
                assertNotNull("Packaged Web extension is missing", entry)
                jar.getInputStream(entry).use { Files.copy(it, extension) }
            }
            val classpath = System.getProperty("debugTools.test.${api}WebContextClasspath")
            assertNotNull("Web context test classpath is required", classpath)
            val urls = (listOf(agent.toFile()) + classpath.split(File.pathSeparator).map(::File))
                .map { it.toURI().toURL() }.toTypedArray()
            URLClassLoader(urls, ClassLoader.getPlatformClassLoader()).use { loader ->
                val original = Thread.currentThread().contextClassLoader
                Thread.currentThread().contextClassLoader = loader
                try {
                    val configClass = loader.loadClass("io.github.future0923.debug.tools.base.config.AgentConfig")
                    val config = configClass.getField("INSTANCE").get(null)
                    configClass.getMethod("setSpring${utilSuffix}ExtensionPath", String::class.java)
                        .invoke(config, extension.toString())
                    val env = loader.loadClass("io.github.future0923.debug.tools.server.utils.DebugToolsEnvUtils")
                    val dtoClass = loader.loadClass("io.github.future0923.debug.tools.common.dto.RunDTO")
                    val dto = dtoClass.getConstructor().newInstance()
                    val holder = loader.loadClass("org.springframework.web.context.request.RequestContextHolder")
                    val manager = loader.loadClass("cn.dev33.satoken.SaManager")
                    val saContext = manager.getMethod("getSaTokenContext").invoke(null)
                    val contextApi = loader.loadClass("cn.dev33.satoken.context.SaTokenContext")
                    fun attributes() = holder.getMethod("getRequestAttributes").invoke(null)
                    fun saValid() = contextApi.getMethod("isValid").invoke(saContext) as Boolean
                    fun invoke() = env.getMethod("setRequest", dtoClass).invoke(null, dto)
                    fun clear() = env.getMethod("clearRequest").invoke(null)

                    // 无 Header 的默认调用不会进入 Web 分支。
                    invoke()
                    assertNull(attributes())
                    assertFalse(saValid())
                    // 显式启用时，Spring 与新版 Sa-Token 都必须收到上下文。
                    dtoClass.getMethod("setInitializeWebContext", Boolean::class.javaPrimitiveType).invoke(dto, true)
                    invoke()
                    assertNotNull(attributes())
                    assertTrue(saValid())
                    clear()
                    assertNull(attributes())
                    assertFalse(saValid())
                    // 即使复选框关闭，已有 Header 仍按原规则生效。
                    dtoClass.getMethod("setInitializeWebContext", Boolean::class.javaPrimitiveType).invoke(dto, false)
                    dtoClass.getMethod("setHeaders", Map::class.java).invoke(dto, mapOf("satoken" to "sample-token"))
                    invoke()
                    val attrs = attributes()
                    assertNotNull(attrs)
                    assertTrue(saValid())
                    val request = attrs!!.javaClass.getMethod("getRequest").invoke(attrs)
                    assertEquals("sample-token", request.javaClass.getMethod("getHeader", String::class.java).invoke(request, "satoken"))
                    // 同一线程切回非 Web 调用，不能残留上一轮模拟上下文。
                    dtoClass.getMethod("setHeaders", Map::class.java).invoke(dto, emptyMap<String, String>())
                    invoke()
                    assertNull(attributes())
                    assertFalse(saValid())
                    env.getMethod("setRequest", dtoClass).invoke(null, null)
                    clear()
                } finally {
                    Thread.currentThread().contextClassLoader = original
                }
            }
        } finally {
            System.setProperty("user.home", originalHome)
            Files.walk(directory).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }
}
