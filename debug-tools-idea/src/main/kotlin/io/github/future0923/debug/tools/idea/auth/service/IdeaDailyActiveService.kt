package io.github.future0923.debug.tools.idea.auth.service

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.auth.config.DebugToolsEndpoint
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.LocalDate
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

@Service(Service.Level.APP)
class IdeaDailyActiveService : Disposable {

    private val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build()

    @Volatile
    private var scheduledFuture: ScheduledFuture<*>? = null

    @Synchronized
    fun start() {
        if (scheduledFuture != null) {
            reportAsync()
            return
        }
        reportAsync()
        scheduledFuture = AppExecutorUtil.getAppScheduledExecutorService().scheduleWithFixedDelay(
            { reportActive() },
            ACTIVE_REPORT_INTERVAL_MINUTES,
            ACTIVE_REPORT_INTERVAL_MINUTES,
            TimeUnit.MINUTES
        )
    }

    fun reportAsync() {
        ApplicationManager.getApplication().executeOnPooledThread {
            reportActive()
        }
    }

    // 每次心跳都发给服务端刷新最后活跃；服务端按 active_date 对日活统计去重。
    private fun reportActive() {
        val today = LocalDate.now()
        runCatching {
            val builder = HttpRequest.newBuilder()
                .uri(URI.create(DebugToolsEndpoint.current.apiUrl("/api/v1/idea/active")))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
            IdeaTokenStorage.loadToken()?.takeIf { it.isNotBlank() }?.let {
                builder.header("Authorization", "Bearer $it")
            }
            val request = builder
                .POST(HttpRequest.BodyPublishers.ofString(DebugToolsJsonUtils.toJsonStr(pluginEnvironmentPayload(today))))
                .build()
            httpClient.send(request, HttpResponse.BodyHandlers.discarding())
        }
    }

    private fun pluginEnvironmentPayload(today: LocalDate): Map<String, String> {
        return mapOf(
            "installation_id" to IdeaInstallationStorage.installationId(),
            "plugin_version" to ProjectConstants.VERSION,
            "idea_version" to ApplicationInfo.getInstance().fullVersion,
            "os" to normalizeOs(System.getProperty("os.name").orEmpty()),
            "arch" to System.getProperty("os.arch").orEmpty(),
            "active_date" to today.toString(),
        )
    }

    // 应用级服务释放时取消定时任务，避免插件卸载或 IDE 关闭时残留后台调度。
    override fun dispose() {
        scheduledFuture?.cancel(false)
        scheduledFuture = null
    }

    companion object {
        private const val ACTIVE_REPORT_INTERVAL_MINUTES = 30L

        fun getInstance(): IdeaDailyActiveService =
            ApplicationManager.getApplication().getService(IdeaDailyActiveService::class.java)

        private fun normalizeOs(name: String): String {
            val lower = name.lowercase()
            return when {
                lower.contains("mac") -> "mac"
                lower.contains("win") -> "windows"
                lower.contains("linux") -> "linux"
                else -> lower.ifBlank { "unknown" }
            }
        }
    }
}
