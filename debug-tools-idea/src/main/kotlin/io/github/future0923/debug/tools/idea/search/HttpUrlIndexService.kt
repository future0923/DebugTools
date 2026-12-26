package io.github.future0923.debug.tools.idea.search

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.idea.search.utils.HttpUrlUtils
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import org.jetbrains.concurrency.AsyncPromise
import org.jetbrains.concurrency.CancellablePromise
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * 项目级 HTTP URL 索引。
 *
 * PSI 结构发生变化后主动在后台重建；搜索如果早于重建完成，会复用并等待同一后台任务，
 * 从而既不在 EDT 扫描项目，也不会返回已经过期的 URL 结果。
 */
@Service(Service.Level.PROJECT)
class HttpUrlIndexService internal constructor(
    private val project: Project,
    private val refreshSubmitter: HttpUrlIndexRefreshSubmitter,
) : Disposable {

    constructor(project: Project) : this(project, DEFAULT_REFRESH_SUBMITTER)

    private val lock = Any()
    private val psiModificationTracker = PsiModificationTracker.getInstance(project)
    private val rootModificationTracker = ProjectRootModificationTracker.getInstance(project)

    @Volatile
    private var disposed = false

    private var desiredFingerprint: Fingerprint = currentFingerprint()
    private var publishedSnapshot: Snapshot? = null
    private var failedFingerprint: Fingerprint? = null
    private var inFlightRefresh: RefreshTask? = null
    private var scheduledRefresh: ScheduledFuture<*>? = null

    init {
        project.messageBus.connect(this).subscribe(
            PsiModificationTracker.TOPIC,
            PsiModificationTracker.Listener {
                if (synchronizeFingerprint()) {
                    scheduleRefresh(REFRESH_DEBOUNCE_MILLIS)
                }
            },
        )
    }

    /** 在项目启动后异步预热索引，不等待扫描完成。 */
    fun warmUp() {
        if (!disposed && !project.isDisposed) {
            startRefreshIfNeeded()
        }
    }

    /** Stable, non-UI query used by MCP and other integrations. */
    fun search(path: String?, method: String?, moduleName: String?, limit: Int = 50): List<io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem> {
        val normalizedMethod = method?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
        val needle = path?.trim()?.lowercase().orEmpty()
        val max = limit.coerceIn(1, 200)
        return getIndex().names().asSequence()
            .flatMap { getIndex().items(it).asSequence() }
            .filter { item -> needle.isBlank() || item.path.orEmpty().lowercase().contains(needle) }
            .filter { item -> normalizedMethod == null || item.method?.name == normalizedMethod || (normalizedMethod == "GET" && item.method == io.github.future0923.debug.tools.idea.search.enums.HttpMethod.REQUEST) }
            .filter { item -> moduleName.isNullOrBlank() || item.moduleName == moduleName }
            .distinct()
            .take(max)
            .toList()
    }

    /**
     * 返回与当前 PSI、项目 roots 和扫描设置一致的索引。
     * ChooseByName 会在后台调用该方法；若平台意外从 EDT 调用，则仅触发后台刷新并返回空结果。
     */
    internal fun getIndex(): HttpUrlSearchIndex {
        while (!disposed && !project.isDisposed) {
            synchronizeFingerprint()
            val currentSnapshot = synchronized(lock) {
                publishedSnapshot?.takeIf { snapshot -> snapshot.fingerprint == desiredFingerprint }
            }
            if (currentSnapshot != null) {
                return currentSnapshot.index
            }
            if (synchronized(lock) { failedFingerprint == desiredFingerprint }) {
                return HttpUrlSearchIndex.EMPTY
            }

            val refresh = startRefreshIfNeeded()
            if (ApplicationManager.getApplication().isDispatchThread) {
                return HttpUrlSearchIndex.EMPTY
            }
            if (refresh == null) {
                continue
            }
            waitForRefresh(refresh.completion)
        }
        return HttpUrlSearchIndex.EMPTY
    }

    override fun dispose() {
        disposed = true
        synchronized(lock) {
            scheduledRefresh?.cancel(false)
            scheduledRefresh = null
            inFlightRefresh?.cancel()
            inFlightRefresh = null
            publishedSnapshot = null
            failedFingerprint = null
        }
    }

    /** 比较 IDEA 修改计数和扫描设置，并记录最新目标版本。 */
    private fun synchronizeFingerprint(): Boolean {
        if (disposed || project.isDisposed) {
            return false
        }
        val fingerprint = currentFingerprint()
        synchronized(lock) {
            if (desiredFingerprint == fingerprint) {
                return false
            }
            desiredFingerprint = fingerprint
            failedFingerprint = null
            return true
        }
    }

    /** 防抖调度结构变更后的主动刷新，连续输入只保留最后一次任务。 */
    private fun scheduleRefresh(delayMillis: Long) {
        if (disposed || project.isDisposed) {
            return
        }
        synchronized(lock) {
            scheduledRefresh?.cancel(false)
            scheduledRefresh = AppExecutorUtil.getAppScheduledExecutorService().schedule(
                {
                    synchronized(lock) {
                        scheduledRefresh = null
                    }
                    startRefreshIfNeeded()
                },
                delayMillis,
                TimeUnit.MILLISECONDS,
            )
        }
    }

    /** 创建或复用唯一的后台扫描任务。 */
    private fun startRefreshIfNeeded(): RefreshTask? {
        synchronizeFingerprint()
        val task = synchronized(lock) {
            if (disposed || project.isDisposed) {
                return null
            }
            val targetFingerprint = desiredFingerprint
            if (publishedSnapshot?.fingerprint == targetFingerprint) {
                return null
            }
            if (failedFingerprint == targetFingerprint) {
                return null
            }
            inFlightRefresh?.let { running -> return running }

            scheduledRefresh?.cancel(false)
            scheduledRefresh = null
            RefreshTask(targetFingerprint).also { refresh ->
                // Reserve the only refresh slot before releasing the service lock. The
                // owner submits outside the lock; concurrent callers reuse completion.
                inFlightRefresh = refresh
            }
        }

        submitRefresh(task)
        return task
    }

    /** Submit the reserved scan without holding [lock]. */
    private fun submitRefresh(task: RefreshTask) {
        if (disposed || project.isDisposed) {
            task.completion.cancel()
            return
        }

        // NonBlockingReadAction.submit() may synchronously wait for an IDEA read permit.
        // It must not run while holding the service lock: PSI change notifications can run
        // on the EDT under a write action and enter synchronizeFingerprint(), which needs
        // the same lock. Holding both in the opposite order would deadlock the IDE.
        val promise = try {
            refreshSubmitter.submit(project)
        } catch (error: Throwable) {
            finishRefresh(task, null, error)
            task.completion.setError(error)
            return
        }

        val accepted = synchronized(lock) {
            if (!disposed && !project.isDisposed && inFlightRefresh === task) {
                task.submittedPromise = promise
                true
            } else {
                false
            }
        }
        if (!accepted) {
            promise.cancel()
            task.completion.cancel()
            return
        }

        promise.onSuccess { index ->
            finishRefresh(task, index, null)
            task.completion.setResult(index)
        }
        promise.onError { error ->
            finishRefresh(task, null, error)
            task.completion.setError(error)
        }
    }

    /** 仅发布仍与最新版本一致的扫描结果；扫描期间再次修改代码则立即续跑。 */
    private fun finishRefresh(task: RefreshTask, index: HttpUrlSearchIndex?, error: Throwable?) {
        if (disposed || project.isDisposed) {
            return
        }
        val latestFingerprint = currentFingerprint()
        var refreshAgain = false
        synchronized(lock) {
            if (inFlightRefresh !== task) {
                return
            }
            inFlightRefresh = null
            if (desiredFingerprint != latestFingerprint) {
                desiredFingerprint = latestFingerprint
            }
            if (error == null && index != null && task.fingerprint == desiredFingerprint) {
                publishedSnapshot = Snapshot(task.fingerprint, index)
                failedFingerprint = null
            } else if (error != null && task.fingerprint == desiredFingerprint) {
                // 保留上一份有效快照，但禁止搜索把它当成当前版本；后续变更会自动重试。
                failedFingerprint = task.fingerprint
            }
            refreshAgain = publishedSnapshot?.fingerprint != desiredFingerprint &&
                    failedFingerprint != desiredFingerprint
        }

        if (error != null && error !is CancellationException && !project.isDisposed) {
            LOG.warn("Failed to refresh HTTP URL search index", error)
        }
        if (refreshAgain) {
            scheduleRefresh(0)
        }
    }

    /** 等待后台任务时持续响应 IDEA 的取消信号，避免搜索关闭后残留无效等待。 */
    private fun waitForRefresh(promise: CancellablePromise<HttpUrlSearchIndex>) {
        while (!disposed && !project.isDisposed) {
            try {
                promise.get(WAIT_SLICE_MILLIS, TimeUnit.MILLISECONDS)
                return
            } catch (_: TimeoutException) {
                ProgressManager.checkCanceled()
            } catch (_: CancellationException) {
                return
            } catch (_: ExecutionException) {
                return
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    private fun currentFingerprint(): Fingerprint {
        val setting = DebugToolsGlobalSettingState.getInstance()
        return Fingerprint(
            DebugToolsPlatformCompat.javaStructureModificationCount(psiModificationTracker),
            rootModificationTracker.modificationCount,
            setting.searchLibrary,
            setting.searchFeignClients,
        )
    }

    private data class Fingerprint(
        val javaStructureModificationCount: Long,
        val projectRootModificationCount: Long,
        val searchLibrary: Boolean,
        val searchFeignClients: Boolean,
    )

    private data class Snapshot(
        val fingerprint: Fingerprint,
        val index: HttpUrlSearchIndex,
    )

    private class RefreshTask(
        val fingerprint: Fingerprint,
    ) {
        val completion = AsyncPromise<HttpUrlSearchIndex>()

        @Volatile
        var submittedPromise: CancellablePromise<HttpUrlSearchIndex>? = null

        fun cancel() {
            submittedPromise?.cancel()
            completion.cancel()
        }
    }

    companion object {
        private val LOG = Logger.getInstance(HttpUrlIndexService::class.java)
        private const val REFRESH_DEBOUNCE_MILLIS = 500L
        private const val WAIT_SLICE_MILLIS = 100L
        private val DEFAULT_REFRESH_SUBMITTER = HttpUrlIndexRefreshSubmitter { project ->
            ReadAction.nonBlocking<HttpUrlSearchIndex> {
                HttpUrlSearchIndex.create(HttpUrlUtils.getAllRequest(project))
            }
                .inSmartMode(project)
                .expireWith(project)
                .submit(AppExecutorUtil.getAppExecutorService())
        }

        fun getInstance(project: Project): HttpUrlIndexService {
            return DebugToolsPlatformCompat.service(project, HttpUrlIndexService::class.java)
        }
    }
}

internal fun interface HttpUrlIndexRefreshSubmitter {
    fun submit(project: Project): CancellablePromise<HttpUrlSearchIndex>
}
