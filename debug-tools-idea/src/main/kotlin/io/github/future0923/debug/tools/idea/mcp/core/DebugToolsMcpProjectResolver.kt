package io.github.future0923.debug.tools.idea.mcp.core

import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.MCP_CALL_INFO_CLASS
import java.nio.file.Path
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext

/**
 * 负责从 MCP suspend call 的动态代理参数中解析 continuation 和 Project。
 *
 * MCP Server 的 `McpTool.call` 是 Kotlin suspend 方法，JDK dynamic proxy 看到的
 * JVM 形态会把 `Continuation` 放在最后一个参数。Project 信息挂在 continuation
 * context 上，只能通过 MCP Server 插件 classloader 反射读取。
 */
internal object DebugToolsMcpProjectResolver {

    /**
     * 从动态代理参数中取 suspend continuation。
     *
     * 这里先验证它至少是 `Continuation<*>`，再把不可验证的泛型转换限制在
     * MCP 反射边界内部。
     */
    fun continuation(args: Array<Any?>?): Continuation<Any>? {
        val continuation = args?.getOrNull(1)
        if (continuation !is Continuation<*>) {
            return null
        }

        // JVM 无法校验 Continuation 的泛型参数，边界处集中压住 unchecked cast。
        @Suppress("UNCHECKED_CAST")
        return continuation as Continuation<Any>
    }

    /**
     * 从 MCP call 的 coroutine context 中提取当前 Project。
     *
     * MCP Server 通过 `McpCallInfoKt.getProject` 暴露 Project 信息。这里反射调用
     * 该 helper，避免直接依赖新平台 API。
     */
    fun project(context: CoroutineContext, classLoader: ClassLoader, args: Array<Any?>? = null): Project? {
        val openProjects = openProjectInfos()
        val argumentProject = projectFromPathArgument(args, openProjects)
        if (argumentProject != null && !argumentProject.isDisposed) {
            return argumentProject
        }
        val contextProject = runCatching {
            val method = classLoader.loadClass(MCP_CALL_INFO_CLASS)
                .getMethod("getProject", CoroutineContext::class.java)
            method.invoke(null, context) as? Project
        }.getOrNull()
        if (contextProject != null && !contextProject.isDisposed) {
            return contextProject
        }
        return onlyOpenProject(openProjects)
    }

    /**
     * 根据 MCP 参数中的 projectPath 在打开项目中选择目标。
     */
    fun <T> projectFromPathArgument(args: Array<Any?>?, openProjects: List<ProjectInfo<T>>): T? {
        val projectPath = projectPathArgument(args) ?: return null
        val normalizedProjectPath = normalizePath(projectPath) ?: return null
        return openProjects
            .firstOrNull { projectInfo ->
                val basePath = normalizePath(projectInfo.basePath) ?: return@firstOrNull false
                normalizedProjectPath == basePath || normalizedProjectPath.startsWith("$basePath/")
            }
            ?.project
    }

    private fun onlyOpenProject(openProjects: List<ProjectInfo<Project>>): Project? {
        return openProjects.singleOrNull()
            ?.project
    }

    private fun openProjectInfos(): List<ProjectInfo<Project>> {
        return ProjectManager.getInstance().openProjects
            .filterNot { project -> project.isDisposed }
            .mapNotNull { project ->
                val basePath = project.basePath ?: return@mapNotNull null
                ProjectInfo(
                    name = project.name,
                    basePath = basePath,
                    project = project,
                )
            }
    }

    private fun projectPathArgument(args: Array<Any?>?): String? {
        val rawArguments = args?.firstOrNull()?.toString()
        if (rawArguments.isNullOrBlank() || rawArguments == "null") {
            return null
        }
        val arguments = runCatching {
            DebugToolsJsonUtils.toBean(rawArguments, Map::class.java)
        }.getOrNull() ?: return null
        val value = arguments["projectPath"] ?: return null
        return value.toString().takeIf { it.isNotBlank() && it != "null" }
    }

    private fun normalizePath(path: String?): String? {
        if (path.isNullOrBlank()) {
            return null
        }
        return runCatching {
            Path.of(path).toAbsolutePath().normalize().toString()
        }.getOrNull()
    }

    data class ProjectInfo<T>(
        val name: String,
        val basePath: String,
        val project: T,
    )
}
