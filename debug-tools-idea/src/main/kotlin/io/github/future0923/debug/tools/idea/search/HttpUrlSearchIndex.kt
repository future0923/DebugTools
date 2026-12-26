package io.github.future0923.debug.tools.idea.search

import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import java.util.LinkedHashMap

/**
 * HTTP URL 搜索使用的不可变名称索引。
 *
 * 搜索名称同时包含 path 和 JavaDoc 摘要，让 IDEA 在第一阶段即可完成
 * path、中文注释和中文首字母匹配，无需把全部 URL 都放行到结果阶段。
 */
internal class HttpUrlSearchIndex private constructor(
    private val itemsByName: Map<String, Array<HttpUrlItem>>,
    private val nameArray: Array<String>,
) {

    fun names(): Array<String> = nameArray

    fun items(name: String): Array<HttpUrlItem> = itemsByName[name] ?: emptyArray()

    companion object {
        val EMPTY: HttpUrlSearchIndex = HttpUrlSearchIndex(emptyMap(), emptyArray())

        fun create(requestsByPath: Map<String, Array<HttpUrlItem>>): HttpUrlSearchIndex {
            if (requestsByPath.isEmpty()) {
                return EMPTY
            }

            val groupedBySearchName: LinkedHashMap<String, MutableList<HttpUrlItem>> = LinkedHashMap()
            requestsByPath.values.forEach { requests ->
                requests.forEach { request ->
                    groupedBySearchName
                        .computeIfAbsent(request.name) { mutableListOf() }
                        .add(request)
                }
            }
            val itemsByName = groupedBySearchName.mapValues { (_, requests) -> requests.toTypedArray() }
            return HttpUrlSearchIndex(itemsByName, itemsByName.keys.toTypedArray())
        }
    }
}
