package io.github.future0923.debug.tools.idea.auth.service

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals

class IdeaLoginCallbackServerTest : BasePlatformTestCase() {

    fun testCallbackResponseIsReturnedWhenServiceClosesServerAfterFutureCompletes() {
        IdeaLoginCallbackServer().use { server ->
            val future = server.await()
            future.whenComplete { _, _ -> server.close() }
            val request = HttpRequest.newBuilder()
                .uri(URI.create("${server.redirectUri}?code=code-1&state=state-1"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build()

            val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())

            assertEquals(200, response.statusCode())
            assertTrue(response.body().contains("DebugTools IDEA"))
            assertEquals(IdeaLoginCallbackServer.CallbackResult("code-1", "state-1"), future.get())
        }
    }

    fun testCallbackFutureTimesOutAndClosesServerWhenBrowserNeverReturns() {
        val server = IdeaLoginCallbackServer(Duration.ofMillis(50))
        val future = server.await()

        runCatching {
            future.get(2, TimeUnit.SECONDS)
        }

        assertTrue("等待浏览器回调应超时结束", future.isCompletedExceptionally)
    }
}
