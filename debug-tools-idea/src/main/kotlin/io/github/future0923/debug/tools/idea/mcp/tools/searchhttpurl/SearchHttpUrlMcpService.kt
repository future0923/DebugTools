package io.github.future0923.debug.tools.idea.mcp.tools.searchhttpurl

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.search.HttpUrlIndexService

internal object SearchHttpUrlMcpService {
    fun search(project: Project, request: SearchHttpUrlMcpRequest): SearchHttpUrlMcpResult {
        val items = HttpUrlIndexService.getInstance(project).search(request.path, request.method, request.moduleName, request.limit)
        return SearchHttpUrlMcpResult(
            count = items.size,
            indexState = "READY",
            items = items.map { item ->
                SearchHttpUrlItem(item.method?.name, item.path, item.moduleName, item.className, item.methodName, item.targetMethodIdentity, item.comment)
            },
        )
    }
}

internal data class SearchHttpUrlMcpRequest(val path: String?, val method: String?, val moduleName: String?, val limit: Int)
internal data class SearchHttpUrlMcpResult(val count: Int, val items: List<SearchHttpUrlItem>, val indexState: String)
internal data class SearchHttpUrlItem(val method: String?, val path: String?, val moduleName: String?, val className: String?, val methodName: String?, val targetMethodIdentity: String?, val comment: String?)
