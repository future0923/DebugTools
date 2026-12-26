package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiMethod
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.search.enums.HttpMethodSpringAnnotation
import io.github.future0923.debug.tools.idea.search.utils.AttributeUtil
import io.github.future0923.debug.tools.idea.search.utils.SpringUtils
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 将 Spring Controller 方法和当前参数 JSON 转换为 HTTP 请求预览。
 */
object ControllerHttpRequestBuilder {

    private const val DEFAULT_SCHEME = "http"
    private const val DEFAULT_HOST = "localhost"
    private const val REQUEST_MAPPING_METHOD_ATTRIBUTE = "method"

    fun build(
        method: PsiMethod,
        input: ControllerHttpInput,
        scheme: String = DEFAULT_SCHEME,
        host: String = DEFAULT_HOST,
        port: String,
        contextPath: String,
        connectionHeaders: Map<String, String> = emptyMap(),
        globalHeaders: Map<String, String> = emptyMap(),
    ): ControllerHttpRequest? {
        val mapping = resolveMapping(method) ?: return null
        val templatePath = joinPath(normalizeContextPath(contextPath), mapping.path)
        var path = templatePath
        input.path.forEach { (name, value) ->
            path = replacePathVariable(path, name, value)
        }

        val pathWithQuery = appendQuery(path, input.query)
        val displayPathWithQuery = appendQuery(displayPath(templatePath), input.query)
        val baseUrl = "${normalizeScheme(scheme)}://${normalizeHost(host)}:${normalizePort(port)}"
        return ControllerHttpRequest(
            method = mapping.method,
            url = "$baseUrl$pathWithQuery",
            displayUrl = "$baseUrl$displayPathWithQuery",
            pathWithQuery = pathWithQuery,
            headers = mergeHeaders(input.headers, connectionHeaders, globalHeaders, input.body.contentType),
            bodyMode = input.body.mode,
            body = input.body.text,
            bodyBytes = input.body.bodyBytes,
            formDataItems = input.body.formDataItems,
            binaryFilePath = input.body.binaryFilePath,
        )
    }

    fun canConvert(method: PsiMethod): Boolean = resolveMapping(method) != null

    private fun resolveMapping(method: PsiMethod): Mapping? {
        val containingClass = method.containingClass ?: return null
        val classPath = AttributeUtil.getClassAnnotation(
            containingClass,
            HttpMethodSpringAnnotation.REQUEST_MAPPING.qualifiedName,
            HttpMethodSpringAnnotation.REQUEST_MAPPING.shortName,
        )?.let(::annotationPath) ?: StrUtil.SLASH

        AttributeUtil.getMethodAnnotations(method).forEach { annotation ->
            val spring = HttpMethodSpringAnnotation.getByQualifiedName(annotation.qualifiedName)
                ?: HttpMethodSpringAnnotation.getByShortName(annotation.qualifiedName)
                ?: return@forEach
            if (spring.method == null) {
                return@forEach
            }
            val methodPath = annotationPath(annotation)
            return Mapping(
                method = resolveHttpMethod(annotation, spring),
                path = joinPath(classPath, methodPath),
            )
        }
        return null
    }

    private fun resolveHttpMethod(annotation: PsiAnnotation, spring: HttpMethodSpringAnnotation): HttpMethod {
        if (spring.method != HttpMethod.REQUEST) {
            return spring.method ?: HttpMethod.POST
        }
        annotation.attributes.firstOrNull { it.attributeName == REQUEST_MAPPING_METHOD_ATTRIBUTE }
            ?.attributeValue
            ?.let(AttributeUtil::getAttributeValue)
            ?.let { raw ->
                val item = when (raw) {
                    is List<*> -> raw.firstOrNull()
                    else -> raw
                }
                item?.toString()?.substringAfterLast(".")?.let { return HttpMethod.parse(it) }
            }
        return HttpMethod.POST
    }

    private fun annotationPath(annotation: PsiAnnotation): String {
        annotation.attributes.forEach { attribute ->
            if (attribute.attributeName != "value" && attribute.attributeName != "path") {
                return@forEach
            }
            val value = AttributeUtil.getAttributeValue(attribute.attributeValue)
            val first = when (value) {
                is List<*> -> value.firstOrNull()
                else -> value
            }
            return SpringUtils.formatPath(first)
        }
        return StrUtil.SLASH
    }

    private fun replacePathVariable(path: String, name: String, value: String): String {
        val encoded = encode(value)
        return Regex("\\{${Regex.escape(name)}(?::[^}]*)?}").replace(path, encoded)
    }

    private fun displayPath(path: String): String {
        return Regex("\\{([^}:]+)(?::[^}]*)?}").replace(path) { match ->
            ":${match.groupValues[1]}"
        }
    }

    private fun appendQuery(path: String, query: Map<String, String>): String {
        if (query.isEmpty()) {
            return path
        }
        return path + query.entries.joinToString(separator = "&", prefix = "?") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
    }

    private fun joinPath(parent: String, child: String): String {
        val p = SpringUtils.formatPath(parent)
        val c = SpringUtils.formatPath(child)
        if (p == StrUtil.SLASH) {
            return c
        }
        if (c == StrUtil.SLASH) {
            return p
        }
        return (p.trimEnd('/') + StrUtil.SLASH + c.trimStart('/')).replace("//", StrUtil.SLASH)
    }

    private fun normalizeContextPath(contextPath: String): String {
        val trimmed = contextPath.trim()
        if (trimmed.isBlank()) {
            return StrUtil.SLASH
        }
        return SpringUtils.formatPath(trimmed).trimEnd('/').ifBlank { StrUtil.SLASH }
    }

    private fun normalizePort(port: String): String {
        return port.filter(Char::isDigit).takeIf { it.isNotBlank() } ?: "8080"
    }

    private fun normalizeScheme(scheme: String): String {
        return when (scheme.trim().lowercase()) {
            "https" -> "https"
            else -> DEFAULT_SCHEME
        }
    }

    private fun normalizeHost(host: String): String {
        val trimmed = host.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore('/')
            .substringBefore(':')
            .trim()
        return trimmed.ifBlank { DEFAULT_HOST }
    }

    /**
     * Header 合并按方法级、连接级、全局级、自动 Content-Type 依次降级，key 覆盖忽略大小写。
     */
    private fun mergeHeaders(
        requestHeaders: Map<String, String>,
        connectionHeaders: Map<String, String>,
        globalHeaders: Map<String, String>,
        automaticContentType: String?,
    ): Map<String, String> {
        val merged = linkedMapOf<String, String>()
        requestHeaders.forEach { (key, value) -> putHeaderIfAbsent(merged, key, value) }
        connectionHeaders.forEach { (key, value) -> putHeaderIfAbsent(merged, key, value) }
        globalHeaders.forEach { (key, value) -> putHeaderIfAbsent(merged, key, value) }
        automaticContentType?.let { contentType ->
            putHeaderIfAbsent(merged, "Content-Type", contentType)
        }
        return merged
    }

    private fun putHeaderIfAbsent(headers: MutableMap<String, String>, key: String, value: String) {
        if (headers.keys.none { it.equals(key, ignoreCase = true) }) {
            headers[key] = value
        }
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
    }

    private data class Mapping(
        val method: HttpMethod,
        val path: String,
    )
}
