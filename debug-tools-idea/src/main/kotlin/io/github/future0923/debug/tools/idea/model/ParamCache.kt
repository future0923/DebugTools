package io.github.future0923.debug.tools.idea.model

import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * @author future0923
 */
data class ParamCache(
    var itemHeaderMap: Map<String, String>? = null,
    var paramContent: String? = null,
    var xxlJobParam: String? = null,
    var traceMethodDTO: TraceMethodDTO? = null,
    var methodAround: String? = null,
    var initializeWebContext: Boolean = false,
) {

    fun formatContent(): String? {
        return paramContent?.let(DebugToolsJsonUtils::pretty)
    }

    companion object {
                val NULL = ParamCache()
    }
}
