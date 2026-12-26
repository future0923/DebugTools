package io.github.future0923.debug.tools.idea.patcher

/**
 * 记录当前 Java 参数修补实际对应的 executor，兼容 IDEA 内部改传默认 Debug executor 的启动链路。
 */
internal object DebugToolsJavaProgramPatcherContext {

    private val executorIdOverride = ThreadLocal<String>()

    fun currentExecutorId(fallbackExecutorId: String): String {
        return executorIdOverride.get() ?: fallbackExecutorId
    }

    fun <T> withExecutorId(executorId: String, action: () -> T): T {
        val previousExecutorId = executorIdOverride.get()
        executorIdOverride.set(executorId)
        return try {
            action()
        } finally {
            if (previousExecutorId == null) {
                executorIdOverride.remove()
            } else {
                executorIdOverride.set(previousExecutorId)
            }
        }
    }
}
