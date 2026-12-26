package io.github.future0923.debug.tools.idea.search.utils

import com.intellij.openapi.module.Module
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import java.util.LinkedHashMap

/**
 * 聚合项目内可搜索的 HTTP URL。
 */
object HttpUrlUtils {

    /**
     * 按 URL path 分组全部请求，供 ChooseByName 模型快速匹配。
     */
    fun getAllRequest(project: Project): Map<String, Array<HttpUrlItem>> {
        val grouped: LinkedHashMap<String, MutableList<HttpUrlItem>> = LinkedHashMap()
        ModuleManager.getInstance(project).modules
            .asSequence()
            .flatMap { module -> getModuleAllRequests(project, module).asSequence() }
            .filter { item -> item.path?.let(StrUtil::isNotBlank) == true }
            .distinctBy(::requestKey)
            .forEach { item ->
                val path = item.path ?: return@forEach
                grouped.computeIfAbsent(path) { mutableListOf() }.add(item)
            }
        return grouped.mapValues { (_, value) -> value.toTypedArray() }
    }

    /**
     * 读取单个模块内的 Spring 与 JAX-RS 请求，并稳定消除重复结果。
     */
    fun getModuleAllRequests(project: Project, module: Module): List<HttpUrlItem> {
        return sequenceOf(
            SpringUtils.getSpringRequestByModule(project, module),
            JaxRsUtils.getJaxRsRequestByModule(project, module),
        )
            .flatten()
            .distinctBy(::requestKey)
            .toList()
    }

    private fun requestKey(item: HttpUrlItem): List<Any?> {
        val rootIdentity = item.ownerQualifiedName ?: item.className
        return listOf(item.method, item.path, item.moduleName, rootIdentity, item.targetMethodIdentity)
    }
}
