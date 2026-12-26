package io.github.future0923.debug.tools.idea.search.utils

import com.intellij.lang.jvm.annotation.JvmAnnotationArrayValue
import com.intellij.lang.jvm.annotation.JvmAnnotationAttributeValue
import com.intellij.lang.jvm.annotation.JvmAnnotationClassValue
import com.intellij.lang.jvm.annotation.JvmAnnotationConstantValue
import com.intellij.lang.jvm.annotation.JvmAnnotationEnumFieldValue
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiMethod
import java.util.ArrayList

/**
 * 读取 Java 注解属性和继承/组合注解的工具方法。
 */
object AttributeUtil {

    /**
     * 将 IDEA 的 JvmAnnotationAttributeValue 转成普通 Kotlin 值。
     */
    fun getAttributeValue(attributeValue: JvmAnnotationAttributeValue?): Any? {
        if (attributeValue == null) {
            return null
        }
        return when (attributeValue) {
            is JvmAnnotationConstantValue -> attributeValue.constantValue
            is JvmAnnotationEnumFieldValue -> attributeValue.fieldName
            is JvmAnnotationArrayValue -> {
                val values = attributeValue.values
                val list: MutableList<Any> = ArrayList(values.size)
                values.forEach { value ->
                    val nested = getAttributeValue(value)
                    if (nested != null) {
                        list.add(nested)
                    } else {
                        // 兼容部分 IDEA 版本没有直接暴露表达式文本的数组元素实现。
                        try {
                            val clazz: Class<out JvmAnnotationAttributeValue> = value.javaClass
                            val myElement = clazz.superclass.getDeclaredField("myElement")
                            myElement.isAccessible = true
                            val elObj = myElement.get(value)
                            if (elObj is PsiExpression) {
                                list.add(elObj.text)
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
                list
            }

            is JvmAnnotationClassValue -> attributeValue.qualifiedName
            else -> null
        }
    }

    /**
     * 在类、父类和接口上查找指定注解。
     */
    fun getClassAnnotation(psiClass: PsiClass, vararg qualifiedName: String): PsiAnnotation? {
        if (qualifiedName.isEmpty()) {
            return null
        }
        qualifiedName.forEach { name ->
            val annotation = psiClass.getAnnotation(name)
            if (annotation != null) {
                return annotation
            }
        }

        val classes = ArrayList<PsiClass?>()
        classes.add(psiClass.superClass)
        classes.addAll(psiClass.interfaces)
        classes.forEach { superPsiClass ->
            if (superPsiClass != null) {
                val classAnnotation = getClassAnnotation(superPsiClass, *qualifiedName)
                if (classAnnotation != null) {
                    return classAnnotation
                }
            }
        }
        return null
    }

    /**
     * 获取方法及其父方法上的注解，供 URL 搜索识别继承接口声明。
     */
    fun getMethodAnnotations(psiMethod: PsiMethod): List<PsiAnnotation> {
        val annotations = psiMethod.modifierList.annotations.toMutableList()
        psiMethod.findSuperMethods().forEach { superMethod ->
            getMethodAnnotations(superMethod)
                .filter { annotation -> !annotations.contains(annotation) }
                .forEach(annotations::add)
        }
        return annotations
    }

    /**
     * 在注解及其元注解树中查找指定注解。
     */
    fun getQualifiedAnnotation(psiAnnotation: PsiAnnotation?, qualifiedName: String): PsiAnnotation? {
        val targetAnn = "java.lang.annotation.Target"
        val documentedAnn = "java.lang.annotation.Documented"
        val retentionAnn = "java.lang.annotation.Retention"

        if (psiAnnotation == null) {
            return null
        }
        val annotationQualifiedName = psiAnnotation.qualifiedName
        if (qualifiedName == annotationQualifiedName) {
            return psiAnnotation
        }
        if (targetAnn == annotationQualifiedName ||
            documentedAnn == annotationQualifiedName ||
            retentionAnn == annotationQualifiedName
        ) {
            return null
        }
        val element: PsiJavaCodeReferenceElement = psiAnnotation.nameReferenceElement ?: return null
        val resolve = element.resolve()
        if (resolve !is PsiClass) {
            return null
        }
        if (!resolve.isAnnotationType) {
            return null
        }
        val annotation = resolve.getAnnotation(qualifiedName)
        if (annotation != null && qualifiedName == annotation.qualifiedName) {
            return annotation
        }
        resolve.annotations.forEach { classAnnotation ->
            val qualifiedAnnotation = getQualifiedAnnotation(classAnnotation, qualifiedName)
            if (qualifiedAnnotation != null) {
                return qualifiedAnnotation
            }
        }
        return null
    }
}
