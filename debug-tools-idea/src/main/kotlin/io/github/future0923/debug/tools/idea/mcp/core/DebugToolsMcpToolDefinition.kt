package io.github.future0923.debug.tools.idea.mcp.core

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

/** 新工具共享后台调度和错误协议，具体参数及业务实现仍放在各自工具目录。 */
internal interface DebugToolsMcpToolDefinition {
    val name: String
    val description: String
    val properties: String
    val required: Set<String> get() = emptySet()
    fun execute(project: Project, args: McpArguments): Any?
}

/** 严格读取协议类型，避免字符串 true、浮点 limit 等被静默转换后执行写操作。 */
internal class McpArguments(val values: Map<*, *>) {
    fun text(key: String, required: Boolean = false): String? {
        val value = values[key]
        require(value == null || value is String) { "$key must be a string" }
        val result = value?.takeIf { it.isNotBlank() }
        require(!required || result != null) { "$key is required" }
        return result
    }
    /** 正文允许空白，不能使用将空白当作缺省的标识符读取器。 */
    fun rawText(key: String): String? {
        val value = values[key]
        require(value == null || value is String) { "$key must be a string" }
        return value
    }
    fun integer(key: String, default: Int, min: Int = 0, max: Int = 1000): Int {
        val value = values[key] ?: return default
        require(value is Number && value.toDouble() == value.toLong().toDouble() && value.toLong() in min.toLong()..max.toLong()) {
            "$key must be an integer between $min and $max"
        }
        return value.toInt()
    }
    fun boolean(key: String, default: Boolean = false): Boolean {
        val value = values[key] ?: return default
        require(value is Boolean) { "$key must be a boolean" }
        return value
    }
    /** 时间戳和事件游标保持 Long，拒绝小数及溢出。 */
    fun nonnegativeLong(key: String, default: Long = 0): Long {
        val value = values[key] ?: return default
        require(value is Number) { "$key must be an integer" }
        return value.toString().toLongOrNull()?.takeIf { it >= 0 }
            ?: throw IllegalArgumentException("$key must be a nonnegative 64-bit integer")
    }
    fun strings(key: String, required: Boolean = false, max: Int = 100): List<String> {
        val value = values[key]
        if (value == null && !required) return emptyList()
        require(value is List<*> && value.size <= max && (!required || value.isNotEmpty())) { "$key must be an array with at most $max entries" }
        return value.map { require(it is String && it.isNotBlank()) { "$key entries must be nonempty strings" }; it }
    }
    /** Header/query 等映射只接受有界字符串，不隐式转换对象。 */
    fun stringMap(key: String, max: Int = 100, maxValueLength: Int = 16384): Map<String,String> {
        val value = values[key] ?: return emptyMap()
        require(value is Map<*,*> && value.size <= max) { "$key must be an object with at most $max entries" }
        return value.entries.associate { (name,text) ->
            require(name is String && name.isNotBlank() && name.length <= 512 && text is String && text.length <= maxValueLength) { "Invalid $key entry" }
            name to text
        }
    }
    fun connection(project: Project): ProjectState.ConnectionInfo = when (val resolved = McpTargetResolver.connection(project, text("connectionId"))) {
        is McpTargetResolver.TargetResolution.Value -> resolved.value
        is McpTargetResolver.TargetResolution.Error -> throw McpToolException(resolved.error)
    }
    companion object {
        fun parse(raw: String): McpArguments {
            require(raw.length <= 1_048_576) { "MCP arguments exceed 1 MiB" }
            return McpArguments(DebugToolsJsonUtils.toBean(raw.ifBlank { "{}" }, Map::class.java))
        }
        fun schema(properties: String = "") = """{${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},"connectionId":{"type":"string","description":"Selected DebugTools connection. Required when more than one is active."}${if (properties.isBlank()) "" else ",$properties"}}"""
    }
}

internal class McpToolException(val failure: DebugToolsMcpError) : RuntimeException(failure.message)

/** 动态代理中只解析上下文；网络、PSI 和等待全部在后台执行。 */
internal class DefinedMcpToolHandler(
    private val loader: ClassLoader,
    private val descriptor: Any,
    private val definition: DebugToolsMcpToolDefinition,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? = when (method.name) {
        "getDescriptor" -> descriptor
        "call" -> call(args)
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === args?.firstOrNull()
        "toString" -> "DebugTools ${definition.name}"
        else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
    }

    private fun call(args: Array<Any?>?): Any {
        val continuation = DebugToolsMcpProjectResolver.continuation(args)
            ?: return DebugToolsMcpDescriptorFactory.createTextResult(loader, DebugToolsMcpProtocol.error("NO_PROJECT", "Missing MCP continuation"), true)
        val project = DebugToolsMcpProjectResolver.project(continuation.context, loader, args)
        val raw = args?.firstOrNull()?.toString() ?: "{}"
        ApplicationManager.getApplication().executeOnPooledThread {
            val result = runCatching {
                if (project == null || project.isDisposed) throw McpToolException(DebugToolsMcpError("NO_PROJECT", "No active project found"))
                val parsed = McpArguments.parse(raw)
                definition.required.forEach { require(parsed.values[it] != null) { "$it is required" } }
                definition.execute(project, parsed)
            }
            val body = result.fold(DebugToolsMcpProtocol::success) { error ->
                val failure = when (error) {
                    is McpToolException -> error.failure
                    is AgentHttpException -> DebugToolsMcpError(error.code, error.message.orEmpty(), details = error.details)
                    is IllegalArgumentException -> DebugToolsMcpError("INVALID_ARGUMENT", error.message.orEmpty())
                    is java.net.SocketTimeoutException -> DebugToolsMcpError("TIMEOUT", error.message.orEmpty(), retryable = true)
                    else -> DebugToolsMcpError("INTERNAL_ERROR", error.message.orEmpty())
                }
                DebugToolsMcpProtocol.failure(failure)
            }
            continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(loader, body, result.isFailure))
        }
        return COROUTINE_SUSPENDED
    }
}
