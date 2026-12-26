package io.github.future0923.debug.tools.idea.mcp.core

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import java.time.Instant
import java.util.UUID

internal data class DebugToolsMcpOption(
    val id: String,
    val name: String,
    val type: String,
    val state: String? = null,
    val hint: String? = null,
)

internal data class DebugToolsMcpError(
    val code: String,
    val message: String,
    val hint: String? = null,
    val availableOptions: List<DebugToolsMcpOption> = emptyList(),
    val retryable: Boolean = false,
    val nextAction: String? = null,
    val details: Any? = null,
)

internal data class DebugToolsMcpResult<T>(
    val success: Boolean,
    val data: T? = null,
    val error: DebugToolsMcpError? = null,
    val requestId: String = UUID.randomUUID().toString(),
    val timestamp: String = Instant.now().toString(),
)

internal object DebugToolsMcpProtocol {
    fun success(data: Any?): String = DebugToolsJsonUtils.toJsonStr(DebugToolsMcpResult(true, data))

    fun failure(error: DebugToolsMcpError): String =
        DebugToolsJsonUtils.toJsonStr(DebugToolsMcpResult<Any>(false, error = error))

    fun error(
        code: String,
        message: String,
        hint: String? = null,
        options: List<DebugToolsMcpOption> = emptyList(),
        retryable: Boolean = false,
        nextAction: String? = null,
        details: Any? = null,
    ): String = failure(DebugToolsMcpError(code, message, hint, options, retryable, nextAction, details))
}
