package io.github.future0923.debug.tools.idea.model

import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil

/**
 * @author future0923
 */
data class ServerDisplayValue(
    var key: String? = null,
    var value: String? = null
) {

    override fun toString(): String {
        return "$key $value"
    }

    companion object {
        private const val SEPARATOR = " "

        fun display(key: String?, value: String?): String {
            return "$key $value"
        }

        fun of(text: String?): ServerDisplayValue? {
            if (StrUtil.isBlank(text)) return null

            val split = text!!.split(SEPARATOR)
            if (split.size < 2) return null

            return ServerDisplayValue(split[0], split[1])
        }
    }
}