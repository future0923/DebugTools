package io.github.future0923.debug.tools.idea.mcp.core

/** 根据 agent 明确的 ready/state/retryable 状态等待，不用业务调用探测就绪。 */
internal object SpringReadiness {
    data class Result(val ready: Boolean, val state: String, val retryable: Boolean, val message: String? = null)

    fun await(
        waitMillis: Long,
        probe: (Int) -> AgentHttpClient.Response,
        cancelled: () -> Boolean = { Thread.currentThread().isInterrupted },
        nanoTime: () -> Long = System::nanoTime,
        pause: (Long) -> Unit = Thread::sleep,
    ): Result {
        val deadline = nanoTime() + waitMillis.coerceIn(0, 120_000) * 1_000_000
        while (!cancelled()) {
            val remaining = ((deadline - nanoTime()) / 1_000_000).coerceAtLeast(1)
            val response = try { probe(remaining.coerceAtMost(5000).toInt()) } catch (error: Exception) {
                return Result(false, "CHECK_ERROR", false, error.message)
            }
            if (response.status == 404) return Result(false, "UNSUPPORTED", false, "Agent does not expose Spring readiness")
            val values = try { response.objectBody() } catch (error: Exception) {
                return Result(false, "CHECK_ERROR", false, "Invalid Spring readiness response: ${error.message}")
            }
            if (response.status in 200..299 && values["ready"] == true) return Result(true, "UP", false)
            val state = values["state"]?.toString() ?: "CHECK_ERROR"
            val retryable = values["retryable"] == true
            if (state != "STARTING" || !retryable) return Result(false, state, false)
            val delay = ((deadline - nanoTime()) / 1_000_000).coerceAtMost(250)
            if (delay <= 0) return Result(false, "STARTING", true, "Timed out waiting for Spring startup")
            pause(delay)
        }
        return Result(false, "CANCELLED", false, "Readiness wait cancelled")
    }
}
