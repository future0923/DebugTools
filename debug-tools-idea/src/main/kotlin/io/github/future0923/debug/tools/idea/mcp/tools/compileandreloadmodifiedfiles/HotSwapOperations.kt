package io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** 项目内保存 HotSwap 操作；等待超时不取消实际重载，也不丢失后续完成结果。 */
@Service(Service.Level.PROJECT)
class HotSwapOperations : Disposable {
    private val entries = linkedMapOf<String, Operation>()
    private var disposed = false

    /** 同一会话重复提交返回尚未完成的操作，防止等待超时后重复重载。 */
    @Synchronized
    fun begin(sessionName: String, compile: Boolean): Pair<Operation, Boolean> {
        check(!disposed) { "Project is disposed" }
        entries.values.firstOrNull { it.result.sessionName == sessionName && !it.completion.isDone }?.let {
            return it to false
        }
        val now = System.currentTimeMillis()
        entries.entries.removeIf { it.value.completion.isDone && now - it.value.createdAt > TimeUnit.MINUTES.toMillis(30) }
        while (entries.size >= 256) {
            val oldest = entries.entries.firstOrNull { it.value.completion.isDone } ?: error("Too many pending HotSwap operations")
            entries.remove(oldest.key)
        }
        val operation = Operation(CompileAndReloadModifiedFilesMcpResult(
            true, sessionName, compile, "HotSwap request accepted", emptyList(), UUID.randomUUID().toString(),
        ))
        entries[operation.result.operationId!!] = operation
        return operation to true
    }

    @Synchronized
    fun get(id: String?): Operation? = entries[id]

    /** 项目关闭立即完成所有等待，回调不能再把取消结果覆盖为成功。 */
    @Synchronized
    override fun dispose() {
        disposed = true
        entries.values.forEach { it.finish("CANCELLED", "Project closed", "PROJECT_DISPOSED") }
        entries.clear()
    }

    class Operation(initial: CompileAndReloadModifiedFilesMcpResult) {
        val createdAt: Long = System.currentTimeMillis()
        val completion = CompletableFuture<CompileAndReloadModifiedFilesMcpResult>()
        @Volatile var result = initial
            private set

        /** 只有终态前允许更新阶段，保证晚到的回调不会倒退状态。 */
        @Synchronized
        fun update(status: String) {
            if (!completion.isDone) result = result.copy(status = status, message = "HotSwap ${status.lowercase()}")
        }

        @Synchronized
        fun finish(status: String, message: String?, code: String? = null) {
            if (completion.isDone) return
            val success = status == "SUCCESS"
            result = result.copy(success = success, status = status, message = message ?: "HotSwap ${status.lowercase()}",
                error = if (success) null else message ?: status, errorCode = if (success) null else code ?: "HOTSWAP_$status")
            completion.complete(result)
        }

        /** 超时只结束本次观察，操作本身保留原状态，调用方可继续按 id 查询。 */
        fun await(waitMillis: Long): CompileAndReloadModifiedFilesMcpResult {
            if (waitMillis <= 0 || completion.isDone) return result
            return try {
                completion.get(waitMillis.coerceAtMost(120_000), TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                result.copy(success = false, status = "TIMEOUT", message = "HotSwap is still pending; query operationId without resubmitting",
                    error = "Timed out waiting for HotSwap completion", errorCode = "TIMEOUT")
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                result.copy(success = false, error = "Waiting interrupted; operation remains queryable", errorCode = "WAIT_INTERRUPTED")
            }
        }
    }

    companion object {
        fun getInstance(project: Project): HotSwapOperations = DebugToolsPlatformCompat.service(project, HotSwapOperations::class.java)
    }
}
