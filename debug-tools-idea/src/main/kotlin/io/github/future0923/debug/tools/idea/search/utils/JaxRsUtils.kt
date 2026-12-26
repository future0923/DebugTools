package io.github.future0923.debug.tools.idea.search.utils

import com.intellij.openapi.module.Module
import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifier
import com.intellij.psi.javadoc.PsiDocComment
import com.intellij.psi.search.searches.AnnotatedElementsSearch
import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction

/**
 * 从 JAX-RS 注解中解析可跳转的 HTTP URL。
 */
object JaxRsUtils {

    private val PATH_ANNOTATIONS = setOf(
        "jakarta.ws.rs.Path",
        "javax.ws.rs.Path",
    )

    private val HTTP_METHOD_ANNOTATIONS = mapOf(
        "jakarta.ws.rs.GET" to HttpMethod.GET,
        "jakarta.ws.rs.POST" to HttpMethod.POST,
        "jakarta.ws.rs.PUT" to HttpMethod.PUT,
        "jakarta.ws.rs.DELETE" to HttpMethod.DELETE,
        "jakarta.ws.rs.PATCH" to HttpMethod.PATCH,
        "jakarta.ws.rs.HEAD" to HttpMethod.HEAD,
        "jakarta.ws.rs.OPTIONS" to HttpMethod.OPTIONS,
        "javax.ws.rs.GET" to HttpMethod.GET,
        "javax.ws.rs.POST" to HttpMethod.POST,
        "javax.ws.rs.PUT" to HttpMethod.PUT,
        "javax.ws.rs.DELETE" to HttpMethod.DELETE,
        "javax.ws.rs.PATCH" to HttpMethod.PATCH,
        "javax.ws.rs.HEAD" to HttpMethod.HEAD,
        "javax.ws.rs.OPTIONS" to HttpMethod.OPTIONS,
    )

    private val METHOD_JAX_RS_ANNOTATIONS = PATH_ANNOTATIONS +
        HTTP_METHOD_ANNOTATIONS.keys +
        setOf(
            "jakarta.ws.rs.BeanParam",
            "jakarta.ws.rs.Consumes",
            "jakarta.ws.rs.CookieParam",
            "jakarta.ws.rs.DefaultValue",
            "jakarta.ws.rs.Encoded",
            "jakarta.ws.rs.FormParam",
            "jakarta.ws.rs.HeaderParam",
            "jakarta.ws.rs.MatrixParam",
            "jakarta.ws.rs.PathParam",
            "jakarta.ws.rs.Produces",
            "jakarta.ws.rs.QueryParam",
            "jakarta.ws.rs.core.Context",
            "javax.ws.rs.BeanParam",
            "javax.ws.rs.Consumes",
            "javax.ws.rs.CookieParam",
            "javax.ws.rs.DefaultValue",
            "javax.ws.rs.Encoded",
            "javax.ws.rs.FormParam",
            "javax.ws.rs.HeaderParam",
            "javax.ws.rs.MatrixParam",
            "javax.ws.rs.PathParam",
            "javax.ws.rs.Produces",
            "javax.ws.rs.QueryParam",
            "javax.ws.rs.core.Context",
        )

    private data class MethodDeclaration(
        val method: PsiMethod,
        val annotations: List<PsiAnnotation>,
    )

    /** 扫描模块中的 JAX-RS 根资源。 */
    fun getJaxRsRequestByModule(project: Project, module: Module): List<HttpUrlItem> {
        if (DumbService.getInstance(project).isDumb) {
            return emptyList()
        }
        return DebugToolsReadAction.compute {
            val roots = findRootResources(project, module)
            roots.flatMap { root -> getRequests(project, root) }
                .distinctBy { item ->
                    listOf(item.method, item.path, item.moduleName, rootIdentity(item), item.targetMethodIdentity)
                }
        }
    }

    /** 通过两个标准 Path 注解类查询直接标注的根资源。 */
    private fun findRootResources(project: Project, module: Module): List<PsiClass> {
        val resultScope = HttpUrlSearchScope.resultScope(module)
        val metadataScope = HttpUrlSearchScope.metadataScope(module)
        val javaPsiFacade = JavaPsiFacade.getInstance(project)
        return PATH_ANNOTATIONS.asSequence()
            .mapNotNull { qualifiedName -> javaPsiFacade.findClass(qualifiedName, metadataScope) }
            .flatMap { pathAnnotationClass ->
                AnnotatedElementsSearch.searchPsiClasses(pathAnnotationClass, resultScope)
                    .findAll()
                    .asSequence()
            }
            .filterNot(PsiClass::isAnnotationType)
            // 声明式 REST Client 接口本身就是 API 契约，仅排除不可直接使用的抽象类。
            .filterNot { psiClass ->
                !psiClass.isInterface && psiClass.hasModifierProperty(PsiModifier.ABSTRACT)
            }
            .distinct()
            .toList()
    }

    private fun getRequests(project: Project, root: PsiClass): List<HttpUrlItem> {
        val rootPathAnnotation = root.modifierList?.annotations
            ?.firstOrNull { annotation -> annotation.qualifiedName in PATH_ANNOTATIONS }
            ?: return emptyList()
        val rootPath = getPathValue(project, rootPathAnnotation) ?: return emptyList()
        val className = root.name
        val ownerQualifiedName = root.qualifiedName
        val moduleName = ModuleUtilCore.findModuleForPsiElement(root)?.name

        return root.allMethods
            .filter { method -> root.findMethodBySignature(method, true) == method }
            .flatMap { method ->
                resolveMethodDeclarations(method).flatMap { declaration ->
                    createRequests(
                        project,
                        declaration,
                        rootPath,
                        moduleName,
                        className,
                        ownerQualifiedName,
                    )
                }
            }
    }

    /**
     * 当前方法声明了任意 JAX-RS 注解时只使用当前声明；完全未声明时才查找父方法。
     */
    private fun resolveMethodDeclarations(method: PsiMethod): List<MethodDeclaration> {
        val directAnnotations = getDirectJaxRsAnnotations(method)
        if (directAnnotations.isNotEmpty()) {
            return listOf(MethodDeclaration(method, directAnnotations))
        }
        return method.findSuperMethods()
            .flatMap(::resolveMethodDeclarations)
            .distinctBy(MethodDeclaration::method)
    }

    private fun getDirectJaxRsAnnotations(method: PsiMethod): List<PsiAnnotation> {
        return method.modifierList.annotations.filter { annotation ->
            annotation.qualifiedName in METHOD_JAX_RS_ANNOTATIONS
        }
    }

    private fun createRequests(
        project: Project,
        declaration: MethodDeclaration,
        rootPath: String,
        moduleName: String?,
        className: String?,
        ownerQualifiedName: String?,
    ): List<HttpUrlItem> {
        val methods = declaration.annotations.mapNotNull { annotation ->
            HTTP_METHOD_ANNOTATIONS[annotation.qualifiedName]
        }
        if (methods.isEmpty()) {
            return emptyList()
        }

        val pathAnnotation = declaration.annotations
            .firstOrNull { annotation -> annotation.qualifiedName in PATH_ANNOTATIONS }
        val childPath = if (pathAnnotation == null) {
            ""
        } else {
            getPathValue(project, pathAnnotation) ?: return emptyList()
        }
        val path = combinePaths(rootPath, childPath)
        val method = declaration.method
        val comment = getDocComment(method)

        return methods.distinct().map { httpMethod ->
            HttpUrlItem(
                method,
                httpMethod,
                path,
                moduleName,
                className,
                method.name,
                comment,
                ownerQualifiedName,
            )
        }
    }

    private fun rootIdentity(item: HttpUrlItem): String? {
        return item.ownerQualifiedName ?: item.className
    }

    /** 优先读取 JVM 注解常量值，再用公开 PSI 常量求值处理引用与字符串拼接。 */
    private fun getPathValue(project: Project, annotation: PsiAnnotation): String? {
        val jvmValue = annotation.attributes
            .firstOrNull { attribute -> attribute.attributeName == "value" }
            ?.attributeValue
            ?.let(AttributeUtil::getAttributeValue)
        if (jvmValue is String) {
            return jvmValue
        }

        val value = annotation.findAttributeValue("value") ?: return null
        return JavaPsiFacade.getInstance(project)
            .constantEvaluationHelper
            .computeConstantExpression(value) as? String
    }

    /** 合并类级和方法级路径，仅折叠模板表达式之外的重复斜杠。 */
    private fun combinePaths(parent: String, child: String): String {
        val rawPath = "/${parent.trim().trim('/')}/${child.trim().trim('/')}"
        val normalized = StringBuilder(rawPath.length)
        var templateDepth = 0
        var previousSlash = false
        rawPath.forEach { character ->
            when (character) {
                '{' -> templateDepth++
                '}' -> if (templateDepth > 0) templateDepth--
            }
            if (character == '/' && templateDepth == 0) {
                if (!previousSlash) {
                    normalized.append(character)
                }
                previousSlash = true
            } else {
                normalized.append(character)
                previousSlash = false
            }
        }
        val path = normalized.toString().trimEnd('/')
        return path.ifEmpty { "/" }
    }

    /** 安全提取 JavaDoc 首行，解析失败时不影响 URL 搜索。 */
    private fun getDocComment(method: PsiMethod): String {
        if (!method.isValid) {
            return ""
        }
        val docComment: PsiDocComment = method.docComment ?: return ""
        if (!docComment.isValid) {
            return ""
        }
        return docComment.descriptionElements
            .filter(PsiElement::isValid)
            .joinToString("") { element -> element.text }
            .replace("*", "")
            .trim()
            .lineSequence()
            .firstOrNull()
            ?.trim()
            .orEmpty()
    }
}
