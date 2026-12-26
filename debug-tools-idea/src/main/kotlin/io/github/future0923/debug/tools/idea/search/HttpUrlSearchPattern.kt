package io.github.future0923.debug.tools.idea.search

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod

/**
 * 解析 HTTP URL 搜索输入中的可选请求方法前缀。
 */
data class HttpUrlSearchPattern(
    val method: HttpMethod?,
    val pathPattern: String
) {

    fun matches(item: HttpUrlItem): Boolean {
        if (method != null && item.method != method) {
            return false
        }
        return true
    }

    companion object {
        private val CURRENT_SEARCH_PATTERN_KEY: Key<HttpUrlSearchPattern> = Key("DebugTools.HttpUrlSearchPattern")
        private val METHOD_PREFIX_REGEX = Regex("^\\s*([A-Za-z]+)\\s+(.+)$")

        fun parse(project: Project?, pattern: String): HttpUrlSearchPattern {
            val trimmedPattern = pattern.trim()
            val match = METHOD_PREFIX_REGEX.matchEntire(trimmedPattern)
            val method = match?.groupValues?.getOrNull(1)?.let(::parseHttpMethod)
            val pathInput = if (method != null) {
                match.groupValues[2]
            } else {
                pattern
            }
            return HttpUrlSearchPattern(
                method,
                HttpUrlChooseByNamePopup.removeRedundancyMarkup(project, pathInput)
            )
        }

        fun matchingPattern(project: Project?, pattern: String): String {
            return pathPattern(project, pattern)
        }

        fun pathPattern(project: Project?, pattern: String): String {
            val searchPattern = parse(project, pattern)
            project?.putUserData(CURRENT_SEARCH_PATTERN_KEY, searchPattern)
            return searchPattern.pathPattern
        }

        fun current(project: Project, pattern: String): HttpUrlSearchPattern {
            val currentSearchPattern = project.getUserData(CURRENT_SEARCH_PATTERN_KEY)
            if (currentSearchPattern?.pathPattern == pattern) {
                return currentSearchPattern
            }
            val searchPattern = parse(project, pattern)
            if (searchPattern.method != null) {
                return searchPattern
            }
            if (currentSearchPattern?.pathPattern == searchPattern.pathPattern) {
                return currentSearchPattern
            }
            return searchPattern
        }

        private fun parseHttpMethod(method: String): HttpMethod? {
            return HttpMethod.entries.firstOrNull { item ->
                item.name.equals(method, ignoreCase = true)
            }
        }
    }
}
