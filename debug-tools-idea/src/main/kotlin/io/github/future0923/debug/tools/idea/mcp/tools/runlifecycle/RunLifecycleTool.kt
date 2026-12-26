package io.github.future0923.debug.tools.idea.mcp.tools.runlifecycle

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.runners.ProgramRunner
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.utils.DebugToolsExecutionCompat
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import java.util.UUID

/** 运行实例 ID 在项目内绑定具体 ProcessHandler，不按名字停止第一个进程。 */
@Service(Service.Level.PROJECT)
internal class McpRunLifecycleService:Disposable {
    private val ids=linkedMapOf<ProcessHandler,String>()
    fun list(project:Project):List<Map<String,Any?>> {
        // ContentManager 属于 UI 模型；先在 EDT 拍快照，再持服务锁，避免锁住后台等待 EDT。
        val application=ApplicationManager.getApplication()
        var descriptors=emptyList<com.intellij.execution.ui.RunContentDescriptor>()
        val capture=Runnable { descriptors=DebugToolsExecutionCompat.getRunDescriptors(project).toList() }
        if(application.isDispatchThread)capture.run() else application.invokeAndWait(capture)
        return synchronized(this) { describe(descriptors) }
    }
    private fun describe(descriptors:List<com.intellij.execution.ui.RunContentDescriptor>):List<Map<String,Any?>> {
        val handlers=descriptors.mapNotNull { it.processHandler }.toSet()
        ids.keys.retainAll(handlers)
        return descriptors.mapNotNull { descriptor -> descriptor.processHandler?.let { handler ->
            val id=ids.getOrPut(handler) { UUID.randomUUID().toString() }
            mapOf("instanceId" to id,"displayName" to descriptor.displayName,"state" to if(handler.isProcessTerminated)"TERMINATED" else if(handler.isProcessTerminating)"TERMINATING" else "RUNNING","exitCode" to handler.exitCode)
        } }
    }
    fun find(project:Project,id:String):ProcessHandler { list(project);return synchronized(this) { ids.entries.firstOrNull { it.value==id }?.key ?: throw McpToolException(DebugToolsMcpError("RUN_INSTANCE_NOT_FOUND","Selected run instance is no longer available")) } }
    override fun dispose() { synchronized(this) { ids.clear() } }
}

internal object ManageRunInstanceTool:DebugToolsMcpToolDefinition {
    override val name="manage_run_instance"
    override val description="List real IDEA run instances, start an exact configuration with Run/Debug, stop an exact instanceId, or restart by stopping that instance then launching the explicitly named configuration/executor. Prefer existing native IDE tools for ordinary Run/Debug when available. START_REQUESTED is not connected/readiness proof."
    override val properties=McpArguments.schema(""""action":{"type":"string","enum":["LIST","START","STOP","RESTART"],"default":"LIST"},"instanceId":{"type":"string"},"configurationName":{"type":"string"},"executor":{"type":"string","enum":["RUN","DEBUG"],"default":"RUN"},"allowParallel":{"type":"boolean","default":false},"waitMillis":{"type":"integer","minimum":0,"maximum":30000,"default":5000}""")
    override fun execute(project:Project,args:McpArguments):Any {
        val action=args.text("action") ?: "LIST"
        require(action in setOf("LIST","START","STOP","RESTART")) { "Invalid run action" }
        val service=project.getService(McpRunLifecycleService::class.java)
        if(action=="LIST")return mapOf("instances" to service.list(project))
        val wait=args.integer("waitMillis",5000,0,30000)
        val mode=args.text("executor") ?: "RUN"
        require(mode in setOf("RUN","DEBUG")) { "Invalid executor" }
        // 重启先校验新配置/runner，避免停止后才发现启动参数错误。
        val configuration=if(action in setOf("START","RESTART")) DebugToolsReadAction.compute {
            val name=args.text("configurationName",true)!!
            val candidates=DebugToolsExecutionCompat.getAllRunConfigurationSettings(project).filter { it.name==name }
            if(candidates.size!=1)throw McpToolException(DebugToolsMcpError("RUN_CONFIGURATION_AMBIGUOUS_OR_MISSING","An exact unique configurationName is required"))
            candidates.single()
        } else null
        val executor=if(configuration!=null)DebugToolsExecutionCompat.getExecutor(if(mode=="DEBUG")"Debug" else "Run") ?: throw McpToolException(DebugToolsMcpError("EXECUTOR_UNAVAILABLE","IDE executor is unavailable")) else null
        val runner=if(configuration!=null)ProgramRunner.getRunner(executor!!.id,configuration.configuration) ?: throw McpToolException(DebugToolsMcpError("RUNNER_UNAVAILABLE","Configuration does not support selected executor")) else null
        val allowParallel=args.boolean("allowParallel")
        val selected=args.text("instanceId",action in setOf("STOP","RESTART"))
        if(configuration!=null && !allowParallel) {
            val conflicts=service.list(project).filter { it["state"]!="TERMINATED" && it["displayName"]==configuration.name && it["instanceId"]!=selected }
            if(conflicts.isNotEmpty())throw McpToolException(DebugToolsMcpError("RUN_INSTANCE_ALREADY_ACTIVE","A matching run instance is active; select it or explicitly allow parallel start",details=conflicts))
        }
        if(action in setOf("STOP","RESTART")) {
            val process=service.find(project,selected!!)
            if(!process.isProcessTerminated)process.destroyProcess()
            val stopped=process.isProcessTerminated || wait>0 && process.waitFor(wait.toLong())
            if(action=="STOP" || !stopped)return mapOf("instanceId" to selected,"state" to if(stopped)"TERMINATED" else "STOP_REQUESTED","exitCode" to process.exitCode,"restarted" to false)
        }
        val application=ApplicationManager.getApplication()
        val start=Runnable { val environment=DebugToolsExecutionCompat.buildExecutionEnvironment(project,executor!!,configuration!!.configuration);runner!!.execute(environment) }
        if(application.isDispatchThread)start.run() else application.invokeAndWait(start)
        return mapOf("state" to "START_REQUESTED","configurationName" to configuration!!.name,"executor" to mode,"connected" to false,"nextAction" to "LIST_DEBUG_TOOLS_CONNECTIONS")
    }
}
