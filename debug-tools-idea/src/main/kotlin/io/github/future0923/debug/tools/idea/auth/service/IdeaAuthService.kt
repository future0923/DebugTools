package io.github.future0923.debug.tools.idea.auth.service

import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationAction
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.auth.config.DebugToolsEndpoint
import io.github.future0923.debug.tools.idea.auth.model.IdeaApiResponse
import io.github.future0923.debug.tools.idea.auth.model.IdeaAuthResult
import io.github.future0923.debug.tools.idea.auth.model.IdeaUpdateCheckResult
import io.github.future0923.debug.tools.idea.auth.model.IdeaUserProfile
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

@Service(Service.Level.APP)
class IdeaAuthService {

    @Volatile
    private var currentUser: IdeaUserProfile? = null
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val refreshLock = ReentrantLock()

    private val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build()

    fun user(): IdeaUserProfile? = currentUser

    fun addListener(listener: () -> Unit): () -> Unit {
        listeners.add(listener)
        return { listeners.remove(listener) }
    }

    fun displayName(): String {
        val user = currentUser
        return user?.nickname?.ifBlank { user.email.substringBefore("@") }
            ?: DebugToolsBundle.message("auth.account.display.anonymous")
    }

    fun startBrowserLogin(project: Project) {
        val callbackServer = IdeaLoginCallbackServer()
        val state = UUID.randomUUID().toString()
        val endpoint = DebugToolsEndpoint.current
        val loginUrl = "${endpoint.webUrl("/idea/login")}?redirect_uri=${encode(callbackServer.redirectUri)}&state=${encode(state)}"
        callbackServer.await().whenComplete { result, error ->
            callbackServer.close()
            if (error != null) {
                val message = when (error) {
                    is IdeaLoginCallbackServer.TimeoutException ->
                        DebugToolsBundle.message("auth.login.failed.timeout")
                    is IdeaLoginCallbackServer.MissingParametersException ->
                        DebugToolsBundle.message("auth.login.failed.missing.parameters")
                    else -> DebugToolsBundle.message("auth.login.failed", error.message.orEmpty())
                }
                notify(project, message)
                return@whenComplete
            }
            if (result.state != state) {
                notify(project, DebugToolsBundle.message("auth.login.failed.state.mismatch"))
                return@whenComplete
            }
            exchangeCode(project, result.code, callbackServer.redirectUri)
        }
        BrowserUtil.browse(loginUrl)
    }

    fun restoreFromTokenAsync(project: Project? = null) {
        ApplicationManager.getApplication().executeOnPooledThread {
            restoreFromToken(project)
        }
    }

    fun checkUpdateAsync(project: Project? = null, force: Boolean = false) {
        ApplicationManager.getApplication().executeOnPooledThread {
            checkUpdate(project, force)
        }
    }

    fun restoreFromToken(project: Project? = null) {
        val storedUser = IdeaTokenStorage.loadUser()
        if (storedUser != null) {
            currentUser = storedUser
            notifyChanged()
        }
        when (refreshFromToken()) {
            RefreshResult.AUTH_EXPIRED -> {
                IdeaTokenStorage.clearTokens()
                currentUser = null
                notifyChanged()
                project?.let { notify(it, DebugToolsBundle.message("auth.session.expired")) }
            }
            RefreshResult.NO_REFRESH_TOKEN -> {
                if (storedUser == null) {
                    currentUser = null
                    notifyChanged()
                }
            }
            RefreshResult.REFRESHED,
            RefreshResult.TEMPORARY_FAILURE -> Unit
        }
    }

    fun logout() {
        val refreshToken = IdeaTokenStorage.loadRefreshToken()
        if (!refreshToken.isNullOrBlank()) {
            revokeRefreshToken(refreshToken)
        }
        IdeaTokenStorage.clearTokens()
        currentUser = null
        notifyChanged()
    }

    fun logoutAsync() {
        ApplicationManager.getApplication().executeOnPooledThread {
            logout()
        }
    }

    private fun exchangeCode(project: Project, code: String, redirectUri: String) {
        ApplicationManager.getApplication().executeOnPooledThread {
            runCatching {
                val payload = mapOf(
                    "code" to code,
                    "redirect_uri" to redirectUri,
                    "installation_id" to IdeaInstallationStorage.installationId(),
                )
                val request = HttpRequest.newBuilder()
                    .uri(URI.create(DebugToolsEndpoint.current.apiUrl("/api/v1/idea/auth/token")))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(DebugToolsJsonUtils.toJsonStr(payload)))
                    .build()
                val body = httpClient.send(request, HttpResponse.BodyHandlers.ofString()).body()
                parseAuthResult(body)
            }.onSuccess { result ->
                IdeaTokenStorage.saveTokens(result.token, result.refresh_token)
                IdeaTokenStorage.saveUser(result.user)
                currentUser = result.user
                notifyChanged()
                notify(project, DebugToolsBundle.message("auth.login.succeeded", displayName()))
            }.onFailure {
                notify(project, DebugToolsBundle.message("auth.login.failed", it.message.orEmpty()))
            }
        }
    }

    private fun parseAuthResult(body: String): IdeaAuthResult {
        val response = DebugToolsJsonUtils.toBean(body, IdeaApiResponse::class.java)
        if (response.code != 0) {
            throw AuthApiException(response.code, response.message)
        }
        @Suppress("UNCHECKED_CAST")
        val data = response.data as? Map<String, Any> ?: error("empty auth response")
        @Suppress("UNCHECKED_CAST")
        val user = data["user"] as? Map<String, Any> ?: error("empty user response")
        return IdeaAuthResult(
            token = data["token"]?.toString().orEmpty(),
            refresh_token = data["refresh_token"]?.toString().orEmpty(),
            user = user.toIdeaUserProfile(),
        )
    }

    private fun refreshFromToken(): RefreshResult {
        return refreshLock.withLock {
            // 后端 refresh token 一次性轮换，串行化避免并发请求消费同一个 token。
            val refreshToken = IdeaTokenStorage.loadRefreshToken()?.takeIf { it.isNotBlank() }
                ?: return@withLock RefreshResult.NO_REFRESH_TOKEN
            runCatching {
                val payload = mapOf(
                    "refresh_token" to refreshToken,
                    "installation_id" to IdeaInstallationStorage.installationId(),
                )
                val request = HttpRequest.newBuilder()
                    .uri(URI.create(DebugToolsEndpoint.current.apiUrl("/api/v1/idea/auth/refresh")))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(DebugToolsJsonUtils.toJsonStr(payload)))
                    .build()
                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() == 401) {
                    throw AuthApiException(40121, "idea authorization expired")
                }
                if (response.statusCode() >= 500) {
                    throw TemporaryAuthException("idea auth refresh failed: ${response.statusCode()}")
                }
                parseAuthResult(response.body())
            }.fold(
                onSuccess = { result ->
                    IdeaTokenStorage.saveTokens(result.token, result.refresh_token)
                    IdeaTokenStorage.saveUser(result.user)
                    currentUser = result.user
                    notifyChanged()
                    RefreshResult.REFRESHED
                },
                onFailure = { error ->
                    if (error.isAuthExpired()) {
                        RefreshResult.AUTH_EXPIRED
                    } else {
                        RefreshResult.TEMPORARY_FAILURE
                    }
                }
            )
        }
    }

    private fun revokeRefreshToken(refreshToken: String) {
        ApplicationManager.getApplication().executeOnPooledThread {
            runCatching {
                val payload = mapOf("refresh_token" to refreshToken)
                val request = HttpRequest.newBuilder()
                    .uri(URI.create(DebugToolsEndpoint.current.apiUrl("/api/v1/idea/auth/logout")))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(DebugToolsJsonUtils.toJsonStr(payload)))
                    .build()
                httpClient.send(request, HttpResponse.BodyHandlers.discarding())
            }
        }
    }

    private fun checkUpdate(project: Project?, force: Boolean) {
        if (!force && !IdeaInstallationStorage.shouldCheckToday()) {
            return
        }
        runCatching {
            val payload = pluginEnvironmentPayload()
            val builder = HttpRequest.newBuilder()
                .uri(URI.create(DebugToolsEndpoint.current.apiUrl("/api/v1/idea/update-check")))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
            IdeaTokenStorage.loadToken()?.takeIf { it.isNotBlank() }?.let {
                builder.header("Authorization", "Bearer $it")
            }
            val body = httpClient.send(
                builder.POST(HttpRequest.BodyPublishers.ofString(DebugToolsJsonUtils.toJsonStr(payload))).build(),
                HttpResponse.BodyHandlers.ofString()
            ).body()
            val result = parseUpdateCheckResult(body)
            IdeaInstallationStorage.markChecked()
            if (
                result.update_available &&
                project != null &&
                IdeaInstallationStorage.shouldNotifyUpdateVersion(result.latest_version)
            ) {
                notifyUpdateAvailable(project, result)
                IdeaInstallationStorage.markUpdateVersionNotified(result.latest_version)
            }
        }
    }

    private fun pluginEnvironmentPayload(): Map<String, String> {
        return mapOf(
            "installation_id" to IdeaInstallationStorage.installationId(),
            "plugin_version" to ProjectConstants.VERSION,
            "idea_version" to ApplicationInfo.getInstance().fullVersion,
            "os" to normalizeOs(System.getProperty("os.name").orEmpty()),
            "arch" to System.getProperty("os.arch").orEmpty(),
        )
    }

    private fun parseUpdateCheckResult(body: String): IdeaUpdateCheckResult {
        val response = DebugToolsJsonUtils.toBean(body, IdeaApiResponse::class.java)
        @Suppress("UNCHECKED_CAST")
        val data = response.data as? Map<String, Any> ?: return IdeaUpdateCheckResult()
        @Suppress("UNCHECKED_CAST")
        val action = data["action"] as? Map<String, Any>
        return IdeaUpdateCheckResult(
            latest_version = data["latest_version"]?.toString().orEmpty(),
            current_version = data["current_version"]?.toString().orEmpty(),
            update_available = data["update_available"] as? Boolean ?: false,
            title = data["title"]?.toString().orEmpty(),
            message = data["message"]?.toString().orEmpty(),
            anonymous = data["anonymous"] as? Boolean ?: true,
            installation_id = data["installation_id"]?.toString().orEmpty(),
            action = io.github.future0923.debug.tools.idea.auth.model.IdeaUpdateAction(
                type = action?.get("type")?.toString().orEmpty(),
                plugin_id = action?.get("plugin_id")?.toString().orEmpty(),
                marketplace_url = action?.get("marketplace_url")?.toString().orEmpty(),
            ),
        )
    }

    private fun Map<String, Any>.toIdeaUserProfile(): IdeaUserProfile {
        return IdeaUserProfile(
            id = (this["id"] as? Number)?.toLong() ?: this["id"]?.toString()?.toLongOrNull() ?: 0,
            email = this["email"]?.toString().orEmpty(),
            username = this["username"]?.toString().orEmpty(),
            nickname = this["nickname"]?.toString().orEmpty(),
            role_code = this["role_code"]?.toString().orEmpty(),
            role_name = this["role_name"]?.toString().orEmpty(),
        )
    }

    private fun notify(project: Project, message: String) {
        DebugToolsNotifierUtil.notifyInfo(project, message)
    }

    private fun notifyUpdateAvailable(project: Project, result: IdeaUpdateCheckResult) {
        val content = result.message.ifBlank { DebugToolsBundle.message("auth.update.available", result.latest_version) }
        val marketplaceUrl = result.action.marketplace_url
        if (marketplaceUrl.isBlank()) {
            notify(project, content)
            return
        }
        DebugToolsNotifierUtil.notifyInfo(
            project,
            content,
            listOf(
                NotificationAction.createSimple(DebugToolsBundle.message("auth.update.action.open.ide.plugins")) {
                    DebugToolsPlatformCompat.openIdePluginManager(project)
                },
                NotificationAction.createSimple(DebugToolsBundle.message("auth.update.action.open.browser")) {
                    BrowserUtil.browse(marketplaceUrl)
                }
            )
        )
    }

    private fun notifyChanged() {
        ApplicationManager.getApplication().invokeLater {
            listeners.forEach { it.invoke() }
        }
    }

    private fun Throwable.isAuthExpired(): Boolean {
        val authError = this as? AuthApiException ?: return false
        return authError.code == 40120 || authError.code == 40121
    }

    private enum class RefreshResult {
        REFRESHED,
        NO_REFRESH_TOKEN,
        AUTH_EXPIRED,
        TEMPORARY_FAILURE,
    }

    private class AuthApiException(val code: Int, message: String) : RuntimeException(message)

    private class TemporaryAuthException(message: String) : RuntimeException(message)

    companion object {
        fun getInstance(): IdeaAuthService =
            ApplicationManager.getApplication().getService(IdeaAuthService::class.java)

        private fun encode(value: String): String {
            return URLEncoder.encode(value, StandardCharsets.UTF_8)
        }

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
