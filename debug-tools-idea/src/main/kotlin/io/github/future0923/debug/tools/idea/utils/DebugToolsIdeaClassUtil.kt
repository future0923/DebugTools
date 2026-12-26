package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementFactory
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiType
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import java.util.regex.Pattern

/**
 * Java PSI 类和方法的命名、签名、描述符工具。
 */
object DebugToolsIdeaClassUtil {

    private val pattern: Pattern = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE)

    fun getPackageName(content: String): String? {
        val matcher = pattern.matcher(content)
        return if (matcher.find()) matcher.group(1) else null
    }

    fun getMethodQualifiedName(psiMethod: PsiMethod): String {
        val containingClass = psiMethod.containingClass
        if (containingClass != null) {
            val fullQualifiedName = StringBuilder(containingClass.qualifiedName + "#" + psiMethod.name)
            val parameters = psiMethod.parameterList.parameters
            if (parameters.isNotEmpty()) {
                fullQualifiedName.append("(")
                for (i in parameters.indices) {
                    fullQualifiedName.append(parameters[i].type.canonicalText)
                    if (i < parameters.size - 1) {
                        fullQualifiedName.append(StrUtil.COMMA)
                    }
                }
                fullQualifiedName.append(")")
            }
            return fullQualifiedName.toString()
        }
        return psiMethod.name
    }

    fun getSimpleMethodName(qualifiedMethodName: String): String {
        val methodName = qualifiedMethodName.substring(qualifiedMethodName.lastIndexOf("#") + 1)
        if (methodName.contains("(")) {
            return methodName.substring(0, methodName.indexOf("("))
        }
        return methodName
    }

    fun findClass(project: Project, qualifiedClassName: String): PsiClass? =
        JavaPsiFacade.getInstance(project).findClass(qualifiedClassName, GlobalSearchScope.allScope(project))

    /**
     * 根据展示签名从类中找回对应方法，主要用于调用历史跳转。
     */
    fun findMethod(psiClass: PsiClass, methodName: String, methodSignature: String): PsiMethod? {
        val methods = psiClass.findMethodsByName(methodName, false)
        for (method in methods) {
            if (genMethodSignature(method) == methodSignature) {
                return method
            }
        }
        return null
    }

    /**
     * 生成便于 UI 展示和持久化匹配的方法签名。
     */
    fun genMethodSignature(method: PsiMethod): String {
        val sb = StringBuilder()
        sb.append(method.name)
        sb.append("(")
        val parameters = method.parameterList.parameters
        for (i in parameters.indices) {
            val type = parameters[i].type
            sb.append(type.presentableText)
            if (i < parameters.size - 1) sb.append(", ")
        }
        sb.append(")")
        val returnType = method.returnType
        if (returnType != null) {
            sb.append(": ").append(returnType.presentableText)
        }
        val exceptionTypes = method.throwsList.referencedTypes
        if (exceptionTypes.isNotEmpty()) {
            sb.append(" throws ")
            for (i in exceptionTypes.indices) {
                sb.append(exceptionTypes[i].presentableText)
                if (i < exceptionTypes.size - 1) sb.append(", ")
            }
        }
        return sb.toString()
    }

    /**
     * 返回包含内部类 $ 分隔符的 JVM 类名。
     */
    fun tryInnerClassName(psiClass: PsiClass): String =
        DebugToolsReadAction.compute { doTryInnerClassName(psiClass) }

    private fun doTryInnerClassName(psiClass: PsiClass): String {
        val originalClass = psiClass
        var currentClass: PsiClass? = psiClass
        val classNameBuilder = StringBuilder()
        while (currentClass != null) {
            if (classNameBuilder.isNotEmpty()) {
                classNameBuilder.insert(0, "$")
            }
            classNameBuilder.insert(0, currentClass.name)
            val parent = currentClass.parent
            if (parent is PsiClass) {
                currentClass = parent
            } else {
                break
            }
        }
        val psiFile = originalClass.containingFile
        if (psiFile is PsiJavaFile) {
            val packageName = psiFile.packageName
            if (packageName.isNotEmpty()) {
                classNameBuilder.insert(0, ".")
                classNameBuilder.insert(0, packageName)
            }
        }
        return classNameBuilder.toString()
    }

    /**
     * 从当前编辑器光标位置定位所在 Java 方法。
     */
    fun getCaretPsiMethod(e: AnActionEvent): PsiMethod? {
        val editor = e.getData(CommonDataKeys.EDITOR)
        val file = e.getData(CommonDataKeys.PSI_FILE)
        return PsiTreeUtil.getParentOfType(getElement(editor, file), PsiMethod::class.java)
    }

    fun getElement(editor: Editor?, file: PsiFile?): PsiElement? {
        if (editor == null || file == null) {
            return null
        }
        val caretModel = editor.caretModel
        val position = caretModel.offset
        return file.findElementAt(position)
    }

    /**
     * 生成 JVM 方法描述符，用于和运行时字节码方法精确匹配。
     */
    fun getMethodDescriptor(method: PsiMethod): String {
        val descriptor = StringBuilder("(")
        for (parameter in method.parameterList.parameters) {
            descriptor.append(toDescriptor(parameter.type))
        }
        descriptor.append(")")
        val returnType = method.returnType
        descriptor.append(if (returnType != null) toDescriptor(returnType) else "V")
        return descriptor.toString()
    }

    private fun toDescriptor(inputType: PsiType): String {
        val type = eraseGeneric(inputType)
        return when (type) {
            is PsiPrimitiveType -> when (type.canonicalText) {
                "boolean" -> "Z"
                "byte" -> "B"
                "char" -> "C"
                "short" -> "S"
                "int" -> "I"
                "long" -> "J"
                "float" -> "F"
                "double" -> "D"
                "void" -> "V"
                else -> throw IllegalArgumentException("Unknown primitive type: " + type.canonicalText)
            }
            is PsiArrayType -> "[" + toDescriptor(type.componentType)
            is PsiClassType -> {
                val className = type.rawType().canonicalText
                "L" + className.replace('.', '/') + ";"
            }
            else -> "L" + type.canonicalText.replace('.', '/') + ";"
        }
    }

    private fun eraseGeneric(type: PsiType): PsiType {
        if (type is PsiClassType) {
            val resolvedClass = type.resolve()
            if (resolvedClass != null && resolvedClass.typeParameters.isNotEmpty()) {
                val factory: PsiElementFactory = JavaPsiFacade.getElementFactory(resolvedClass.project)
                return factory.createType(resolvedClass)
            }
        }
        return type
    }
}
