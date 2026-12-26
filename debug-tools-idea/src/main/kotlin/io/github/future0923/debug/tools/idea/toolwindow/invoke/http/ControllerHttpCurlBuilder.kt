package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import io.github.future0923.debug.tools.idea.search.enums.HttpMethod

/**
 * 将 Controller HTTP 请求转换为可直接在 POSIX Shell 执行的 cURL 命令。
 */
object ControllerHttpCurlBuilder {

    private val transportHeaderNames = setOf(
        "host",
        "content-length",
        "connection",
        "transfer-encoding",
    )

    fun build(request: ControllerHttpRequest): String {
        val arguments = mutableListOf(
            "--globoff",
            "--request ${shellQuote(request.method.curlMethod())}",
            "--url ${shellQuote(request.url)}",
        )
        request.curlHeaders().forEach { (name, value) ->
            arguments += "--header ${shellQuote("$name: $value")}"
        }
        arguments += request.bodyArguments()
        return "curl \\\n  " + arguments.joinToString(" \\\n  ")
    }

    private fun ControllerHttpRequest.curlHeaders(): Map<String, String> {
        return httpClientHeaders().filterKeys { name ->
            val normalizedName = name.lowercase()
            normalizedName !in transportHeaderNames &&
                    !(bodyMode == ControllerHttpBodyMode.FORM_DATA && normalizedName == "content-type")
        }
    }

    private fun ControllerHttpRequest.bodyArguments(): List<String> {
        if (!method.allowsCurlBody()) {
            return emptyList()
        }
        return when (bodyMode) {
            ControllerHttpBodyMode.FORM_DATA -> formDataItems.mapNotNull { item ->
                if (item.selected == false || item.key.isNullOrBlank()) {
                    return@mapNotNull null
                }
                when (item.valueType) {
                    HttpFormDataValueType.TEXT ->
                        "--form-string ${shellQuote("${item.key}=${item.value.orEmpty()}")}"

                    HttpFormDataValueType.FILE -> item.value
                        ?.takeIf(String::isNotBlank)
                        ?.let { path -> "--form ${shellQuote("${item.key}=@$path")}" }
                }
            }

            ControllerHttpBodyMode.BINARY -> binaryFilePath
                .takeIf(String::isNotBlank)
                ?.let { path -> listOf("--data-binary ${shellQuote("@$path")}") }
                .orEmpty()

            ControllerHttpBodyMode.URLENCODED,
            ControllerHttpBodyMode.JSON,
            ControllerHttpBodyMode.TEXT,
            ControllerHttpBodyMode.XML,
            -> body.takeIf(String::isNotEmpty)
                ?.let { value -> listOf("--data-raw ${shellQuote(value)}") }
                .orEmpty()

            ControllerHttpBodyMode.NONE -> emptyList()
        }
    }

    private fun HttpMethod.curlMethod(): String = if (this == HttpMethod.REQUEST) HttpMethod.POST.name else name

    private fun HttpMethod.allowsCurlBody(): Boolean = when (this) {
        HttpMethod.GET,
        HttpMethod.HEAD,
        HttpMethod.TRACE,
        -> false

        HttpMethod.REQUEST,
        HttpMethod.OPTIONS,
        HttpMethod.POST,
        HttpMethod.PUT,
        HttpMethod.DELETE,
        HttpMethod.PATCH,
        -> true
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"
}
