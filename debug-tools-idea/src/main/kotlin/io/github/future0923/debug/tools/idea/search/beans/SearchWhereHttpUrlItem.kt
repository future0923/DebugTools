package io.github.future0923.debug.tools.idea.search.beans

import com.intellij.psi.PsiElement
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod

/**
 * HTTP URL 搜索中用于分组或占位的搜索项。
 */
class SearchWhereHttpUrlItem(
    psiElement: PsiElement?,
    method: HttpMethod?,
    urlPath: String?,
    moduleName: String?,
    className: String?,
    methodName: String?,
    comment: String?
) : HttpUrlItem(psiElement, method, urlPath, moduleName, className, methodName, comment) {

    override fun getName(): String = " "
}
