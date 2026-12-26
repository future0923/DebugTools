package io.github.future0923.debug.tools.idea.search.utils

import com.intellij.lang.jvm.annotation.JvmAnnotationAttribute
import com.intellij.navigation.NavigationItem
import com.intellij.openapi.module.Module
import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiJvmMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifierList
import com.intellij.psi.impl.java.stubs.index.JavaAnnotationIndex
import com.intellij.psi.javadoc.PsiDocComment
import com.intellij.psi.search.GlobalSearchScope
import io.github.future0923.debug.tools.base.hutool.core.collection.CollUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.search.HttpUrlCustomRefAnnotation
import io.github.future0923.debug.tools.idea.search.annotations.PathMappingAnnotation
import io.github.future0923.debug.tools.idea.search.annotations.SpringControllerAnnotation
import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.search.enums.HttpMethodSpringAnnotation
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction

/**
 * 从 Spring MVC/WebFlux 注解中解析可跳转的 HTTP URL。
 */
object SpringUtils {
    private val CONTROLLER_ANNOTATIONS = setOf(
        "org.springframework.web.bind.annotation.RestController",
        "org.springframework.stereotype.Controller"
    )

    /**
     * 扫描模块中的 Controller，并返回该模块下所有请求入口。
     */
    fun getSpringRequestByModule(project: Project, module: Module): List<HttpUrlItem> {
        val moduleList: MutableList<HttpUrlItem> = ArrayList(0)
        val controllers = getAllControllerClass(project, module)
        if (controllers.isEmpty()) {
            return moduleList
        }
        controllers.forEach { controllerClass ->
            moduleList.addAll(getRequests(controllerClass, module))
        }
        return moduleList
    }

    private fun getAllControllerClass(project: Project, module: Module): List<PsiClass> {
        val allControllerClass: MutableSet<PsiClass> = LinkedHashSet()
        val resultScope = HttpUrlSearchScope.resultScope(module)
        val metadataScope = HttpUrlSearchScope.metadataScope(module)
        val supportedAnnotations = SpringControllerAnnotation.entries.toTypedArray()
        val consumerAnnotationQualifiedNames: MutableSet<String> = HashSet()

        // 组合 Controller 注解可能声明在依赖中，因此从完整元数据范围发现定义。
        for (controllerAnnotation: PathMappingAnnotation in supportedAnnotations) {
            val isFeign = SpringControllerAnnotation.FEIGN_CLIENT.shortName == controllerAnnotation.shortName
            if (isFeign && !DebugToolsGlobalSettingState.getInstance().searchFeignClients) {
                continue
            }
            val metadataAnnotations = safeGetAnnotations(project, controllerAnnotation.shortName, metadataScope)
            for (psiAnnotation in metadataAnnotations) {
                if (psiAnnotation.qualifiedName != controllerAnnotation.qualifiedName) {
                    continue
                }
                val psiClass = getAnnotatedClass(psiAnnotation) ?: continue
                if (psiClass.isAnnotationType) {
                    psiClass.qualifiedName?.let(consumerAnnotationQualifiedNames::add)
                }
            }

            // 标准 Controller 的实际使用处只从结果范围收集，避免关闭开关后返回依赖 endpoint。
            val psiAnnotations = safeGetAnnotations(project, controllerAnnotation.shortName, resultScope)
            for (psiAnnotation in psiAnnotations) {
                if (psiAnnotation.qualifiedName != controllerAnnotation.qualifiedName) {
                    continue
                }
                val psiClass = getAnnotatedClass(psiAnnotation) ?: continue
                if (psiClass.isAnnotationType) {
                    continue
                }
                allControllerClass.add(psiClass)
            }
        }

        if (CollUtil.isNotEmpty(consumerAnnotationQualifiedNames)) {
            for (consumerAnnotationQualifiedName in consumerAnnotationQualifiedNames) {
                val consumerAnnotationName = getShortName(consumerAnnotationQualifiedName) ?: continue
                val psiAnnotations = safeGetAnnotations(project, consumerAnnotationName, resultScope)
                for (psiAnnotation in psiAnnotations) {
                    if (psiAnnotation.qualifiedName != consumerAnnotationQualifiedName) {
                        continue
                    }
                    val psiClass = getAnnotatedClass(psiAnnotation) ?: continue
                    if (psiClass.isAnnotationType) {
                        continue
                    }
                    allControllerClass.add(psiClass)
                }
            }
        }
        return allControllerClass.toList()
    }

    /** 仅接受直接标注在 Java 类或注解类型上的索引结果。 */
    private fun getAnnotatedClass(psiAnnotation: PsiAnnotation): PsiClass? {
        val psiModifierList = psiAnnotation.parent as? PsiModifierList ?: return null
        return psiModifierList.parent as? PsiClass
    }

    /**
     * 安全读取注解索引；Dumb 模式下索引不可用，直接返回空结果。
     */
    fun safeGetAnnotations(
        project: Project,
        name: String,
        scope: GlobalSearchScope
    ): Collection<PsiAnnotation> {
        val dumbService = DumbService.getInstance(project)
        if (dumbService.isDumb) {
            return emptyList()
        }
        return DebugToolsReadAction.compute {
            JavaAnnotationIndex.getInstance().getAnnotations(name, project, scope)
        }
    }

    fun getShortName(qualifiedName: String?): String? {
        if (qualifiedName.isNullOrBlank()) {
            return null
        }
        val shortName = qualifiedName.substring(qualifiedName.lastIndexOf(".") + 1)
        return shortName.takeIf { it.isNotBlank() }
    }

    /**
     * 合并类级 RequestMapping 和方法级 Mapping。
     */
    fun getRequests(controllerPsiClass: PsiClass, module: Module): List<HttpUrlItem> {
        val httpUrlInfos: MutableList<HttpUrlItem> = ArrayList()
        val parentHttpUrlInfos = getClassRequests(controllerPsiClass, module)
        val childrenHttpUrlInfos: MutableList<HttpUrlItem> = ArrayList()
        val rootModuleName = ModuleUtilCore.findModuleForPsiElement(controllerPsiClass)?.name
        val rootClassName = controllerPsiClass.name
        val ownerQualifiedName = controllerPsiClass.qualifiedName

        val psiMethods = controllerPsiClass.allMethods
        for (psiMethod in psiMethods) {
            childrenHttpUrlInfos.addAll(
                getRequests(
                    psiMethod,
                    module,
                    rootModuleName,
                    rootClassName,
                    ownerQualifiedName,
                )
            )
        }

        if (parentHttpUrlInfos.isEmpty()) {
            httpUrlInfos.addAll(childrenHttpUrlInfos)
        } else {
            for (parentRequestInfo in parentHttpUrlInfos) {
                for (childrenRequestInfo in childrenHttpUrlInfos) {
                    val requestInfo = childrenRequestInfo.copyWithParent(parentRequestInfo)
                    httpUrlInfos.add(requestInfo)
                }
            }
        }
        return httpUrlInfos
    }

    /**
     * 解析类及其父类型上的标准或组合 RequestMapping，优先使用当前类声明。
     */
    private fun getClassRequests(controllerPsiClass: PsiClass, module: Module): List<HttpUrlItem> {
        val ownRequests = controllerPsiClass.modifierList?.annotations
            ?.flatMap { annotation -> getRequests(annotation, null, module) }
            .orEmpty()
        if (ownRequests.isNotEmpty()) {
            return ownRequests
        }

        val parentClasses = listOfNotNull(controllerPsiClass.superClass) + controllerPsiClass.interfaces
        for (parentClass in parentClasses) {
            val parentRequests = getClassRequests(parentClass, module)
            if (parentRequests.isNotEmpty()) {
                return parentRequests
            }
        }
        return emptyList()
    }

    @Suppress("UNCHECKED_CAST")
    private fun getRequests(
        psiAnnotation: PsiAnnotation,
        psiMethod: PsiMethod?,
        module: Module,
        resultModuleName: String? = module.name,
        rootClassName: String? = null,
        ownerQualifiedName: String? = null,
    ): List<HttpUrlItem> {
        var spring = HttpMethodSpringAnnotation.getByQualifiedName(psiAnnotation.qualifiedName)
        if (spring == null && psiAnnotation.resolveScope.isSearchInLibraries) {
            spring = HttpMethodSpringAnnotation.getByShortName(psiAnnotation.qualifiedName)
        }

        val methods: MutableSet<HttpMethod?> = HashSet()
        val paths: MutableList<String> = ArrayList()
        var refAnnotation: HttpUrlCustomRefAnnotation? = null

        if (spring == null) {
            refAnnotation = HttpUrlCustomRefAnnotation.findCustomAnnotation(psiAnnotation)
            if (refAnnotation == null) {
                return emptyList()
            }
            if (refAnnotation.methods.isEmpty()) {
                methods.add(HttpMethod.REQUEST)
            } else {
                methods.addAll(refAnnotation.methods)
            }
        } else {
            methods.add(spring.method)
        }

        var hasImplicitPath = true
        val attributes: List<JvmAnnotationAttribute> = psiAnnotation.attributes
        for (attribute in attributes) {
            val name = attribute.attributeName

            if (methods.contains(HttpMethod.REQUEST) && name == "method") {
                val value = AttributeUtil.getAttributeValue(attribute.attributeValue)
                if (value is String) {
                    methods.add(HttpMethod.parse(value))
                } else if (value is List<*>) {
                    value.forEach { raw ->
                        val item = raw?.toString() ?: return@forEach
                        val methodName = item.substring(item.lastIndexOf(".") + 1)
                        methods.add(HttpMethod.parse(methodName))
                    }
                }
            }

            if (name != "value" && name != "path") {
                continue
            }
            val value = AttributeUtil.getAttributeValue(attribute.attributeValue) ?: continue
            when (value) {
                is String -> paths.add(formatPath(value))
                is List<*> -> value.forEach { item -> paths.add(formatPath(item)) }
                else -> paths.add(formatPath(value))
            }
            hasImplicitPath = false
        }

        if (hasImplicitPath) {
            val loopPaths = refAnnotation?.paths
            // 自定义注解未显式声明路径时，使用注解配置路径或默认根路径。
            if (refAnnotation != null && !loopPaths.isNullOrEmpty()) {
                loopPaths.forEach { path -> paths.add(formatPath(path)) }
            } else {
                paths.add(StrUtil.SLASH)
            }
        }

        val requestInfos: MutableList<HttpUrlItem> = ArrayList(paths.size)
        val className = rootClassName
            ?: psiMethod?.let { (it as PsiJvmMember).containingClass }?.let { (it as NavigationItem).name }
        val methodName = psiMethod?.let { (it as NavigationItem).name }
        val comment = psiMethod?.let { getDocComment(it) }

        paths.forEach { path ->
            methods.forEach { method ->
                if (method == HttpMethod.REQUEST && methods.size > 1) {
                    return@forEach
                }
                requestInfos.add(
                    HttpUrlItem(
                        psiMethod,
                        method,
                        path,
                        resultModuleName,
                        className,
                        methodName,
                        comment,
                        ownerQualifiedName,
                    )
                )
            }
        }
        return requestInfos
    }

    /**
     * 规范化 Spring path，确保以 / 开头。
     */
    fun formatPath(path: Any?): String {
        if (path == null) {
            return StrUtil.SLASH
        }
        val currPath = path.toString()
        return if (currPath.startsWith(StrUtil.SLASH)) currPath else StrUtil.SLASH + currPath
    }

    private fun getRequests(
        method: PsiMethod,
        module: Module,
        resultModuleName: String?,
        rootClassName: String?,
        ownerQualifiedName: String?,
    ): List<HttpUrlItem> {
        val requestInfos: MutableList<HttpUrlItem> = ArrayList()
        AttributeUtil.getMethodAnnotations(method).forEach { annotation ->
            requestInfos.addAll(
                getRequests(
                    annotation,
                    method,
                    module,
                    resultModuleName,
                    rootClassName,
                    ownerQualifiedName,
                )
            )
        }
        return requestInfos
    }

    /** 保留原有入口，由统一搜索范围 helper 提供结果范围。 */
    fun getModuleScope(module: Module): GlobalSearchScope {
        return HttpUrlSearchScope.resultScope(module)
    }

    private fun getDocComment(psiMethod: PsiMethod?): String {
        if (psiMethod == null || !psiMethod.isValid) {
            return ""
        }
        val docComment: PsiDocComment = try {
            psiMethod.docComment ?: return ""
        } catch (_: Throwable) {
            return ""
        }
        if (!docComment.isValid) {
            return ""
        }
        return try {
            val descriptionElements = docComment.descriptionElements
            if (descriptionElements.isEmpty()) {
                return ""
            }
            val comment = descriptionElements
                .filterNotNull()
                .filter(PsiElement::isValid)
                .joinToString("") { it.text }
                .replace("*", "")
                .trim()
            if (comment.isEmpty()) {
                return ""
            }
            val lineBreak = comment.indexOf('\n')
            if (lineBreak > -1) comment.substring(0, lineBreak).trim() else comment
        } catch (_: Throwable) {
            ""
        }
    }
}
