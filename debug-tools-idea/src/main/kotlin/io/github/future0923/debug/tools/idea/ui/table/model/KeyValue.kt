package io.github.future0923.debug.tools.idea.ui.table.model

/**
 * table类型的key/value数据
 *
 * @author future0923
 */
open class KeyValue(

    /**
     * 是否选中
     */
    var selected: Boolean? = null,

    /**
     * key
     */
    var key: String? = null,

    /**
     * value
     */
    var value: String? = null,

    /**
     * key的tooltip
     */
    var keyToolTipText: String? = null,

    /**
     * 其他value数组（从3开始）
     */
    var otherValues: List<Any?>? = null
)
