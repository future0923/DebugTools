package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.psi.PsiParameter
import io.github.future0923.debug.tools.common.dto.RunContentDTO
import io.github.future0923.debug.tools.common.enums.RunContentType
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.search.enums.HttpMethodSpringAnnotation
import io.github.future0923.debug.tools.idea.search.utils.AttributeUtil

/**
 * 将 Controller 方法参数按 HTTP 用途拆分，供 HTTP 模式 UI 和请求构建共用。
 *
 * 归属规则保持和 Spring 请求语义一致：
 * - `@PathVariable` 固定进入 Params / Path。
 * - `@RequestHeader` 固定进入 Header。
 * - `@RequestBody` 固定进入 Body / json、text 或 xml。
 * - `@RequestParam MultipartFile` 固定进入 Body / form-data，类型为 File。
 * - `@RequestParam` 遇到 `consumes = multipart/form-data` 时进入 Body / form-data，类型为 Text。
 * - `@RequestParam` 遇到 `consumes = application/x-www-form-urlencoded` 时进入 Body / x-www-form-urlencoded。
 * - 普通 `@RequestParam` 在未声明上述 consumes 时进入 Params / Query，避免 POST 参数被隐式搬进 Body。
 *
 * consumes 支持类级 `@RequestMapping` 默认值，也支持方法级 mapping 覆盖类级配置。
 */
object ControllerHttpParameterResolver {

    fun resolve(method: com.intellij.psi.PsiMethod): ControllerHttpParameters {
        val path = mutableListOf<HttpInputParameter>()
        val query = mutableListOf<HttpInputParameter>()
        val header = mutableListOf<HttpInputParameter>()
        val formData = mutableListOf<HttpInputParameter>()
        val urlencoded = mutableListOf<HttpInputParameter>()
        var body: HttpInputParameter? = null
        val formContentType = method.resolveFormContentType()

        method.parameterList.parameters.forEach { parameter ->
            when {
                parameter.hasSpringAnnotation(HttpMethodSpringAnnotation.PATH_VARIABLE) -> {
                    path.add(parameter.toInputParameter(HttpMethodSpringAnnotation.PATH_VARIABLE))
                }

                parameter.hasSpringAnnotation(HttpMethodSpringAnnotation.REQUEST_PARAM) -> {
                    when {
                        parameter.isMultipartFile() || formContentType == ControllerHttpFormContentType.MULTIPART -> {
                            formData.add(parameter.toInputParameter(HttpMethodSpringAnnotation.REQUEST_PARAM, parameter.formDataValueType()))
                        }

                        formContentType == ControllerHttpFormContentType.URLENCODED -> {
                            urlencoded.add(parameter.toInputParameter(HttpMethodSpringAnnotation.REQUEST_PARAM))
                        }

                        else -> {
                            query.add(parameter.toInputParameter(HttpMethodSpringAnnotation.REQUEST_PARAM))
                        }
                    }
                }

                parameter.hasSpringAnnotation(HttpMethodSpringAnnotation.REQUEST_HEADER) -> {
                    header.add(parameter.toInputParameter(HttpMethodSpringAnnotation.REQUEST_HEADER))
                }

                parameter.hasSpringAnnotation(HttpMethodSpringAnnotation.REQUEST_BODY) -> {
                    body = HttpInputParameter(parameter.name, parameter.name)
                }
            }
        }

        return ControllerHttpParameters(path, query, header, body, formData, urlencoded)
    }

    fun inputFromDebugToolsParamJson(method: com.intellij.psi.PsiMethod, paramText: String): ControllerHttpInput {
        val parameters = resolve(method)
        return inputFromDebugToolsParamJson(parameters, paramText)
    }

    fun inputFromDebugToolsParamJson(parameters: ControllerHttpParameters, paramText: String): ControllerHttpInput {
        val values = runCatching { DebugToolsJsonUtils.toRunContentDTOMap(paramText) }
            .getOrNull()
            .orEmpty()
            .mapValues { (_, value) -> value.toHttpText() }
        return ControllerHttpInput(
            path = parameters.path.associate { it.httpName to values[it.parameterName].orEmpty() },
            query = parameters.query.associate { it.httpName to values[it.parameterName].orEmpty() },
            headers = parameters.header.associate { it.httpName to values[it.parameterName].orEmpty() },
            body = when {
                parameters.formData.isNotEmpty() -> ControllerHttpBody.formData(
                    parameters.formData.map { parameter ->
                        HttpFormDataItem(
                            selected = true,
                            key = parameter.httpName,
                            valueType = parameter.formDataValueType,
                            value = values[parameter.parameterName].orEmpty(),
                        )
                    }
                )

                parameters.urlencoded.isNotEmpty() -> ControllerHttpBody.urlencoded(
                    parameters.urlencoded.associate { parameter ->
                        parameter.httpName to values[parameter.parameterName].orEmpty()
                    }
                )

                parameters.body != null -> ControllerHttpBody.inferredTextual(values[parameters.body.parameterName].orEmpty())
                else -> ControllerHttpBody.none()
            },
        )
    }

    private fun PsiParameter.toInputParameter(
        annotation: HttpMethodSpringAnnotation,
        formDataValueType: HttpFormDataValueType = HttpFormDataValueType.TEXT,
    ): HttpInputParameter {
        return HttpInputParameter(
            parameterName = name,
            httpName = springAnnotationName(annotation) ?: name,
            formDataValueType = formDataValueType,
        )
    }

    internal fun PsiParameter.hasSpringAnnotation(annotation: HttpMethodSpringAnnotation): Boolean {
        return modifierList?.annotations?.any {
            it.qualifiedName == annotation.qualifiedName || it.qualifiedName == annotation.shortName
        } == true
    }

    internal fun PsiParameter.springAnnotationName(annotation: HttpMethodSpringAnnotation): String? {
        val psiAnnotation = modifierList?.annotations?.firstOrNull {
            it.qualifiedName == annotation.qualifiedName || it.qualifiedName == annotation.shortName
        } ?: return null
        psiAnnotation.attributes.forEach { attribute ->
            if (attribute.attributeName != "value" && attribute.attributeName != "name") {
                return@forEach
            }
            return AttributeUtil.getAttributeValue(attribute.attributeValue)?.toString()?.takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun com.intellij.psi.PsiMethod.resolveFormContentType(): ControllerHttpFormContentType? {
        val methodContentType = modifierList.annotations.firstNotNullOfOrNull { annotation ->
            annotation.formContentType()
        }
        if (methodContentType != null) {
            return methodContentType
        }
        val containingClass = containingClass ?: return null
        return containingClass.modifierList?.annotations?.firstNotNullOfOrNull { annotation ->
            annotation.formContentType()
        }
    }

    private fun com.intellij.psi.PsiAnnotation.formContentType(): ControllerHttpFormContentType? {
        val spring = HttpMethodSpringAnnotation.getByQualifiedName(qualifiedName)
            ?: HttpMethodSpringAnnotation.getByShortName(qualifiedName)
            ?: return null
        if (spring.method == null) {
            return null
        }
        attributes.forEach { attribute ->
            if (attribute.attributeName != "consumes") {
                return@forEach
            }
            AttributeUtil.getAttributeValue(attribute.attributeValue)
                ?.let(::formContentType)
                ?.let { return it }
            formContentType(text)?.let { return it }
        }
        return null
    }

    private fun formContentType(value: Any): ControllerHttpFormContentType? {
        return when (value) {
            is Iterable<*> -> value.firstNotNullOfOrNull { item ->
                item?.toString()?.let(::formContentType)
            }

            else -> formContentType(value.toString())
        }
    }

    private fun formContentType(value: String): ControllerHttpFormContentType? {
        return when {
            isMultipartFormDataConsumesValue(value) -> ControllerHttpFormContentType.MULTIPART
            isUrlencodedConsumesValue(value) -> ControllerHttpFormContentType.URLENCODED
            else -> null
        }
    }

    private fun isMultipartFormDataConsumesValue(value: String): Boolean {
        return value.contains("MULTIPART_FORM_DATA", ignoreCase = true) ||
                value.contains("multipart/form-data", ignoreCase = true)
    }

    private fun isUrlencodedConsumesValue(value: String): Boolean {
        return value.contains("APPLICATION_FORM_URLENCODED", ignoreCase = true) ||
                value.contains("application/x-www-form-urlencoded", ignoreCase = true)
    }

    private fun PsiParameter.formDataValueType(): HttpFormDataValueType {
        return if (isMultipartFile()) HttpFormDataValueType.FILE else HttpFormDataValueType.TEXT
    }

    private fun PsiParameter.isMultipartFile(): Boolean {
        val canonicalText = type.canonicalText
        return canonicalText == "org.springframework.web.multipart.MultipartFile" ||
                canonicalText == "MultipartFile" ||
                canonicalText.endsWith(".MultipartFile") ||
                type.presentableText == "MultipartFile"
    }
}

private fun RunContentDTO.toHttpText(): String {
    val raw = content ?: return ""
    return when (type) {
        RunContentType.JSON_ENTITY.type -> {
            when (raw) {
                is CharSequence -> raw.toString()
                else -> DebugToolsJsonUtils.toJsonPrettyStr(raw)
            }
        }

        else -> raw.toString()
    }
}

data class ControllerHttpParameters(
    val path: List<HttpInputParameter> = emptyList(),
    val query: List<HttpInputParameter> = emptyList(),
    val header: List<HttpInputParameter> = emptyList(),
    val body: HttpInputParameter? = null,
    val formData: List<HttpInputParameter> = emptyList(),
    val urlencoded: List<HttpInputParameter> = emptyList(),
)

data class HttpInputParameter(
    val parameterName: String,
    val httpName: String,
    val formDataValueType: HttpFormDataValueType = HttpFormDataValueType.TEXT,
)

data class ControllerHttpInputSnapshot(
    val parameters: ControllerHttpParameters,
    val input: ControllerHttpInput,
    val method: HttpMethod = HttpMethod.REQUEST,
)

private enum class ControllerHttpFormContentType {
    MULTIPART,
    URLENCODED,
}
