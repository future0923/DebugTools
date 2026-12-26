package io.github.future0923.debug.tools.idea.mcp.tools.agentoperations

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.util.UUID

/** 写操作只提交一次；网络异常保留 ID，后续 GET 绝不重新提交。 */
internal object AgentOperationClient {
    fun submit(project:Project,args:McpArguments,kind:String,payload:Map<String,Any?>):Any {
        val wait=args.integer("waitMillis",0,0,30000)
        val connection=args.connection(project)
        val capabilities=AgentHttpClient.request(connection,"/capabilities",emptyMap<String,Any>())
        AgentHttpClient.requireSuccess(capabilities)
        val agentId=capabilities.objectBody()["agentInstanceId"] as? String ?: throw AgentHttpException("CAPABILITY_UNAVAILABLE","Agent does not report an instance identity")
        val expected=args.text("agentInstanceId")
        require(expected==null || expected==agentId) { "Selected agent instance changed" }
        val id=args.text("operationId") ?: "op_${System.currentTimeMillis()}_${UUID.randomUUID()}"
        require(id.matches(Regex("op_[0-9]{13}_[0-9a-f-]{36}"))) { "Invalid operationId" }
        val request=payload + mapOf("action" to "SUBMIT","kind" to kind,"classLoaderIdentity" to args.text("classLoaderIdentity",true),"agentInstanceId" to agentId,"operationId" to id)
        try {
            val submitted=AgentHttpClient.requireSuccess(AgentHttpClient.request(connection,"/operations",request))
            val result=if(wait>0) query(connection,id,agentId,wait) else submitted
            return mapOf("connectionId" to connection.connectionId,"agentInstanceId" to agentId,"operationId" to id,"operation" to result)
        } catch(error:AgentHttpException) {
            throw McpToolException(DebugToolsMcpError(error.code,error.message.orEmpty(),details=mapOf("operationId" to id,"agentInstanceId" to agentId,"agentDetails" to error.details)))
        } catch(error:Exception) {
            throw McpToolException(DebugToolsMcpError("OPERATION_OUTCOME_UNKNOWN","Operation response unavailable; query this operation ID before considering any new execution",nextAction="GET_AGENT_OPERATION",
                details=mapOf("operationId" to id,"agentInstanceId" to agentId,"connectionId" to connection.connectionId,"cause" to error.toString())))
        }
    }
    fun query(connection:ProjectState.ConnectionInfo,id:String,agentId:String,waitMillis:Int):Any? {
        val deadline=System.nanoTime()+waitMillis*1_000_000L
        while(true) {
            val remaining=((deadline-System.nanoTime())/1_000_000L).toInt()
            val response=AgentHttpClient.request(connection,"/operations",mapOf("action" to "GET","operationId" to id,"agentInstanceId" to agentId),if(waitMillis==0)5000 else remaining.coerceIn(1,5000))
            val result=AgentHttpClient.requireSuccess(response)
            if(response.objectBody()["state"] !in setOf("QUEUED","RUNNING") || System.nanoTime()>=deadline) return result
            Thread.sleep(minOf(200L,((deadline-System.nanoTime())/1_000_000L).coerceAtLeast(1)))
        }
    }
    val common=""""classLoaderIdentity":{"type":"string"},"agentInstanceId":{"type":"string"},"operationId":{"type":"string","description":"Optional retained operation ID; never reuse with different input."},"waitMillis":{"type":"integer","minimum":0,"maximum":30000,"default":0}"""
    val files=""""files":{"type":"object","minProperties":1,"maxProperties":32,"additionalProperties":{"type":"string","maxLength":1048576}}"""
    fun files(args:McpArguments):Map<String,String> = args.stringMap("files",32,1048576).also { require(it.isNotEmpty()) { "files is required" } }
}

internal object ExecuteGroovyScriptTool:DebugToolsMcpToolDefinition {
    override val name="execute_groovy_script"
    override val description="Execute Groovy once in an explicit ClassLoader, with isolated script loader and recoverable operation ID. Script can change application state. Query get_agent_operation after timeout; do not resubmit under a new ID. Object results expose offsetPath."
    override val properties=McpArguments.schema(AgentOperationClient.common+""", "script":{"type":"string","maxLength":262144}""")
    override val required=setOf("classLoaderIdentity","script")
    override fun execute(project:Project,args:McpArguments):Any {
        val script=args.text("script",true)!!;require(script.length<=262144) { "Script exceeds 256 KiB" }
        return AgentOperationClient.submit(project,args,"GROOVY",mapOf("script" to script))
    }
}
internal object DeployResourcesTool:DebugToolsMcpToolDefinition {
    override val name="deploy_resources"
    override val description="Write explicit base64 resource files under the selected loader's sole configured watchResources root. Rejects traversal/symlinks/class files. Returns per-file bytes/hash evidence; file write success does not confirm framework reload. Asynchronous operation supports query recovery."
    override val properties=McpArguments.schema(AgentOperationClient.common+","+AgentOperationClient.files)
    override val required=setOf("classLoaderIdentity","files")
    override fun execute(project:Project,args:McpArguments):Any=AgentOperationClient.submit(project,args,"RESOURCES",mapOf("files" to AgentOperationClient.files(args)))
}
internal object CompileAndDeployJavaTool:DebugToolsMcpToolDefinition {
    override val name="compile_and_deploy_java"
    override val description="Compile Java sources (files map: fully-qualified class name to source) in selected JVM. deploy=false only compiles; deploy=true redefines only already-loaded modifiable classes in the exact loader. Does not add classes or persist class bytes to disk. Query the operation ID for actual completion."
    override val properties=McpArguments.schema(AgentOperationClient.common+","+AgentOperationClient.files+""", "deploy":{"type":"boolean","default":false}""")
    override val required=setOf("classLoaderIdentity","files")
    override fun execute(project:Project,args:McpArguments):Any=AgentOperationClient.submit(project,args,"COMPILE",mapOf("files" to AgentOperationClient.files(args),"deploy" to args.boolean("deploy")))
}
internal object DeployClassFilesTool:DebugToolsMcpToolDefinition {
    override val name="deploy_class_files"
    override val description="Redefine explicitly named classes using base64 class bytes in the exact selected ClassLoader. All classes must already be loaded and modifiable. Reports actual redefineClasses completion; does not persist bytes to disk."
    override val properties=McpArguments.schema(AgentOperationClient.common+","+AgentOperationClient.files)
    override val required=setOf("classLoaderIdentity","files")
    override fun execute(project:Project,args:McpArguments):Any=AgentOperationClient.submit(project,args,"CLASSES",mapOf("files" to AgentOperationClient.files(args)))
}
internal object GetAgentOperationTool:DebugToolsMcpToolDefinition {
    override val name="get_agent_operation"
    override val description="Query a retained Groovy/deployment/remote compilation operation without repeating it. Both operationId and original agentInstanceId are required; restarted targets reject old queries. UNKNOWN_OR_EXPIRED does not mean unexecuted."
    override val properties=McpArguments.schema(""""operationId":{"type":"string"},"agentInstanceId":{"type":"string"},"waitMillis":{"type":"integer","minimum":0,"maximum":30000,"default":0}""")
    override val required=setOf("operationId","agentInstanceId")
    override fun execute(project:Project,args:McpArguments):Any?=AgentOperationClient.query(args.connection(project),args.text("operationId",true)!!,args.text("agentInstanceId",true)!!,args.integer("waitMillis",0,0,30000))
}
