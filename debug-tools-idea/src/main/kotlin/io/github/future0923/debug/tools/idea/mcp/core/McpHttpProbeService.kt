package io.github.future0923.debug.tools.idea.mcp.core

import io.github.future0923.debug.tools.idea.state.ProjectState
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

internal object McpHttpProbeService {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(700)).build()

    data class Probe(val available: Boolean, val statusCode: Int? = null, val body: String? = null, val error: String? = null)

    fun get(info: ProjectState.ConnectionInfo, path: String): Probe {
        val port = info.httpPort ?: return Probe(false, error = "httpPort is not configured")
        return runCatching {
            val request = HttpRequest.newBuilder(URI("http://${info.host}:$port$path"))
                .timeout(Duration.ofMillis(1000)).GET().build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            Probe(response.statusCode() in 200..399, response.statusCode(), response.body())
        }.getOrElse { Probe(false, error = it.message) }
    }
}
