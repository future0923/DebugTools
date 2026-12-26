package io.github.future0923.debug.tools.idea.ui.main

import io.github.future0923.debug.tools.base.hutool.json.JSONArray
import io.github.future0923.debug.tools.base.hutool.json.JSONObject
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * 从已经收到的 Reactive data JSON 中提取可选路径，供输入框动态提示真实存在的字段。
 */
object StreamAggregatePathSuggester {

    const val MAX_DEPTH = 8
    const val MAX_PATH_COUNT = 200

    fun pathsFrom(rawJsonItems: Iterable<String?>): List<String> {
        val paths = sortedSetOf(StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH)
        rawJsonItems
            .asSequence()
            .filterNotNull()
            .filter { it.isNotBlank() }
            .mapNotNull { rawJson ->
                runCatching { DebugToolsJsonUtils.parse(rawJson) }.getOrNull()
            }
            .forEach { collectPaths(it, StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH, paths) }
        return paths.toList()
    }

    fun mergePathsFrom(rawJson: String?, paths: MutableSet<String>, eventType: String? = null): Boolean {
        if (rawJson.isNullOrBlank() || paths.size >= MAX_PATH_COUNT) {
            return false
        }
        val beforeSize = paths.size
        runCatching { DebugToolsJsonUtils.parse(rawJson) }.getOrNull()?.let { parsed ->
            collectPaths(parsed, StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH, paths)
            eventType?.takeIf { it.isNotBlank() }?.let { type ->
                val scopedRootPath = "$[${type}]"
                paths.add(scopedRootPath)
                collectPaths(parsed, scopedRootPath, paths)
            }
        }
        return paths.size != beforeSize
    }

    private fun collectPaths(
        value: Any?,
        path: String,
        paths: MutableSet<String>,
        depth: Int = 0,
    ) {
        if (depth >= MAX_DEPTH || paths.size >= MAX_PATH_COUNT) {
            return
        }
        when (value) {
            is JSONObject -> collectObjectPaths(value, path, paths, depth)
            is JSONArray -> collectArrayPaths(value, path, paths, depth)
        }
    }

    private fun collectObjectPaths(
        jsonObject: JSONObject,
        basePath: String,
        paths: MutableSet<String>,
        depth: Int,
    ) {
        jsonObject.entries.forEach { entry ->
            if (paths.size >= MAX_PATH_COUNT) {
                return
            }
            val childPath = "$basePath.${entry.key}"
            paths.add(childPath)
            collectPaths(entry.value, childPath, paths, depth + 1)
        }
    }

    private fun collectArrayPaths(
        jsonArray: JSONArray,
        basePath: String,
        paths: MutableSet<String>,
        depth: Int,
    ) {
        jsonArray.firstOrNull()?.let { firstItem ->
            val childPath = "$basePath[0]"
            paths.add(childPath)
            collectPaths(firstItem, childPath, paths, depth + 1)
        }
    }
}
