package io.github.future0923.debug.tools.idea.model

/**
 * 参数数据信息
 *
 * @author future0923
 */
data class ParamDataItem(
    var name: String? = null,
    var qualifiedName: String? = null,
    var param: String? = null,
) {

    fun methodName(): String? {
        val value = qualifiedName ?: return null
        return value.substring(value.lastIndexOf("#") + 1)
    }
}
