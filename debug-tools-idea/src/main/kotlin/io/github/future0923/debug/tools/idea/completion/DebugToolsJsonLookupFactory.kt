package io.github.future0923.debug.tools.idea.completion

import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.icons.AllIcons
import com.intellij.json.psi.JsonObject
import com.intellij.json.psi.JsonProperty
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiField
import com.intellij.psi.PsiParameterList
import com.intellij.psi.PsiType
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiShortNamesCache
import io.github.future0923.debug.tools.common.enums.RunContentType
import io.github.future0923.debug.tools.idea.utils.DebugToolsJsonElementUtil
import javax.swing.Icon

/**
 * 将解析出的 JSON 补全上下文转换为 IDEA LookupElement。
 */
internal object DebugToolsJsonLookupFactory {

    private const val MAX_CLASS_LOOKUP_ELEMENTS = 100

    /**
     * 可插拔的字段值补全器，当前用于枚举值，后续可以扩展布尔值或固定协议值。
     */
    private val valueCompletionProviders: List<JsonValueCompletionProvider> = listOf(
        EnumValueCompletionProvider,
        FileValueCompletionProvider,
        ClassValueCompletionProvider,
    )

    private val runContentTypeLookupElements: List<LookupElement> = RunContentType.entries
        .asSequence()
        .mapNotNull { it.type }
        .filter { it.isNotBlank() }
        .distinct()
        .map(::lookupElementBuilder)
        .toList()

    /**
     * 根对象属性名补全：从目标方法参数列表中过滤已经写过的参数。
     */
    fun parameterLookupElements(
        parameterList: PsiParameterList,
        currentObject: JsonObject,
        currentProperty: JsonProperty,
    ): List<LookupElement> {
        val existingPropertyNames = existingPropertyNames(currentObject, currentProperty)
        val lookupElements = linkedMapOf<String, LookupElement>()
        parameterList.parameters
            .asSequence()
            .filterNot { it.name in existingPropertyNames }
            .forEach { parameter ->
                var builder = lookupElementBuilder(parameter.name)
                    .withTypeText(parameter.type.presentableText)
                    .withInsertHandler(DebugToolsJsonInsertHandlers.parameterTemplate(parameter))
                DebugToolsJsonDocUtil.parameterJavaDocSummary(parameter)?.let {
                    builder = builder.withTailText(" $it", true)
                }
                lookupElements.putIfAbsent(builder.lookupString, builder)
            }
        return lookupElements.values.toList()
    }

    /**
     * 单个参数对象内的固定协议字段补全。
     */
    fun fixedPropertyLookupElements(context: JsonCompletionContext.ParameterObjectKey): List<LookupElement> {
        val existingPropertyNames = existingPropertyNames(context.currentObject, context.currentProperty)
        return listOf(
            lookupElementBuilder("type")
                .withInsertHandler(
                    DebugToolsJsonInsertHandlers.fieldTemplate(DebugToolsJsonValueTemplate("\"\"", 1)),
                ),
            lookupElementBuilder("content")
                .withInsertHandler(
                    DebugToolsJsonInsertHandlers.fieldTemplate(
                        DebugToolsJsonTemplateFactory.contentTemplate(context.topLevelProperty),
                    ),
                ),
        ).filterNot { it.lookupString in existingPropertyNames }
    }

    fun runContentTypeLookupElements(): List<LookupElement> {
        return runContentTypeLookupElements
    }

    /**
     * FILE 协议 content 值补全：选择本地文件并写入绝对路径。
     */
    fun fileContentLookupElements(): List<LookupElement> {
        return listOf(DebugToolsJsonFilePathCompletion.lookupElement())
    }

    /**
     * content 对象内字段名补全，依据 Java 类型的实例字段生成候选项。
     */
    fun contentLookupElements(
        parameterList: PsiParameterList,
        context: JsonCompletionContext.ContentKey,
    ): List<LookupElement> {
        if (!DebugToolsJsonCompletionContextResolver.isJsonEntity(context.topLevelProperty)) {
            return emptyList()
        }
        val psiType = DebugToolsJsonPsiTypeResolver.resolveContentType(parameterList, context) ?: return emptyList()
        return fieldLookupElements(
            psiType,
            existingPropertyNames(context.currentObject, context.currentProperty),
        )
    }

    /**
     * content 字段值补全，当前主要处理枚举常量。
     */
    fun contentValueLookupElements(
        parameterList: PsiParameterList,
        context: JsonCompletionContext.ContentValue,
        valuePrefix: String = "",
    ): List<LookupElement> {
        val psiType = DebugToolsJsonPsiTypeResolver.resolveContentValueType(parameterList, context) ?: return emptyList()
        val protocolType = DebugToolsJsonPsiTypeResolver.resolveProtocolType(context.topLevelProperty)
        return valueCompletionProviders.firstNotNullOfOrNull { provider ->
            provider.lookupElements(psiType, protocolType, valuePrefix)
        } ?: emptyList()
    }

    private fun fieldLookupElements(
        psiType: PsiType,
        existingPropertyNames: Set<String>,
    ): List<LookupElement> {
        val psiClass = DebugToolsJsonPsiTypeResolver.resolveFieldContainerClass(psiType) ?: return emptyList()
        if (psiClass.isEnum || psiClass.isInterface) {
            return emptyList()
        }

        // 父类字段与当前类字段可能同名，resolver 已保证当前类字段优先。
        return DebugToolsJsonPsiTypeResolver.instanceFieldsByName(psiClass)
            .asSequence()
            .filterNot { it.name in existingPropertyNames }
            .map { field ->
                var builder = lookupElementBuilder(field.name)
                    .withIcon(fieldIcon(field, psiClass))
                    .withTypeText(field.type.presentableText)
                    .withInsertHandler(
                        DebugToolsJsonInsertHandlers.fieldTemplate(
                            DebugToolsJsonTemplateFactory.templateForType(field.type),
                        ),
                    )
                fieldTailText(field)?.let {
                    builder = builder.withTailText(it, true)
                }
                builder
            }
            .toList()
    }

    private fun existingPropertyNames(currentObject: JsonObject, currentProperty: JsonProperty): Set<String> {
        return currentObject.propertyList
            .asSequence()
            .filter { it != currentProperty }
            .map { it.name }
            .toSet()
    }

    private fun fieldIcon(field: PsiField, currentClass: PsiClass): Icon {
        return if (field.containingClass == currentClass) {
            AllIcons.Nodes.Field
        } else {
            AllIcons.Nodes.AbstractClass
        }
    }

    private fun fieldTailText(field: PsiField): String? {
        val containingClassName = field.containingClass?.name ?: return DebugToolsJsonDocUtil.javaDocSummary(field)?.let {
            " $it"
        }
        val summary = DebugToolsJsonDocUtil.javaDocSummary(field)
        return buildString {
            append(" (")
            append(containingClassName)
            append(")")
            if (summary != null) {
                append(" ")
                append(summary)
            }
        }
    }

    private fun lookupElementBuilder(lookupString: String): LookupElementBuilder {
        return LookupElementBuilder.create(lookupString)
            .withCaseSensitivity(false)
            .withInsertHandler(DebugToolsJsonInsertHandlers.lookupString())
    }

    private interface JsonValueCompletionProvider {
        fun lookupElements(psiType: PsiType, protocolType: String?, valuePrefix: String): List<LookupElement>?
    }

    /**
     * 为枚举类型的 content 值补全枚举常量，并保留 JavaDoc 摘要作为尾部说明。
     */
    private data object EnumValueCompletionProvider : JsonValueCompletionProvider {

        override fun lookupElements(psiType: PsiType, protocolType: String?, valuePrefix: String): List<LookupElement>? {
            val psiClass = DebugToolsJsonPsiTypeResolver.resolveFieldContainerClass(psiType) ?: return null
            if (!psiClass.isEnum && protocolType != RunContentType.ENUM.type) {
                return null
            }

            val lookupElements = linkedMapOf<String, LookupElement>()
            psiClass.fields
                .asSequence()
                .filterIsInstance<PsiEnumConstant>()
                .forEach { enumConstant ->
                    var builder = lookupElementBuilder(enumConstant.name)
                        .withInsertHandler(DebugToolsJsonInsertHandlers.stringValue())
                    DebugToolsJsonDocUtil.javaDocSummary(enumConstant)?.let {
                        builder = builder.withTailText(" $it", true)
                    }
                    lookupElements.putIfAbsent(builder.lookupString, builder)
                }
            return lookupElements.values.toList()
        }
    }

    /**
     * 为 json_entity 中的 File/MultipartFile 字段补全文件选择动作。
     */
    private data object FileValueCompletionProvider : JsonValueCompletionProvider {

        private const val JAVA_IO_FILE = "java.io.File"
        private const val MULTIPART_FILE = "org.springframework.web.multipart.MultipartFile"

        override fun lookupElements(psiType: PsiType, protocolType: String?, valuePrefix: String): List<LookupElement>? {
            if (!psiType.isFileValueType()) {
                return null
            }
            return fileContentLookupElements()
        }

        private fun PsiType.isFileValueType(): Boolean {
            val classType = this as? PsiClassType
            val qualifiedName = classType?.resolve()?.qualifiedName
            if (qualifiedName == JAVA_IO_FILE || qualifiedName == MULTIPART_FILE) {
                return true
            }
            val rawTypeName = canonicalText.substringBefore("<")
            if (rawTypeName == JAVA_IO_FILE || rawTypeName == MULTIPART_FILE) {
                return true
            }
            if (qualifiedName == null) {
                return rawTypeName == "File" || rawTypeName == "MultipartFile"
            }
            return false
        }
    }

    /**
     * 为 Class<?> 参数的 content 值补全项目内 Java 类全限定名。
     */
    internal data object ClassValueCompletionProvider : JsonValueCompletionProvider {

        override fun lookupElements(psiType: PsiType, protocolType: String?, valuePrefix: String): List<LookupElement>? {
            if (protocolType != RunContentType.CLASS.type &&
                !DebugToolsJsonElementUtil.isClassValueType(psiType)
            ) {
                return null
            }
            val project = DebugToolsJsonPsiTypeResolver.resolveFieldContainerClass(psiType)?.project ?: return emptyList()
            val normalizedPrefix = valuePrefix.trim()
            if (normalizedPrefix.isEmpty()) {
                return emptyList()
            }
            val scope = GlobalSearchScope.projectScope(project)
            val shortNamesCache = PsiShortNamesCache.getInstance(project)
            val classes = shortNamesCache.allClassNames
                .asSequence()
                .filter { className -> className.startsWith(normalizedPrefix, ignoreCase = true) }
                .flatMap { className -> shortNamesCache.getClassesByName(className, scope).asSequence() }
            return lookupElements(classes, normalizedPrefix)
        }

        internal fun lookupElements(classes: Sequence<PsiClass>, valuePrefix: String = ""): List<LookupElement> {
            val normalizedPrefix = valuePrefix.trim()
            if (normalizedPrefix.isEmpty()) {
                return emptyList()
            }
            val lookupElements = linkedMapOf<String, LookupElement>()
            classes
                .filter { psiClass -> matchesPrefix(psiClass, normalizedPrefix) }
                .mapNotNull(::lookupElement)
                .take(MAX_CLASS_LOOKUP_ELEMENTS)
                .forEach { lookupElements.putIfAbsent(it.lookupString, it) }
            return lookupElements.values.toList()
        }

        private fun matchesPrefix(psiClass: PsiClass, prefix: String): Boolean {
            val className = psiClass.name ?: psiClass.qualifiedName?.substringAfterLast('.') ?: return false
            return className.startsWith(prefix, ignoreCase = true)
        }

        private fun lookupElement(psiClass: PsiClass): LookupElement? {
            val qualifiedName = psiClass.qualifiedName ?: return null
            val className = psiClass.name ?: qualifiedName
            val packageName = qualifiedName.substringBeforeLast(".", missingDelimiterValue = "")
            return LookupElementBuilder.create(qualifiedName)
                .withPresentableText(className)
                .withLookupString(className)
                .withIcon(AllIcons.Nodes.Class)
                .withTypeText(packageName, true)
                .withInsertHandler(DebugToolsJsonInsertHandlers.stringValue())
        }
    }
}
