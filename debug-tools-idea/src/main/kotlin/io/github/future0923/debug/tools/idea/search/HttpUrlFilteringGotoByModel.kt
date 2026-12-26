package io.github.future0923.debug.tools.idea.search

import com.intellij.ide.util.gotoByName.FilteringGotoByModel
import com.intellij.navigation.ChooseByNameContributor
import com.intellij.navigation.NavigationItem
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.NlsContexts
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import org.jetbrains.annotations.Nls

/**
 * HTTP URL 搜索的 ChooseByName 模型，负责展示名称和候选过滤。
 */
class HttpUrlFilteringGotoByModel(
    project: Project,
    contributors: Array<ChooseByNameContributor>
) : FilteringGotoByModel<HttpMethod>(project, contributors), DumbAware {

    override fun filterValueFor(item: NavigationItem): HttpMethod? {
        return (item as? HttpUrlItem)?.method
    }

    override fun getPromptText(): @Nls(capitalization = Nls.Capitalization.Sentence) String {
        return DebugToolsBundle.message("http.url.filtering.goto.by.model.prompt")
    }

    override fun getNotInMessage(): @NlsContexts.Label String {
        return DebugToolsBundle.message("http.url.filtering.goto.by.model.no.matches.in.project", project.name)
    }

    override fun getNotFoundMessage(): @NlsContexts.Label String {
        return DebugToolsBundle.message("http.url.filtering.goto.by.model.no.matches")
    }

    override fun getCheckBoxName(): @NlsContexts.Label String? = null

    override fun loadInitialCheckBoxState(): Boolean = true

    override fun saveInitialCheckBoxState(state: Boolean) = Unit

    override fun getSeparators(): Array<String> = arrayOf(StrUtil.SLASH, "?")

    override fun getFullName(element: Any): String? = getElementName(element)

    override fun willOpenEditor(): Boolean = true

}
