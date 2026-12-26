package io.github.future0923.debug.tools.idea.search

import com.intellij.lang.jvm.annotation.JvmAnnotationArrayValue
import com.intellij.lang.jvm.annotation.JvmAnnotationAttribute
import com.intellij.lang.jvm.annotation.JvmAnnotationAttributeValue
import com.intellij.lang.jvm.annotation.JvmAnnotationConstantValue
import com.intellij.lang.jvm.annotation.JvmAnnotationEnumFieldValue
import com.intellij.psi.PsiAnnotation
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.search.enums.HttpMethodSpringAnnotation
import io.github.future0923.debug.tools.idea.search.utils.AttributeUtil

/**
 * Spring 组合注解中的 RequestMapping 元数据。
 */
class HttpUrlCustomRefAnnotation {
    val paths: MutableList<String> = ArrayList()
    val methods: MutableList<HttpMethod> = ArrayList()

    fun addPath(vararg paths: String) {
        if (paths.isEmpty()) {
            return
        }
        this.paths.addAll(paths)
    }

    fun addMethods(vararg methods: HttpMethod) {
        if (methods.isEmpty()) {
            return
        }
        this.methods.addAll(methods)
    }

    companion object {
        /**
         * 从自定义组合注解中提取 path/value/method 配置。
         */
        fun findCustomAnnotation(psiAnnotation: PsiAnnotation): HttpUrlCustomRefAnnotation? {
            val qualifiedAnnotation = AttributeUtil.getQualifiedAnnotation(
                psiAnnotation,
                HttpMethodSpringAnnotation.REQUEST_MAPPING.qualifiedName
            ) ?: return null

            val otherAnnotation = HttpUrlCustomRefAnnotation()
            for (attribute in qualifiedAnnotation.attributes) {
                val methodValues = getAnnotationValue(attribute, "method")
                if (methodValues != null) {
                    val methods = if (methodValues is List<*>) methodValues else listOf(methodValues)
                    for (method in methods) {
                        if (method != null) {
                            otherAnnotation.addMethods(HttpMethod.parse(method))
                        }
                    }
                    continue
                }

                val pathValues = getAnnotationValue(attribute, "path", "value")
                if (pathValues != null) {
                    val paths = if (pathValues is List<*>) pathValues else listOf(pathValues)
                    for (path in paths) {
                        if (path != null) {
                            otherAnnotation.addPath(path as String)
                        }
                    }
                }
            }
            return otherAnnotation
        }

        /**
         * 只读取指定属性名，避免误把其它注解属性当成 URL 配置。
         */
        private fun getAnnotationValue(attribute: JvmAnnotationAttribute, vararg attrNames: String): Any? {
            val attributeName = attribute.attributeName
            if (attrNames.isEmpty() || !attrNames.contains(attributeName)) {
                return null
            }
            return getAttributeValue(attribute.attributeValue)
        }

        /**
         * 将 JVM 注解属性值转换成字符串或字符串列表。
         */
        private fun getAttributeValue(attributeValue: JvmAnnotationAttributeValue?): Any? {
            if (attributeValue == null) {
                return null
            }
            return when (attributeValue) {
                is JvmAnnotationConstantValue -> attributeValue.constantValue?.toString()
                is JvmAnnotationEnumFieldValue -> attributeValue.fieldName
                is JvmAnnotationArrayValue -> attributeValue.values.mapNotNull {
                    getAttributeValue(it) as? String
                }

                else -> null
            }
        }
    }
}
