package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

data class ControllerHttpInput(
    val path: Map<String, String> = emptyMap(),
    val query: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
    val body: ControllerHttpBody = ControllerHttpBody.none(),
)

data class ControllerHttpBody(
    val mode: ControllerHttpBodyMode,
    val text: String = "",
    val bodyBytes: ByteArray? = null,
    val form: Map<String, String> = emptyMap(),
    val formDataItems: List<HttpFormDataItem> = emptyList(),
    val binaryFilePath: String = "",
) {
    val contentType: String?
        get() = when (mode) {
            ControllerHttpBodyMode.FORM_DATA -> "multipart/form-data; boundary=$FORM_DATA_BOUNDARY"
            ControllerHttpBodyMode.URLENCODED -> "application/x-www-form-urlencoded; charset=UTF-8"
            ControllerHttpBodyMode.JSON -> "application/json; charset=UTF-8"
            ControllerHttpBodyMode.TEXT -> "text/plain; charset=UTF-8"
            ControllerHttpBodyMode.XML -> "application/xml; charset=UTF-8"
            else -> null
        }

    companion object {
        const val FORM_DATA_BOUNDARY = "DebugToolsFormBoundary"

        fun none(): ControllerHttpBody = ControllerHttpBody(ControllerHttpBodyMode.NONE)

        fun json(bodyText: String): ControllerHttpBody =
            textual(ControllerHttpBodyMode.JSON, bodyText)

        fun text(bodyText: String): ControllerHttpBody =
            textual(ControllerHttpBodyMode.TEXT, bodyText)

        fun xml(bodyText: String): ControllerHttpBody =
            textual(ControllerHttpBodyMode.XML, bodyText)

        fun inferredTextual(bodyText: String): ControllerHttpBody {
            val trimmed = bodyText.trim()
            return when {
                trimmed.startsWith("<") && trimmed.endsWith(">") -> xml(bodyText)
                DebugToolsJsonUtils.isTypeJSON(bodyText.ifBlank { "{}" }) -> json(bodyText)
                else -> text(bodyText)
            }
        }

        fun formData(values: Map<String, String>): ControllerHttpBody =
            formData(values.map { (key, value) -> HttpFormDataItem(true, key, HttpFormDataValueType.TEXT, value) })

        fun formData(items: List<HttpFormDataItem>): ControllerHttpBody {
            val normalizedItems = normalizeFormDataItems(items)
            return ControllerHttpBody(
                ControllerHttpBodyMode.FORM_DATA,
                text = multipartFormPreview(normalizedItems),
                bodyBytes = null,
                form = normalizedItems.associate { it.key.orEmpty() to it.value.orEmpty() },
                formDataItems = normalizedItems,
            )
        }

        fun urlencoded(values: Map<String, String>): ControllerHttpBody =
            encodeForm(values).let { text ->
                ControllerHttpBody(
                    ControllerHttpBodyMode.URLENCODED,
                    text = text,
                    bodyBytes = text.toByteArray(StandardCharsets.UTF_8),
                    form = values,
                )
            }

        fun binary(filePath: String = ""): ControllerHttpBody =
            ControllerHttpBody(ControllerHttpBodyMode.BINARY, binaryFilePath = filePath)

        internal fun multipartFormBytes(items: List<HttpFormDataItem>): ByteArray {
            val requestItems = normalizeMultipartRequestItems(items)
            if (requestItems.isEmpty()) {
                return ByteArray(0)
            }
            val output = ByteArrayOutputStream()
            fun appendText(text: String) {
                output.write(text.toByteArray(StandardCharsets.UTF_8))
            }
            requestItems.forEach { item ->
                val key = item.key.orEmpty()
                appendText("--$FORM_DATA_BOUNDARY\r\n")
                if (item.valueType == HttpFormDataValueType.FILE) {
                    val path = Path.of(item.value.orEmpty())
                    appendText(
                        "Content-Disposition: form-data; name=\"$key\"; filename=\"${path.fileName?.toString().orEmpty()}\"\r\n"
                    )
                    appendText("Content-Type: application/octet-stream\r\n\r\n")
                    Files.newInputStream(path).use { input ->
                        input.copyTo(output)
                    }
                    appendText("\r\n")
                } else {
                    appendText("Content-Disposition: form-data; name=\"$key\"\r\n\r\n")
                    appendText(item.value.orEmpty())
                    appendText("\r\n")
                }
            }
            appendText("--$FORM_DATA_BOUNDARY--\r\n")
            return output.toByteArray()
        }

        internal fun multipartFormContentLength(items: List<HttpFormDataItem>): Long? {
            val requestItems = normalizeMultipartRequestItems(items)
            if (requestItems.isEmpty()) {
                return 0L
            }
            var total = 0L
            requestItems.forEach { item ->
                val key = item.key.orEmpty()
                total += "--$FORM_DATA_BOUNDARY\r\n".toByteArray(StandardCharsets.UTF_8).size
                if (item.valueType == HttpFormDataValueType.FILE) {
                    val path = Path.of(item.value.orEmpty())
                    val fileSize = runCatching {
                        if (Files.isRegularFile(path)) Files.size(path) else return null
                    }.getOrNull() ?: return null
                    total += "Content-Disposition: form-data; name=\"$key\"; filename=\"${path.fileName?.toString().orEmpty()}\"\r\n"
                        .toByteArray(StandardCharsets.UTF_8).size
                    total += "Content-Type: application/octet-stream\r\n\r\n".toByteArray(StandardCharsets.UTF_8).size
                    total += fileSize
                    total += "\r\n".toByteArray(StandardCharsets.UTF_8).size
                } else {
                    total += "Content-Disposition: form-data; name=\"$key\"\r\n\r\n".toByteArray(StandardCharsets.UTF_8).size
                    total += item.value.orEmpty().toByteArray(StandardCharsets.UTF_8).size
                    total += "\r\n".toByteArray(StandardCharsets.UTF_8).size
                }
            }
            total += "--$FORM_DATA_BOUNDARY--\r\n".toByteArray(StandardCharsets.UTF_8).size
            return total
        }

        private fun textual(mode: ControllerHttpBodyMode, bodyText: String): ControllerHttpBody =
            ControllerHttpBody(mode, text = bodyText, bodyBytes = bodyText.toByteArray(StandardCharsets.UTF_8))

        private fun encodeForm(values: Map<String, String>): String {
            return values.entries.joinToString("&") { (key, value) ->
                "${encodeHttpBodyValue(key)}=${encodeHttpBodyValue(value)}"
            }
        }

        private fun multipartFormPreview(items: List<HttpFormDataItem>): String {
            if (items.isEmpty()) {
                return ""
            }
            return buildString {
                items.forEach { item ->
                    val key = item.key.orEmpty()
                    append("--$FORM_DATA_BOUNDARY\r\n")
                    if (item.valueType == HttpFormDataValueType.FILE) {
                        val path = Path.of(item.value.orEmpty())
                        append("Content-Disposition: form-data; name=\"$key\"; filename=\"${path.fileName?.toString().orEmpty()}\"\r\n")
                        append("Content-Type: application/octet-stream\r\n\r\n")
                        append("<binary file omitted: ${item.value.orEmpty()}>\r\n")
                    } else {
                        append("Content-Disposition: form-data; name=\"$key\"\r\n\r\n")
                        append(item.value.orEmpty())
                        append("\r\n")
                    }
                }
                append("--$FORM_DATA_BOUNDARY--\r\n")
            }
        }

        private fun normalizeFormDataItems(items: List<HttpFormDataItem>): List<HttpFormDataItem> {
            return items.mapNotNull { item ->
                if (item.selected == false) {
                    return@mapNotNull null
                }
                val key = item.key?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val value = item.value.orEmpty()
                HttpFormDataItem(true, key, item.valueType, value)
            }
        }

        private fun normalizeMultipartRequestItems(items: List<HttpFormDataItem>): List<HttpFormDataItem> {
            // 发送 multipart 时跳过空文件路径，UI/转换模型仍保留该行方便用户继续选择文件。
            return normalizeFormDataItems(items).filterNot { item ->
                item.valueType == HttpFormDataValueType.FILE && item.value.orEmpty().isBlank()
            }
        }

        private fun encodeHttpBodyValue(value: String): String {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
        }
    }
}

fun ControllerHttpBody.toMultipartBodyBytes(): ByteArray {
    return ControllerHttpBody.multipartFormBytes(formDataItems)
}

enum class ControllerHttpBodyMode {
    NONE,
    FORM_DATA,
    URLENCODED,
    JSON,
    TEXT,
    XML,
    BINARY,
}
