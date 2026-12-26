package io.github.future0923.debug.tools.idea.completion

import com.intellij.json.psi.JsonObject
import com.intellij.json.psi.JsonProperty
import com.intellij.json.psi.JsonStringLiteral
import com.intellij.psi.CommonClassNames
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiField
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiParameterList
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypes

/**
 * 负责把 DebugTools 参数 JSON 路径映射回 Java PSI 类型或字段。
 */
internal object DebugToolsJsonPsiTypeResolver {

    private val numberWrapperTypes = setOf(
        CommonClassNames.JAVA_LANG_INTEGER,
        CommonClassNames.JAVA_LANG_LONG,
        CommonClassNames.JAVA_LANG_SHORT,
        CommonClassNames.JAVA_LANG_DOUBLE,
        CommonClassNames.JAVA_LANG_FLOAT,
        CommonClassNames.JAVA_LANG_BYTE,
        CommonClassNames.JAVA_LANG_NUMBER,
    )

    /**
     * 解析 content 对象中下一层字段补全所处的 Java 类型。
     */
    fun resolveContentType(
        parameterList: PsiParameterList,
        context: JsonCompletionContext.ContentKey,
    ): PsiType? {
        return resolveNestedType(parameterList, context.topLevelProperty.name, context.contentPath)
    }

    /**
     * 解析 content 值补全所对应的 Java 字段类型。
     */
    fun resolveContentValueType(
        parameterList: PsiParameterList,
        context: JsonCompletionContext.ContentValue,
    ): PsiType? {
        return resolveNestedType(parameterList, context.topLevelProperty.name, context.valuePath)
    }

    /**
     * 按参数名从目标方法参数列表中查找参数。
     */
    fun resolveParameter(parameterList: PsiParameterList, parameterName: String): PsiParameter? {
        return parameterList.parameters.firstOrNull { it.name == parameterName }
    }

    /**
     * 依据 content 路径定位最终字段，用于导航和 inlay 提示。
     */
    fun resolveNestedField(
        parameterList: PsiParameterList,
        topLevelPropertyName: String,
        path: List<String>,
    ): PsiField? {
        if (path.isEmpty()) {
            return null
        }
        var currentType = resolveParameter(parameterList, topLevelPropertyName)?.type ?: return null
        var currentField: PsiField? = null
        path.forEach { pathSegment ->
            val field = resolveField(currentType, pathSegment) ?: return null
            currentField = field
            currentType = unwrapJsonContentType(field.type)
        }
        return currentField
    }

    /**
     * 读取顶层参数对象中的 DebugTools 协议 type 值。
     */
    fun resolveProtocolType(topLevelProperty: JsonProperty): String? {
        val jsonObject = topLevelProperty.value as? JsonObject ?: return null
        val typeProperty = jsonObject.findProperty("type") ?: return null
        return (typeProperty.value as? JsonStringLiteral)?.value
    }

    fun resolveFieldContainerClass(psiType: PsiType): PsiClass? {
        return (psiType as? PsiClassType)?.resolve()
    }

    /**
     * 返回非静态实例字段，并在同名字段存在时优先使用当前类字段。
     */
    fun instanceFieldsByName(psiClass: PsiClass): List<PsiField> {
        val fields = linkedMapOf<String, PsiField>()
        psiClass.allFields
            .asSequence()
            .filterNot { it.hasModifierProperty(PsiModifier.STATIC) }
            .sortedBy { if (it.containingClass == psiClass) 0 else 1 }
            .forEach { fields.putIfAbsent(it.name, it) }
        return fields.values.toList()
    }

    /**
     * 判断是否应作为叶子值处理，避免继续展开为 JSON 对象。
     */
    fun isLeafValueType(psiType: PsiType, psiClass: PsiClass): Boolean {
        return psiType is PsiPrimitiveType ||
                psiType.equalsToText(CommonClassNames.JAVA_LANG_STRING) ||
                psiType == PsiTypes.charType() ||
                psiClass.qualifiedName == CommonClassNames.JAVA_LANG_STRING ||
                isNumberWrapper(psiClass.qualifiedName) ||
                psiClass.qualifiedName == CommonClassNames.JAVA_LANG_BOOLEAN ||
                psiClass.qualifiedName == CommonClassNames.JAVA_LANG_CHARACTER
    }

    fun isNumberWrapper(qualifiedName: String?): Boolean {
        return qualifiedName in numberWrapperTypes
    }

    private fun resolveNestedType(
        parameterList: PsiParameterList,
        topLevelPropertyName: String,
        path: List<String>,
    ): PsiType? {
        var currentType = resolveParameter(parameterList, topLevelPropertyName)?.type ?: return null

        path.forEach { pathSegment ->
            val field = resolveField(currentType, pathSegment) ?: return null
            currentType = unwrapJsonContentType(field.type)
        }
        return currentType
    }

    private fun resolveField(psiType: PsiType, fieldName: String): PsiField? {
        val psiClass = resolveFieldContainerClass(unwrapJsonContentType(psiType)) ?: return null
        return instanceFieldsByName(psiClass).firstOrNull { it.name == fieldName }
    }

    /**
     * JSON 数组 content 内继续输入字段时，需要按数组/集合元素类型反查 Java 字段。
     */
    private fun unwrapJsonContentType(psiType: PsiType): PsiType {
        if (psiType is PsiArrayType) {
            return psiType.componentType
        }
        val classType = psiType as? PsiClassType ?: return psiType
        if (classType.isKnownCollectionTypeName()) {
            return classType.parameters.firstOrNull() ?: psiType
        }
        val psiClass = classType.resolve() ?: return psiType
        if (!psiClass.isJsonCollectionType()) {
            return psiType
        }
        return classType.parameters.firstOrNull() ?: psiType
    }

    private fun PsiClassType.rawTypeName(): String = canonicalText.substringBefore("<")

    private fun PsiClassType.isKnownCollectionTypeName(): Boolean {
        val rawName = rawTypeName()
        return rawName in collectionTypeNames || rawName.substringAfterLast(".") in collectionSimpleTypeNames
    }

    private fun PsiClass.isJsonCollectionType(): Boolean {
        val qualifiedName = qualifiedName
        return qualifiedName in collectionTypeNames ||
                supers.any { superType ->
                    (superType as? PsiClassType)?.resolve()?.isJsonCollectionType() == true
                }
    }

    private val collectionTypeNames = setOf(
        CommonClassNames.JAVA_LANG_ITERABLE,
        "java.util.Collection",
        "java.util.List",
        "java.util.Set",
        "java.util.Queue",
        "java.util.Deque",
    )

    private val collectionSimpleTypeNames = setOf(
        "Iterable",
        "Collection",
        "List",
        "Set",
        "Queue",
        "Deque",
    )
}
