package io.github.future0923.debug.tools.idea.mcp.tools.connectionmanagement

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.common.protocal.packet.request.ServerCloseRequestPacket
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** 连接操作串行化在项目服务内，避免并发连接同一 endpoint 留下多个 client。 */
@Service(Service.Level.PROJECT)
internal class McpConnectionManagementService {
    @Synchronized fun execute(project: Project, args: McpArguments): Any {
        val state = ProjectState.getInstance(project)
        val action = args.text("action",true)!!
        require(action in setOf("CONNECT_REMOTE","RECONNECT","DISCONNECT","STOP_AGENT")) { "Invalid connection action" }
        val existing = if (action == "CONNECT_REMOTE") null else state.getConnectionInfo(args.text("connectionId",true)!!)
            ?: throw McpToolException(DebugToolsMcpError("CONNECTION_NOT_FOUND","Selected connection was not found"))
        if (existing?.k8sMetadata != null) throw McpToolException(DebugToolsMcpError("K8S_TUNNEL_REQUIRED","Use K8s connection lifecycle operations for a tunnel-backed connection"))
        if (action == "DISCONNECT") {
            state.disconnectConnection(existing!!.connectionId)
            return mapOf("connectionId" to existing.connectionId,"state" to existing.client.state.name,"agentStopped" to false)
        }
        if (action == "STOP_AGENT") {
            require(existing!!.client.isActive) { "Connection is not active" }
            existing.client.send(ServerCloseRequestPacket())
            // 协议没有停止确认包；不能把入发送队列视为 agent 已停止。
            return mapOf("connectionId" to existing.connectionId,"state" to "STOP_REQUESTED","confirmedStopped" to false)
        }
        val host = existing?.host ?: args.text("host",true)!!
        val tcpPort = existing?.port ?: args.integer("tcpPort",0,1,65535)
        val httpPort = existing?.httpPort ?: args.integer("httpPort",0,1,65535)
        require(tcpPort in 1..65535 && httpPort in 1..65535) { "Explicit tcpPort and httpPort are required" }
        val waitMillis = args.integer("waitMillis",5000,0,30000)
        val uri = URI("http",null,host,httpPort,"/getApplicationName",null,null)
        val nameResponse = AgentHttpClient.request(uri,null,5000,16384)
        if (nameResponse.status !in 200..299) throw AgentHttpException("AGENT_HTTP_ERROR","Cannot read target application name",nameResponse.status)
        val name = nameResponse.body.trim()
        require(name.isNotBlank() && name.length <= 4096) { "Agent application name is empty or too long" }
        val id = existing?.connectionId ?: "remote:$host:$tcpPort"
        val previous = state.getConnectionInfo(id)
        if (previous?.client?.isActive == true) return mapOf("connectionId" to id,"state" to "CONNECTED","reused" to true)
        val headers = previous?.headerMap?.toMap().orEmpty()
        if (previous != null) state.closeConnection(id)
        val info = state.createConnectionInfo(name,existing?.pid,host,tcpPort,httpPort,id,existing?.source ?: ProjectState.ConnectionSource.REMOTE,args.text("remark") ?: existing?.remark)
        info.headerMap.putAll(headers)
        state.upsertConnectionInfo(info)
        val completed = CompletableFuture<Boolean>()
        try { info.client.connect(Runnable { completed.complete(true) },Runnable { info.client.markConnectFailed(); completed.complete(false) }) }
        catch (error: Exception) { state.stopConnection(id); throw error }
        val connected = try { if(waitMillis == 0) info.client.isActive else completed.get(waitMillis.toLong(),TimeUnit.MILLISECONDS) }
        catch (_: TimeoutException) { false }
        return mapOf("connectionId" to id,"applicationName" to name,"state" to info.client.state.name,"connected" to connected,
            "waitExpired" to !completed.isDone,"host" to host,"tcpPort" to tcpPort,"httpPort" to httpPort,
            "defaultLoaderReset" to true,"nextAction" to if(connected) "GET_AGENT_CAPABILITIES" else "GET_DEBUG_TOOLS_STATUS")
    }
}

internal object ManageDebugToolsConnectionTool : DebugToolsMcpToolDefinition {
    override val name = "manage_debug_tools_connection"
    override val description = "CONNECT_REMOTE using explicit host/tcpPort/httpPort, RECONNECT a known connection, DISCONNECT only the client, or STOP_AGENT (request only, no stop acknowledgement). Never starts a JVM. Retains connection status after timeout. K8s tunnels require their own lifecycle."
    override val properties = McpArguments.schema(""""action":{"type":"string","enum":["CONNECT_REMOTE","RECONNECT","DISCONNECT","STOP_AGENT"]},"host":{"type":"string"},"tcpPort":{"type":"integer","minimum":1,"maximum":65535},"httpPort":{"type":"integer","minimum":1,"maximum":65535},"remark":{"type":"string"},"waitMillis":{"type":"integer","minimum":0,"maximum":30000,"default":5000}""")
    override val required = setOf("action")
    override fun execute(project: Project,args:McpArguments):Any = project.getService(McpConnectionManagementService::class.java).execute(project,args)
}

internal object ManageConnectionContextTool : DebugToolsMcpToolDefinition {
    override val name = "manage_connection_context"
    override val description = "GET or UPDATE selected connection headers/default ClassLoader/Method Around. UPDATE replaces only provided fields; empty headers clear them, null loader/Around clears that default. Loader is validated against the agent, Around against project files. Global headers remain separately applied by invocation."
    override val properties = McpArguments.schema(""""action":{"type":"string","enum":["GET","UPDATE"],"default":"GET"},"headers":{"type":"object","additionalProperties":{"type":"string"}},"classLoaderIdentity":{"type":["string","null"]},"methodAroundName":{"type":["string","null"]}""")
    override fun execute(project: Project,args:McpArguments):Any {
        val action=args.text("action") ?: "GET"
        require(action in setOf("GET","UPDATE")) { "Invalid context action" }
        val info=args.connection(project)
        val settings=DebugToolsGlobalSettingState.getInstance()
        if(action == "UPDATE") {
            val headers=if(args.values.containsKey("headers")) args.stringMap("headers") else null
            val loaderId=args.text("classLoaderIdentity")
            val loader=loaderId?.let { id ->
                val response=AgentHttpClient.request(info,"/allClassLoader")
                AgentHttpClient.requireSuccess(response)
                val loaders=DebugToolsJsonUtils.toBean(response.body,AllClassLoaderRes::class.java)
                loaders.itemList.firstOrNull { it.identity == id } ?: throw IllegalArgumentException("ClassLoader is not present in selected agent")
            }
            val around=args.text("methodAroundName")
            if(around != null) MethodAroundScriptService.read(project,around).getOrThrow()
            val state=ProjectState.getInstance(project)
            // 所有输入校验成功后再写入，避免错误请求造成部分设置变化。
            synchronized(state) {
                if(state.getConnectionInfo(info.connectionId) !== info) throw McpToolException(DebugToolsMcpError("CONNECTION_CHANGED","Connection changed during validation"))
                if(headers != null) state.setConnectionHeaders(info.connectionId,headers)
                if(args.values.containsKey("classLoaderIdentity")) state.setDefaultClassLoader(info.connectionId,loader)
                if(args.values.containsKey("methodAroundName")) settings.setDefaultMethodAroundName(info.connectionId,around)
            }
        }
        return mapOf("connectionId" to info.connectionId,"headers" to info.headerMap.toMap(),"defaultClassLoader" to info.defaultClassLoader,
            "methodAroundName" to settings.getDefaultMethodAroundName(info.connectionId))
    }
}
