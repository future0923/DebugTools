package io.github.future0923.debug.tools.idea.mcp.core

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Flow
import java.util.concurrent.TimeUnit

/** 有总时限及响应体上限的真实 HTTP 请求；不跟随重定向、不重试业务请求。 */
internal object McpHttpTransport {
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build()
    data class Body(val bytes: ByteArray, val truncated: Boolean)
    fun execute(url: String, method: String, headers: Map<String,String>, body: String?, timeoutMillis: Int, maxBytes: Int): Map<String,Any?> {
        val uri = URI(url)
        require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null) { "Explicit HTTP(S) URL without credentials/fragment is required" }
        require(method in setOf("GET","HEAD","POST","PUT","PATCH","DELETE","OPTIONS","TRACE")) { "Invalid HTTP method" }
        require(body == null || body.toByteArray(Charsets.UTF_8).size <= 1_048_576) { "Request body exceeds 1 MiB" }
        require(body.isNullOrEmpty() || method !in setOf("GET","HEAD","TRACE")) { "This HTTP method does not support a body" }
        require(timeoutMillis in 1..120000 && maxBytes in 1..1048576) { "Invalid HTTP limits" }
        val builder = HttpRequest.newBuilder(uri).timeout(Duration.ofMillis(timeoutMillis.toLong()))
        headers.forEach { (name,value) -> builder.header(name,value) }
        val request = builder.method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()).build()
        val start = System.nanoTime()
        val future = client.sendAsync(request) { LimitedBody(maxBytes) }
        return try {
            val response = future.get(timeoutMillis.toLong(),TimeUnit.MILLISECONDS)
            val payload = response.body()
            mapOf("state" to "RESPONSE_RECEIVED", "httpStatus" to response.statusCode(), "headers" to response.headers().map(),
                "body" to payload.bytes.toString(Charsets.UTF_8), "bodyEncoding" to "UTF-8", "truncated" to payload.truncated,
                "receivedBytes" to payload.bytes.size, "durationMillis" to TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start), "redirectFollowed" to false)
        } catch (error: Exception) {
            future.cancel(true)
            // 网络超时不能证明服务端没有执行；禁止据此自动补发。
            throw AgentHttpException("HTTP_OUTCOME_UNKNOWN", "HTTP response was not obtained; the server may have executed the request. Do not automatically retry.", mapOf("cause" to (error.cause?.toString() ?: error.toString()), "url" to url, "method" to method))
        }
    }
    private class LimitedBody(private val maxBytes: Int) : HttpResponse.BodySubscriber<Body> {
        private val future = CompletableFuture<Body>()
        private val bytes = ByteArrayOutputStream()
        private lateinit var subscription: Flow.Subscription
        override fun getBody(): CompletionStage<Body> = future
        override fun onSubscribe(value: Flow.Subscription) { subscription=value; value.request(1) }
        override fun onNext(items: List<ByteBuffer>) {
            for (item in items) {
                val count = minOf(item.remaining(), maxBytes - bytes.size())
                val chunk = ByteArray(count); item.get(chunk); bytes.write(chunk)
                if (item.hasRemaining()) { future.complete(Body(bytes.toByteArray(),true)); subscription.cancel(); return }
            }
            subscription.request(1)
        }
        override fun onError(error: Throwable) { future.completeExceptionally(error) }
        override fun onComplete() { future.complete(Body(bytes.toByteArray(),false)) }
    }
}
