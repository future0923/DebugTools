package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.psi.PsiMethod
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction

/**
 * 从当前 Controller 所在模块的 Spring Boot 配置中提取 HTTP 转换默认值。
 */
object SpringBootHttpConfigResolver {

    private val BASE_CONFIG_NAMES = listOf("bootstrap.yml", "bootstrap.yaml", "application.yml", "application.yaml")
    private val PROFILE_CONFIG_PREFIXES = listOf("bootstrap", "application")
    private val YAML_EXTENSIONS = listOf("yml", "yaml")

    fun resolve(method: PsiMethod): SpringBootHttpConfig {
        return DebugToolsReadAction.compute {
            val module = ModuleUtilCore.findModuleForPsiElement(method) ?: return@compute SpringBootHttpConfig.EMPTY
            val contentRoots = ModuleRootManager.getInstance(module).contentRoots
            val resourcesDirs = contentRoots.mapNotNull { root -> root.findFileByRelativePath("src/main/resources") }
            val base = resourcesDirs
                .flatMap { resourcesDir -> BASE_CONFIG_NAMES.mapNotNull { name -> resourcesDir.findChild(name) } }
                .fold(SpringBootHttpConfig.EMPTY) { acc, file ->
                    merge(acc, parseYaml(VfsUtilCore.loadText(file)))
                }
            val profile = base.activeProfile?.takeIf { it.isNotBlank() } ?: return@compute base
            resourcesDirs
                .flatMap { resourcesDir -> profileConfigNames(profile).mapNotNull { name -> resourcesDir.findChild(name) } }
                .fold(base) { acc, file ->
                    merge(acc, parseYaml(VfsUtilCore.loadText(file)))
                }
        }
    }

    internal fun parseYaml(content: String): SpringBootHttpConfig {
        val values = linkedMapOf<String, String>()
        val stack = mutableListOf<YamlLevel>()
        content.lineSequence().forEach { rawLine ->
            val uncommented = rawLine.substringBefore("#")
            if (uncommented.isBlank()) {
                return@forEach
            }
            val indent = uncommented.takeWhile { it == ' ' }.length
            val trimmed = uncommented.trim()
            val key = trimmed.substringBefore(":", missingDelimiterValue = "").trim()
            if (key.isBlank()) {
                return@forEach
            }
            while (stack.isNotEmpty() && indent <= stack.last().indent) {
                stack.removeAt(stack.lastIndex)
            }
            val rawValue = trimmed.substringAfter(":", missingDelimiterValue = "").trim()
            val path = (stack.map { it.key } + key).joinToString(".")
            if (rawValue.isBlank()) {
                stack.add(YamlLevel(indent, key))
            } else {
                values[path] = rawValue.trim('"', '\'')
            }
        }
        return SpringBootHttpConfig(
            port = values["server.port"]?.toIntOrNull()?.takeIf { it in 1..65535 },
            contextPath = values["server.servlet.context-path"]?.let(::normalizeContextPath),
            activeProfile = values["spring.profiles.active"]?.substringBefore(",")?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    internal fun merge(base: SpringBootHttpConfig, override: SpringBootHttpConfig): SpringBootHttpConfig {
        return SpringBootHttpConfig(
            port = override.port ?: base.port,
            contextPath = override.contextPath ?: base.contextPath,
            activeProfile = override.activeProfile ?: base.activeProfile,
        )
    }

    private fun profileConfigNames(profile: String): List<String> {
        return PROFILE_CONFIG_PREFIXES.flatMap { prefix ->
            YAML_EXTENSIONS.map { extension -> "$prefix-$profile.$extension" }
        }
    }

    private fun normalizeContextPath(value: String): String {
        val trimmed = value.trim().trim('/')
        return if (trimmed.isBlank()) "" else "/$trimmed"
    }

    private data class YamlLevel(
        val indent: Int,
        val key: String,
    )
}

data class SpringBootHttpConfig(
    val port: Int? = null,
    val contextPath: String? = null,
    val activeProfile: String? = null,
) {
    companion object {
        val EMPTY = SpringBootHttpConfig()
    }
}
