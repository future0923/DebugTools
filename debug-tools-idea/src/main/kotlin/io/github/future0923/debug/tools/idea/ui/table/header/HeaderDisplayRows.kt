package io.github.future0923.debug.tools.idea.ui.table.header

/**
 * 方法 Header 页的展示来源，运行时仍按方法、连接、全局的优先级合并。
 */
enum class HeaderDisplaySource {
    METHOD,
    CONNECTION,
    GLOBAL,
}

/**
 * Header 页展示行。editable 只表示它是否来自当前方法 Header。
 */
data class HeaderDisplayRow(
    val key: String,
    val value: String,
    val source: HeaderDisplaySource,
    val editable: Boolean,
)

object HeaderDisplayRows {

    fun effectiveRows(
        methodHeaders: Map<String, String>,
        connectionHeaders: Map<String, String>,
        globalHeaders: Map<String, String>,
    ): List<HeaderDisplayRow> {
        val methodKeys = normalizedKeys(methodHeaders)
        val connectionKeys = normalizedKeys(connectionHeaders)

        return buildList {
            val emittedKeys = linkedSetOf<String>()
            globalHeaders.forEach { (key, value) ->
                val normalizedKey = normalizedKey(key) ?: return@forEach
                if (normalizedKey !in methodKeys && normalizedKey !in connectionKeys && emittedKeys.add(normalizedKey)) {
                    add(HeaderDisplayRow(normalizedKey, value.trim(), HeaderDisplaySource.GLOBAL, editable = false))
                }
            }
            connectionHeaders.forEach { (key, value) ->
                val normalizedKey = normalizedKey(key) ?: return@forEach
                if (normalizedKey !in methodKeys && emittedKeys.add(normalizedKey)) {
                    add(HeaderDisplayRow(normalizedKey, value.trim(), HeaderDisplaySource.CONNECTION, editable = false))
                }
            }
            methodHeaders.forEach { (key, value) ->
                val normalizedKey = normalizedKey(key) ?: return@forEach
                if (emittedKeys.add(normalizedKey)) {
                    add(HeaderDisplayRow(normalizedKey, value.trim(), HeaderDisplaySource.METHOD, editable = true))
                }
            }
        }
    }

    private fun normalizedKeys(headers: Map<String, String>): Set<String> {
        return headers.keys.mapNotNullTo(linkedSetOf(), ::normalizedKey)
    }

    private fun normalizedKey(key: String): String? {
        return key.trim().takeIf { it.isNotBlank() }
    }
}
