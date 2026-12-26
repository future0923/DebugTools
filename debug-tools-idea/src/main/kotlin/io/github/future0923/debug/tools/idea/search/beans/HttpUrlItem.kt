package io.github.future0923.debug.tools.idea.search.beans

import com.intellij.navigation.ItemPresentation
import com.intellij.navigation.NavigationItem
import com.intellij.openapi.application.ApplicationManager
import com.intellij.pom.Navigatable
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiMethod
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import javax.swing.Icon

/**
 * “Search HTTP URL” 弹窗中的一条可导航请求记录。
 */
open class HttpUrlItem(
    psiElement: PsiElement?,
    method: HttpMethod?,
    urlPath: String?,
    val moduleName: String?,
    val className: String?,
    val methodName: String?,
    val comment: String?,
    val ownerQualifiedName: String? = null,
) : NavigationItem {

    val psiMethod: PsiMethod? = psiElement as? PsiMethod

    /** 跨 module resolve context 稳定标识同一个实际方法声明。 */
    val targetMethodIdentity: String? = psiMethod?.let { method ->
        val declaringClass = method.containingClass?.qualifiedName
            ?: method.containingClass?.name
            ?: ""
        val parameters = method.parameterList.parameters.joinToString(",") { parameter ->
            parameter.type.canonicalText
        }
        "$declaringClass#${method.name}($parameters)"
    }

    var method: HttpMethod? = method
        private set
    var path: String? = urlPath
        private set

    private val navigationElement: Navigatable? = psiElement as? Navigatable

    /**
     * 弹窗主文本，附带方法 JavaDoc 摘要用于区分相似路径。
     */
    override fun getName(): String {
        val p = path ?: ""
        return p + if (StrUtil.isNotBlank(comment)) " [${StrUtil.subPre(comment, 40)}]" else ""
    }

    override fun getPresentation(): ItemPresentation {
        return object : ItemPresentation {
            override fun getPresentableText(): String {
                val p = path ?: ""
                return p + if (StrUtil.isNotBlank(comment)) " [${StrUtil.subPre(comment, 40)}]" else ""
            }

            override fun getLocationString(): String {
                var location = ""
                if (StrUtil.isNotBlank(className)) {
                    location = className ?: ""
                }
                if (StrUtil.isNotBlank(methodName)) {
                    location += "#$methodName"
                }
                location = "($location)"
                if (StrUtil.isNotBlank(moduleName)) {
                    location += " in Module '$moduleName'"
                }
                return location
            }

            override fun getIcon(unused: Boolean): Icon {
                return HttpMethod.getIcon(method)
            }
        }
    }

    override fun navigate(requestFocus: Boolean) {
        navigationElement?.let { navigatable ->
            navigatable.navigate(requestFocus)
            ApplicationManager.getApplication().invokeLater {
                DebugToolsPlatformCompat.runReadAction {
                    // 部分导航目标首次打开后才变为可导航，这里在 UI 队列中做一次补偿跳转。
                    if (navigatable is PsiElement && !navigatable.isValid) {
                        return@runReadAction
                    }
                    if (!navigatable.canNavigate()) {
                        return@runReadAction
                    }
                    navigatable.navigate(requestFocus)
                }
            }
        }
    }

    override fun canNavigate(): Boolean {
        val element = navigationElement ?: return false
        if (element is PsiElement && !element.isValid) {
            return false
        }
        return element.canNavigate()
    }

    override fun canNavigateToSource(): Boolean = true

    /**
     * 类级和方法级 Mapping 做笛卡尔组合时复制方法记录。
     */
    fun copyWithParent(parent: HttpUrlItem?): HttpUrlItem {
        val requestInfo = HttpUrlItem(
            psiMethod,
            method,
            path,
            moduleName,
            className,
            methodName,
            comment,
            ownerQualifiedName,
        )
        if (parent != null) {
            requestInfo.setParent(parent)
        }
        return requestInfo
    }

    /**
     * 合并类级 Mapping：方法级未指定 HTTP method 时继承父级 method。
     */
    fun setParent(parent: HttpUrlItem) {
        if ((method == null || method == HttpMethod.REQUEST) && parent.method != null) {
            setMethod(parent.method)
        }
        var parentPath = parent.path
        if (parentPath != null && parentPath.endsWith(StrUtil.SLASH)) {
            parentPath = parentPath.substring(0, parentPath.length - 1)
        }
        setPath((parentPath ?: "") + (path ?: ""))
    }

    fun setMethod(method: HttpMethod?) {
        this.method = method
    }

    fun setPath(path: String) {
        var currentPath = path.trim()
        if (!currentPath.startsWith(StrUtil.SLASH)) {
            currentPath = StrUtil.SLASH + currentPath
        }
        currentPath = currentPath.replace("//", StrUtil.SLASH)
        this.path = currentPath
    }

    override fun equals(other: Any?): Boolean {
        if (other !is HttpUrlItem) return false
        return method == other.method &&
                path == other.path &&
                moduleName == other.moduleName &&
                className == other.className &&
                methodName == other.methodName &&
                ownerQualifiedName == other.ownerQualifiedName
    }

    override fun hashCode(): Int {
        var result = method?.hashCode() ?: 0
        result = 31 * result + (path?.hashCode() ?: 0)
        result = 31 * result + (moduleName?.hashCode() ?: 0)
        result = 31 * result + (className?.hashCode() ?: 0)
        result = 31 * result + (methodName?.hashCode() ?: 0)
        result = 31 * result + (ownerQualifiedName?.hashCode() ?: 0)
        return result
    }
}
