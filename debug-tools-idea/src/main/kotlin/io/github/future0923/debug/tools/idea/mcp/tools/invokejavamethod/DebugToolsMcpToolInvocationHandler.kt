package io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod

import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.idea.mcp.core.*
import java.util.concurrent.CompletableFuture
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpDescriptorFactory
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProjectResolver
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProxyDefaults
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

/**
 * 单个 MCP 工具的动态代理处理器。
 *
 * 负责向 MCP Server 暴露 descriptor，并把 `invoke_java_method` 调用转换成
 * DebugTools 现有的 socket 方法调用流程。descriptor 在构造时传入，避免
 * 每次 `getDescriptor` 都重复反射创建 schema 和工具元数据。
 */
internal class DebugToolsMcpToolInvocationHandler(
    /**
     * MCP Server 插件 classloader，用于创建 result、schema 和读取 call info。
     */
    private val classLoader: ClassLoader,

    /**
     * 当前工具的 descriptor，按当前 IDE 支持的新旧 MCP API 预先创建。
     */
    private val descriptor: Any,
) : InvocationHandler {

    /**
     * 响应单个 `McpTool` 的接口方法。
     *
     * `getDescriptor` 返回工具元数据，`call` 进入真实调用链路。
     * `equals`/`hashCode`/`toString` 用于代理对象在平台集合和日志中的基础行为。
     */
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
        return when (method.name) {
            "getDescriptor" -> descriptor
            "call" -> callTool(args)
            "toString" -> "DebugTools invoke_java_method MCP tool"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
        }
    }

    /**
     * 执行 `invoke_java_method` 工具调用。
     *
     * `McpTool.call` 是 Kotlin suspend 方法，动态代理收到的第二个参数是
     * `Continuation`。方法会从 continuation context 中取当前 Project，
     * 解析 MCP 参数，转交 project service 发送 DebugTools socket 请求，并在
     * socket 响应或超时时恢复 MCP continuation。
     */
    /** 异步异常保留稳定错误码，避免实例变化被扁平化为错误字符串。 */
    private fun failure(throwable: Throwable): String {
        val cause = if (throwable is java.util.concurrent.CompletionException) throwable.cause ?: throwable else throwable
        return DebugToolsMcpProtocol.failure(when (cause) {
            is McpToolException -> cause.failure
            is AgentHttpException -> DebugToolsMcpError(cause.code, cause.message.orEmpty(), details = cause.details)
            is IllegalArgumentException -> DebugToolsMcpError("INVALID_ARGUMENT", cause.message.orEmpty())
            else -> DebugToolsMcpError("INVOCATION_FAILED", cause.message.orEmpty())
        })
    }

    private fun callTool(args: Array<Any?>?): Any {
        val continuation = DebugToolsMcpProjectResolver.continuation(args)
            ?: return DebugToolsMcpDescriptorFactory.createTextResult(
                classLoader,
                DebugToolsMcpProtocol.error("NO_PROJECT", "Missing MCP continuation"),
                true,
            )
        val project = DebugToolsMcpProjectResolver.project(continuation.context, classLoader, args)
        if (project == null || project.isDisposed) {
            continuation.resume(
                DebugToolsMcpDescriptorFactory.createTextResult(
                    classLoader,
                    DebugToolsMcpProtocol.error("NO_PROJECT", "No active project found for MCP call"),
                    true,
                )
            )
            return COROUTINE_SUSPENDED
        }
        val request = try {
            DebugToolsMcpArgumentReader.invokeJavaMethodRequest(args)
        } catch (throwable: Exception) {
            continuation.resume(
                DebugToolsMcpDescriptorFactory.createTextResult(
                    classLoader,
                    failure(throwable),
                    true,
                )
            )
            return COROUTINE_SUSPENDED
        }

        // 参数脚本读取和结果 HTTP 转换均在后台；响应可能来自 EDT 或网络线程。
        CompletableFuture.supplyAsync({
            DebugToolsMcpMethodInvokeService.getInstance(project).invokeJavaMethodAsync(io.github.future0923.debug.tools.idea.mcp.core.InvocationTargetBinding.bind(project,request))
        }, AppExecutorUtil.getAppExecutorService()).thenCompose { it }
            .whenCompleteAsync({ result, throwable ->
                continuation.resume(
                    if (throwable != null) {
                        DebugToolsMcpDescriptorFactory.createTextResult(
                            classLoader,
                            failure(throwable),
                            true,
                        )
                    } else {
                        DebugToolsMcpDescriptorFactory.createTextResult(
                            classLoader,
                        DebugToolsJsonUtils.toJsonStr(DebugToolsMcpMethodInvokeService.enrichResult(project, request, result)),
                            result?.success != true,
                        )
                    }
                )
        }, AppExecutorUtil.getAppExecutorService())
        return COROUTINE_SUSPENDED
    }
}
