package io.github.future0923.debug.tools.idea.mcp.tools.httprequests

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.utils.DebugToolsIdeaClassUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.*
import java.net.URI

/** 输入均为显式 HTTP 参数；生成阶段只解析 PSI，不发送网络请求。 */
internal object BuildControllerHttpRequestTool : DebugToolsMcpToolDefinition {
    override val name = "build_controller_http_request"
    override val description = "Build a Spring Controller HTTP request and shell-quoted curl from source PSI and explicit baseUrl/path/query/header/body inputs. Does not execute it. Uses the first declared annotation mapping; inspect generated URL/method before execution. HTTP port must come from application configuration, not the agent HTTP port."
    override val properties = McpArguments.schema(""""className":{"type":"string"},"methodName":{"type":"string"},"parameterTypes":{"type":"array","items":{"type":"string"}},"baseUrl":{"type":"string"},"path":{"type":"object","additionalProperties":{"type":"string"}},"query":{"type":"object","additionalProperties":{"type":"string"}},"headers":{"type":"object","additionalProperties":{"type":"string"}},"body":{"type":"string","maxLength":1048576},"bodyMode":{"type":"string","enum":["NONE","JSON","TEXT","XML"],"default":"NONE"}""")
    override val required = setOf("className","methodName","baseUrl")
    override fun execute(project: Project, args: McpArguments): Any {
        val base = URI(args.text("baseUrl",true)!!)
        require(base.scheme in setOf("http","https") && !base.host.isNullOrBlank() && base.rawQuery == null && base.fragment == null && base.userInfo == null) { "Provide an explicit HTTP(S) application baseUrl" }
        val types = args.strings("parameterTypes")
        val mode = args.text("bodyMode") ?: "NONE"
        val text = args.rawText("body").orEmpty()
        val body = when(mode) { "NONE" -> { require(text.isEmpty()) { "Specify bodyMode for body" }; ControllerHttpBody.none() }; "JSON" -> ControllerHttpBody.json(text); "TEXT" -> ControllerHttpBody.text(text); "XML" -> ControllerHttpBody.xml(text); else -> throw IllegalArgumentException("Invalid bodyMode") }
        val input = ControllerHttpInput(args.stringMap("path"),args.stringMap("query"),args.stringMap("headers"),body)
        val request = DebugToolsReadAction.compute {
            val clazz = DebugToolsIdeaClassUtil.findClass(project,args.text("className",true)!!) ?: throw IllegalArgumentException("Source class not found")
            val methods = clazz.findMethodsByName(args.text("methodName",true)!!,false).filter { method ->
                !args.values.containsKey("parameterTypes") || method.parameterList.parameters.map { it.type.canonicalText.substringBefore('<') } == types
            }
            require(methods.size == 1) { "Method is missing or ambiguous; provide fully qualified parameterTypes (including [] for no arguments)" }
            ControllerHttpRequestBuilder.build(methods.single(),input,base.scheme,base.host,
                (if(base.port > 0) base.port else if(base.scheme == "https")443 else 80).toString(),base.path.orEmpty())
                ?: throw IllegalArgumentException("No supported Spring mapping found")
        }
        require(!request.url.contains('{') && !request.url.contains('}')) { "Unresolved path variables; provide path values" }
        return mapOf("request" to mapOf("method" to request.method.name, "url" to request.url, "headers" to request.httpClientHeaders(), "body" to request.body),
            "curl" to ControllerHttpCurlBuilder.build(request), "executed" to false, "mappingSelection" to "FIRST_DECLARED_MAPPING")
    }
}

internal object ExecuteHttpRequestTool : DebugToolsMcpToolDefinition {
    override val name = "execute_http_request"
    override val description = "Send one real HTTP request to an explicit application URL through its HTTP filters/security/serialization. Does not invoke Java reflectively. No redirect or automatic retry. A timeout means outcome unknown, so do not repeat write requests automatically."
    override val properties = McpArguments.schema(""""url":{"type":"string"},"method":{"type":"string","enum":["GET","HEAD","POST","PUT","PATCH","DELETE","OPTIONS","TRACE"]},"headers":{"type":"object","additionalProperties":{"type":"string"}},"body":{"type":"string","maxLength":1048576},"timeoutMillis":{"type":"integer","minimum":1,"maximum":120000,"default":30000},"maxResponseBytes":{"type":"integer","minimum":1,"maximum":1048576,"default":65536}""")
    override val required = setOf("url","method")
    override fun execute(project: Project, args: McpArguments): Any = McpHttpTransport.execute(args.text("url",true)!!,args.text("method",true)!!,
        args.stringMap("headers"),args.rawText("body"),args.integer("timeoutMillis",30000,1,120000),args.integer("maxResponseBytes",65536,1,1048576))
}
