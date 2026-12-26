package io.github.future0923.debug.tools.idea.search

import com.intellij.navigation.ChooseByNameContributor
import com.intellij.navigation.NavigationItem
import com.intellij.openapi.project.Project

/**
 * 为 Search Everywhere/Goto by Name 提供 HTTP URL 候选项。
 */
class HttpUrlContributor : ChooseByNameContributor {

    private var searchIndex: HttpUrlSearchIndex = HttpUrlSearchIndex.EMPTY

    override fun getNames(project: Project, includeNonProjectItems: Boolean): Array<String> {
        searchIndex = HttpUrlIndexService.getInstance(project).getIndex()
        return searchIndex.names()
    }

    override fun getItemsByName(
        name: String,
        pattern: String,
        project: Project,
        includeNonProjectItems: Boolean
    ): Array<NavigationItem> {
        val items = searchIndex.items(name)
        val searchPattern = HttpUrlSearchPattern.current(project, pattern)
        return items.filter(searchPattern::matches).toTypedArray()
    }
}
