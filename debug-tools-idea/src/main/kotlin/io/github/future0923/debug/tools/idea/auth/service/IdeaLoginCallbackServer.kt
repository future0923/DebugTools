package io.github.future0923.debug.tools.idea.auth.service

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class IdeaLoginCallbackServer(
    timeout: Duration = DEFAULT_TIMEOUT,
) : AutoCloseable {

    private val executor = newDaemonSingleThreadExecutor("DebugTools-IDEA-Login-Callback")
    private val timeoutExecutor: ScheduledExecutorService =
        newDaemonScheduledExecutor("DebugTools-IDEA-Login-Callback-Timeout")
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val callback = CompletableFuture<CallbackResult>()

    val redirectUri: String = "http://127.0.0.1:${server.address.port}/callback"

    init {
        server.createContext("/callback") { exchange ->
            handleCallback(exchange)
        }
        server.executor = executor
        server.start()
        timeoutExecutor.schedule(
            {
                if (callback.completeExceptionally(TimeoutException())) {
                    close()
                }
            },
            timeout.toMillis(),
            TimeUnit.MILLISECONDS
        )
    }

    fun await(): CompletableFuture<CallbackResult> = callback

    private fun handleCallback(exchange: HttpExchange) {
        val params = parseQuery(exchange.requestURI.rawQuery.orEmpty())
        val code = params["code"].orEmpty()
        val state = params["state"].orEmpty()
        if (code.isBlank() || state.isBlank()) {
            respond(exchange, failurePage())
            completeExceptionally(MissingParametersException())
            return
        }
        respond(exchange, successPage())
        complete(CallbackResult(code, state))
    }

    private fun complete(result: CallbackResult) {
        timeoutExecutor.schedule(
            { callback.complete(result) },
            CALLBACK_COMPLETE_DELAY_MILLIS,
            TimeUnit.MILLISECONDS
        )
    }

    private fun completeExceptionally(error: Throwable) {
        timeoutExecutor.schedule(
            { callback.completeExceptionally(error) },
            CALLBACK_COMPLETE_DELAY_MILLIS,
            TimeUnit.MILLISECONDS
        )
    }

    private fun respond(exchange: HttpExchange, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    override fun close() {
        // 回调 future 完成后调用方可能立刻关闭服务，给当前 HTML 响应保留收尾时间。
        server.stop(1)
        executor.shutdown()
        timeoutExecutor.shutdownNow()
    }

    data class CallbackResult(val code: String, val state: String)

    class TimeoutException : RuntimeException("IDEA login callback timed out")

    class MissingParametersException : RuntimeException("IDEA login callback parameters are missing")

    companion object {
        val DEFAULT_TIMEOUT: Duration = Duration.ofMinutes(5)
        private const val CALLBACK_COMPLETE_DELAY_MILLIS = 100L

        private fun newDaemonSingleThreadExecutor(threadName: String) =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, threadName).apply { isDaemon = true }
            }

        private fun newDaemonScheduledExecutor(threadName: String) =
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, threadName).apply { isDaemon = true }
            }

        private fun parseQuery(query: String): Map<String, String> {
            if (query.isBlank()) return emptyMap()
            return query.split("&").mapNotNull { part ->
                val index = part.indexOf("=")
                if (index <= 0) return@mapNotNull null
                val key = decode(part.substring(0, index))
                val value = decode(part.substring(index + 1))
                key to value
            }.toMap()
        }

        private fun decode(value: String): String {
            return URLDecoder.decode(value, StandardCharsets.UTF_8)
        }

        private fun successPage(): String = """
            <!doctype html>
            <html lang="zh-CN">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>${DebugToolsBundle.message("auth.callback.success.title")}</title>
              <style>
                :root { color-scheme: light dark; }
                body {
                  margin: 0;
                  min-height: 100vh;
                  display: grid;
                  place-items: center;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
                  background: #111315;
                  color: #e5e7eb;
                }
                main {
                  width: min(420px, calc(100vw - 48px));
                  border: 1px solid #34373d;
                  border-radius: 12px;
                  padding: 28px;
                  background: #1b1d20;
                  box-shadow: 0 18px 45px rgba(0, 0, 0, .25);
                }
                h1 { margin: 0 0 10px; font-size: 22px; }
                p { margin: 0; color: #aeb3bb; line-height: 1.7; }
              </style>
            </head>
            <body>
              <main>
                <h1>${DebugToolsBundle.message("auth.callback.success.title")}</h1>
                <p>${DebugToolsBundle.message("auth.callback.success.description")}</p>
              </main>
            </body>
            </html>
        """.trimIndent()

        private fun failurePage(): String = """
            <!doctype html>
            <html lang="zh-CN">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>${DebugToolsBundle.message("auth.callback.failure.title")}</title>
            </head>
            <body>
              <h1>${DebugToolsBundle.message("auth.callback.failure.title")}</h1>
              <p>${DebugToolsBundle.message("auth.callback.failure.description")}</p>
            </body>
            </html>
        """.trimIndent()
    }
}
