package io.github.future0923.debug.tools.idea.completion

import com.intellij.json.psi.JsonObject
import com.intellij.json.psi.JsonProperty
import com.intellij.json.psi.JsonStringLiteral
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.github.future0923.debug.tools.common.enums.RunContentType
import io.github.future0923.debug.tools.idea.utils.DebugToolsJsonElementUtil

/**
 * 根据当前光标位置解析 DebugTools 参数 JSON 的补全场景。
 *
 * 补全逻辑依赖这里区分根参数名、参数协议字段、content 内字段以及字段值，
 * 后续的 LookupFactory 只关心上下文类型，不再重复遍历 JSON PSI 树。
 */
internal object DebugToolsJsonCompletionContextResolver {

    /**
     * 将光标处的 JsonProperty 转换为可消费的补全上下文。
     */
    fun resolve(position: PsiElement): JsonCompletionContext? {
        val currentProperty = PsiTreeUtil.getParentOfType(position, JsonProperty::class.java, false) ?: return null
        return if (isEditingPropertyName(position, currentProperty)) {
            resolveKeyContext(currentProperty)
        } else {
            resolveValueContext(currentProperty)
        }
    }

    private fun resolveKeyContext(currentProperty: JsonProperty): JsonCompletionContext? {
        val currentObject = currentProperty.parent as? JsonObject ?: return null
        return when {
            isRootObject(currentObject) -> JsonCompletionContext.RootObjectKey(currentObject, currentProperty)
            isTopLevelParameterObject(currentObject) -> {
                val topLevelProperty = PsiTreeUtil.getParentOfType(currentObject, JsonProperty::class.java, true)
                    ?: return null
                JsonCompletionContext.ParameterObjectKey(topLevelProperty, currentObject, currentProperty)
            }
            else -> resolveContentContext(currentObject, currentProperty)
        }
    }

    private fun resolveValueContext(currentProperty: JsonProperty): JsonCompletionContext? {
        if (currentProperty.name == "type" && isTopLevelParameterProperty(currentProperty)) {
            return JsonCompletionContext.TypeValue
        }
        if (currentProperty.name == "content" && isFileContentProperty(currentProperty)) {
            return JsonCompletionContext.FileContentValue(currentProperty)
        }
        return resolveContentValueContext(currentProperty)
    }

    private fun isEditingPropertyName(position: PsiElement, property: JsonProperty): Boolean {
        if (PsiTreeUtil.isAncestor(property.nameElement, position, false)) {
            return true
        }
        val value = property.value
        if (value != null && PsiTreeUtil.isAncestor(value, position, false)) {
            return false
        }
        return DebugToolsJsonElementUtil.isJsonKey(position)
    }

    private fun resolveContentContext(
        currentObject: JsonObject,
        currentProperty: JsonProperty,
    ): JsonCompletionContext.ContentKey? {
        val path = mutableListOf<String>()
        var jsonObject: JsonObject? = currentObject
        // 从当前对象向上回溯到 content 节点，期间累积字段路径用于反查 Java 字段类型。
        while (jsonObject != null) {
            val parentProperty = PsiTreeUtil.getParentOfType(jsonObject, JsonProperty::class.java, true) ?: return null
            if (parentProperty.name == "content") {
                val topLevelProperty = findParentProperty(parentProperty)
                if (topLevelProperty == null || !isTopLevelProperty(topLevelProperty)) {
                    return null
                }
                return JsonCompletionContext.ContentKey(
                    topLevelProperty,
                    currentObject,
                    currentProperty,
                    path.asReversed(),
                )
            }
            path += parentProperty.name
            jsonObject = PsiTreeUtil.getParentOfType(parentProperty, JsonObject::class.java, true)
        }
        return null
    }

    private fun resolveContentValueContext(currentProperty: JsonProperty): JsonCompletionContext.ContentValue? {
        val path = mutableListOf<String>()
        var property: JsonProperty? = currentProperty
        while (property != null) {
            if (property.name == "content") {
                val topLevelProperty = findParentProperty(property)
                if (topLevelProperty == null || !isTopLevelProperty(topLevelProperty)) {
                    return null
                }
                return JsonCompletionContext.ContentValue(topLevelProperty, path.asReversed())
            }
            path += property.name
            property = findParentProperty(property)
        }
        return null
    }

    internal fun isJsonEntity(topLevelProperty: JsonProperty): Boolean {
        val jsonObject = topLevelProperty.value as? JsonObject ?: return false
        val typeProperty = jsonObject.findProperty("type") ?: return false
        val value = typeProperty.value as? JsonStringLiteral ?: return false
        return value.value == RunContentType.JSON_ENTITY.type
    }

    private fun isFileContentProperty(property: JsonProperty): Boolean {
        val topLevelProperty = findParentProperty(property) ?: return false
        if (!isTopLevelProperty(topLevelProperty)) {
            return false
        }
        val jsonObject = topLevelProperty.value as? JsonObject ?: return false
        val typeProperty = jsonObject.findProperty("type") ?: return false
        val value = typeProperty.value as? JsonStringLiteral ?: return false
        return value.value == RunContentType.FILE.type
    }

    private fun findParentProperty(property: JsonProperty): JsonProperty? {
        val parentObject = property.parent as? JsonObject ?: return null
        return PsiTreeUtil.getParentOfType(parentObject, JsonProperty::class.java, true)
    }

    private fun isTopLevelParameterObject(jsonObject: JsonObject): Boolean {
        val property = PsiTreeUtil.getParentOfType(jsonObject, JsonProperty::class.java, true) ?: return false
        return isTopLevelProperty(property)
    }

    private fun isTopLevelParameterProperty(property: JsonProperty): Boolean {
        val parentProperty = findParentProperty(property) ?: return false
        return isTopLevelProperty(parentProperty)
    }

    private fun isTopLevelProperty(property: JsonProperty): Boolean {
        val parentObject = property.parent as? JsonObject ?: return false
        return isRootObject(parentObject)
    }

    private fun isRootObject(jsonObject: JsonObject): Boolean {
        return jsonObject.parent !is JsonProperty
    }
}

/**
 * 参数 JSON 补全的结构化上下文。
 */
internal sealed interface JsonCompletionContext {
    /**
     * 根对象中正在输入方法参数名。
     */
    data class RootObjectKey(
        val currentObject: JsonObject,
        val currentProperty: JsonProperty,
    ) : JsonCompletionContext

    /**
     * 单个参数对象中正在输入固定协议字段，例如 type 或 content。
     */
    data class ParameterObjectKey(
        val topLevelProperty: JsonProperty,
        val currentObject: JsonObject,
        val currentProperty: JsonProperty,
    ) : JsonCompletionContext

    /**
     * JSON_ENTITY 的 content 对象中正在输入 Java 字段名。
     */
    data class ContentKey(
        val topLevelProperty: JsonProperty,
        val currentObject: JsonObject,
        val currentProperty: JsonProperty,
        val contentPath: List<String>,
    ) : JsonCompletionContext

    /**
     * JSON_ENTITY 的 content 字段值位置，通常用于枚举值等值补全。
     */
    data class ContentValue(
        val topLevelProperty: JsonProperty,
        val valuePath: List<String>,
    ) : JsonCompletionContext

    /**
     * 参数协议中的 type 字段值位置。
     */
    data object TypeValue : JsonCompletionContext

    /**
     * FILE 协议中的 content 字符串值位置，用于选择本地文件绝对路径。
     */
    data class FileContentValue(
        val currentProperty: JsonProperty,
    ) : JsonCompletionContext
}
