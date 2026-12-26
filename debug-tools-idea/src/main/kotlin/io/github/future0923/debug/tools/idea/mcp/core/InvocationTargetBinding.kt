package io.github.future0923.debug.tools.idea.mcp.core

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpInvokeRequest

/** 仅在已探测到 agent 支持服务端约束时发送实例 ID；旧 agent 明确使用较弱绑定。 */
internal object InvocationTargetBinding {
    fun bind(project:Project,request:DebugToolsMcpInvokeRequest):DebugToolsMcpInvokeRequest {
        val connection=McpArguments(mapOf("connectionId" to request.connectionId)).connection(project)
        if(connection.httpPort==null) {
            require(request.agentInstanceId==null) { "Agent instance binding requires HTTP capabilities" }
            return request.copy(connectionId=connection.connectionId)
        }
        val response=AgentHttpClient.request(connection,"/capabilities",emptyMap<String,Any>())
        if(response.status==404 && request.agentInstanceId==null)return request.copy(connectionId=connection.connectionId)
        AgentHttpClient.requireSuccess(response)
        val capabilities=response.objectBody()
        val supported=(capabilities["capabilities"] as? Map<*,*>)?.get("invocation.targetBinding")==true
        if(!supported) {
            if(request.agentInstanceId!=null)throw McpToolException(DebugToolsMcpError("CAPABILITY_UNAVAILABLE","Agent cannot enforce requested invocation instance binding"))
            return request.copy(connectionId=connection.connectionId)
        }
        val actual=capabilities["agentInstanceId"] as? String ?: throw AgentHttpException("INVALID_CAPABILITIES","Agent omitted instance ID")
        if(request.agentInstanceId!=null && request.agentInstanceId!=actual)throw McpToolException(DebugToolsMcpError("TARGET_INSTANCE_CHANGED","Selected JVM instance changed before invocation"))
        return request.copy(connectionId=connection.connectionId,agentInstanceId=actual)
    }
}
