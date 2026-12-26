package io.github.future0923.debug.tools.idea.mcp.tools.releaserunresults

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 根缓存定向释放，不把字段路径或空列表扩大为全局清理。 */
internal object ReleaseRunResultsTool : DebugToolsMcpToolDefinition {
    override val name = "release_run_results"
    override val description = "Release explicitly selected result/trace root offsetPaths from the agent. Per-root removed=false means absent/already released. Does not cancel running methods or remove invocation response metadata."
    override val properties = McpArguments.schema(""""offsetPaths":{"type":"array","minItems":1,"maxItems":100,"items":{"type":"string","maxLength":512}}""")
    override val required = setOf("offsetPaths")
    override fun execute(project: Project, args: McpArguments): Any? {
        val paths = args.strings("offsetPaths", true)
        require(paths.all { it.length <= 512 && !it.contains('/') }) { "Provide only root offsetPaths, without field segments" }
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/result/release", mapOf("offsetPaths" to paths)))
    }
}
