package io.github.future0923.debug.tools.idea.mcp.tools.kubernetes

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.k8s.service.*
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.mcp.tools.connectionmanagement.McpConnectionManagementService
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.net.URI

/** kubectl 查询必须检查退出状态；只返回目标元数据，不导出 kubeconfig 凭据。 */
internal object K8sMcpQueries {
    fun run(context:String?,vararg command:String):String {
        val output=K8sCliService.instance.runKubectl(context,15000,*command)
        if(output.isTimeout || output.exitCode!=0)throw McpToolException(DebugToolsMcpError("KUBECTL_FAILED","kubectl request failed",details=mapOf("exitCode" to output.exitCode,"timedOut" to output.isTimeout,"stderr" to output.stderr.take(8192))))
        require(output.stdout.length<=2097152) { "Kubernetes response exceeds 2 MiB; narrow the namespace/selector" }
        return output.stdout
    }
    fun name(value:String):String { require(value.matches(Regex("[a-z0-9](?:[a-z0-9.-]{0,251}[a-z0-9])?"))) { "Invalid Kubernetes resource name" };return value }
    fun pod(context:String,namespace:String,pod:String):Map<*,*> = DebugToolsJsonUtils.toBean(run(context,"get","pod",name(pod),"-n",name(namespace),"-o","json"),Map::class.java)
    fun summarizePod(pod:Map<*,*>):Map<String,Any?> {
        val meta=pod["metadata"] as? Map<*,*> ?: emptyMap<Any,Any>();val status=pod["status"] as? Map<*,*> ?: emptyMap<Any,Any>();val spec=pod["spec"] as? Map<*,*> ?: emptyMap<Any,Any>()
        val statuses=(status["containerStatuses"] as? List<*>)?.filterIsInstance<Map<*,*>>().orEmpty()
        return mapOf("name" to meta["name"],"namespace" to meta["namespace"],"uid" to meta["uid"],"phase" to status["phase"],
            "containers" to (spec["containers"] as? List<*>)?.filterIsInstance<Map<*,*>>()?.map { item -> val state=statuses.firstOrNull { it["name"]==item["name"] };mapOf("name" to item["name"],"containerId" to state?.get("containerID"),"restartCount" to state?.get("restartCount"),"ready" to state?.get("ready")) })
    }
    fun checkInstance(pod:Map<*,*>,uid:String,container:String,containerId:String) {
        val summary=summarizePod(pod)
        val selected=(summary["containers"] as? List<*>)?.filterIsInstance<Map<*,*>>()?.singleOrNull { it["name"]==container }
        if(summary["uid"]!=uid || selected?.get("containerId")!=containerId)throw McpToolException(DebugToolsMcpError("K8S_INSTANCE_CHANGED","Pod UID or container ID changed; rediscover and explicitly select the new runtime",details=summary))
        require(summary["phase"]=="Running") { "Pod is not Running" }
    }
}

internal object DiscoverKubernetesTargetsTool:DebugToolsMcpToolDefinition {
    override val name="discover_kubernetes_targets"
    override val description="Discover Kubernetes contexts, namespaces, pods/deployments, or exact pod/container Java PIDs via kubectl. Returns pod UID/container IDs for instance-safe connection. Does not inject an agent or open a tunnel; kubectl failures are not empty success."
    override val properties=McpArguments.schema(""""kind":{"type":"string","enum":["CONTEXTS","NAMESPACES","PODS","DEPLOYMENTS","JVMS"],"default":"CONTEXTS"},"context":{"type":"string"},"namespace":{"type":"string"},"pod":{"type":"string"},"container":{"type":"string"},"labelSelector":{"type":"string"},"offset":{"type":"integer","minimum":0,"maximum":100000},"limit":{"type":"integer","minimum":1,"maximum":200,"default":50}""")
    override fun execute(project:Project,args:McpArguments):Any {
        val kind=args.text("kind") ?: "CONTEXTS"
        require(kind in setOf("CONTEXTS","NAMESPACES","PODS","DEPLOYMENTS","JVMS")) { "Invalid discovery kind" }
        val offset=args.integer("offset",0,0,100000);val limit=args.integer("limit",50,1,200)
        if(kind=="CONTEXTS")return mapOf("contexts" to K8sMcpQueries.run(null,"config","get-contexts","-o","name").lineSequence().filter { it.isNotBlank() }.drop(offset).take(limit).toList())
        val context=args.text("context",true)!!
        if(kind=="JVMS") {
            val output=K8sMcpQueries.run(context,"exec",K8sMcpQueries.name(args.text("pod",true)!!),"-n",K8sMcpQueries.name(args.text("namespace",true)!!),"-c",K8sMcpQueries.name(args.text("container",true)!!),"--","jps","-l")
            return mapOf("jvms" to output.lineSequence().map { it.trim().split(Regex("\\s+"),limit=2) }.filter { it.size==2 && it[0].matches(Regex("[1-9][0-9]*")) && !it[1].endsWith("Jps") }.map { mapOf("pid" to it[0],"displayName" to it[1]) }.drop(offset).take(limit).toList())
        }
        val command=mutableListOf("get",when(kind){"NAMESPACES"->"namespaces";"PODS"->"pods";else->"deployments"},"-o","json")
        if(kind!="NAMESPACES")command+=listOf("-n",K8sMcpQueries.name(args.text("namespace",true)!!))
        args.text("labelSelector")?.let { command+=listOf("-l",it) }
        val root=DebugToolsJsonUtils.toBean(K8sMcpQueries.run(context,*command.toTypedArray()),Map::class.java)
        val items=(root["items"] as? List<*>)?.filterIsInstance<Map<*,*>>().orEmpty()
        return mapOf("kind" to kind,"total" to items.size,"hasMore" to (offset.toLong()+limit<items.size),"items" to items.drop(offset).take(limit).map { item -> if(kind=="PODS")K8sMcpQueries.summarizePod(item) else { val metadata=item["metadata"] as? Map<*,*>;mapOf("name" to metadata?.get("name"),"uid" to metadata?.get("uid"),"namespace" to metadata?.get("namespace")) } })
    }
}

/** 支持项目内多并发 K8s 隧道；按 context/namespace/pod 精确管理各目标隧道。 */
@Service(Service.Level.PROJECT)
internal class McpKubernetesService {
    private fun summarizeSession(session:K8sPortForwardManager.TunnelSession):Map<String,Any?> = mapOf(
        "context" to session.context,
        "namespace" to session.namespace,
        "pod" to session.podName,
        "targetName" to session.targetName,
        "localTcpPort" to session.localTcpPort,
        "localHttpPort" to session.localHttpPort,
        "startedAt" to session.startedAt,
    )

    @Synchronized fun execute(project:Project,args:McpArguments):Any {
        val action=args.text("action") ?: "STATUS"
        require(action in setOf("STATUS","CONNECT","STOP_TUNNEL")) { "Invalid K8s action" }
        val manager=K8sPortForwardManager.getInstance(project)
        val allSessions=manager.getActiveSessions()
        if(action=="STATUS") {
            val filterContext=args.text("context")
            val filterNamespace=args.text("namespace")?.let(K8sMcpQueries::name)
            val filterPod=args.text("pod")?.let(K8sMcpQueries::name)
            val matchedSession=if(filterContext!=null || filterNamespace!=null || filterPod!=null) {
                manager.findSession(context=filterContext,namespace=filterNamespace,podName=filterPod)
            } else {
                manager.activeSession
            }
            return mapOf(
                "active" to allSessions.isNotEmpty(),
                "session" to matchedSession?.let(::summarizeSession),
                "sessions" to allSessions.map(::summarizeSession),
            )
        }
        val context=args.text("context",true)!!;val namespace=K8sMcpQueries.name(args.text("namespace",true)!!);val podName=K8sMcpQueries.name(args.text("pod",true)!!)
        if(action=="STOP_TUNNEL") {
            val targetSession=manager.findSession(context=context,namespace=namespace,podName=podName)
            if(targetSession==null) {
                if(allSessions.isNotEmpty())throw McpToolException(DebugToolsMcpError("TARGET_MISMATCH","No active tunnel matches target $context/$namespace/$podName"))
                return mapOf("state" to "TUNNEL_STOPPED","agentStopped" to false)
            }
            manager.stopTunnel(podName=podName,localTcpPort=targetSession.localTcpPort,targetName=targetSession.targetName,namespace=namespace,context=context)
            return mapOf("state" to "TUNNEL_STOPPED","agentStopped" to false)
        }
        val container=K8sMcpQueries.name(args.text("container",true)!!)
        val uid=args.text("expectedPodUid",true)!!;val containerId=args.text("expectedContainerId",true)!!
        val inject=args.boolean("injectAgent")
        val pid=args.text("pid",inject)
        require(pid==null || pid.matches(Regex("[1-9][0-9]*"))) { "Invalid PID" }
        val tcp=args.integer("remoteTcpPort",0,1,65535);val http=args.integer("remoteHttpPort",0,1,65535)
        require(tcp in 1..65535 && http in 1..65535 && tcp!=http) { "Two explicit distinct remote ports are required" }
        val localTcp=args.integer("localTcpPort",tcp,1,65535);val localHttp=args.integer("localHttpPort",http,1,65535)
        val wait=args.integer("waitMillis",5000,0,30000)
        K8sMcpQueries.checkInstance(K8sMcpQueries.pod(context,namespace,podName),uid,container,containerId)
        val existingForTarget=manager.findSession(context=context,namespace=namespace,podName=podName)
        if(existingForTarget!=null && !args.boolean("replaceExistingTunnel"))throw McpToolException(DebugToolsMcpError("TUNNEL_ALREADY_ACTIVE","Target already has an active tunnel; explicitly allow replacement"))
        var remoteTcp=tcp;var remoteHttp=http
        if(inject) {
            val jvms=DiscoverKubernetesTargetsTool.execute(project,McpArguments(mapOf("kind" to "JVMS","context" to context,"namespace" to namespace,"pod" to podName,"container" to container,"limit" to 200))) as Map<*,*>
            require((jvms["jvms"] as List<*>).any { (it as Map<*,*>)["pid"]==pid }) { "Selected Java PID no longer exists in container" }
            val ports=K8sAgentInjector.instance.injectAgent(project,context,namespace,podName,container,tcp,http,targetPid=pid)
            remoteTcp=ports.first;remoteHttp=ports.second
            K8sMcpQueries.checkInstance(K8sMcpQueries.pod(context,namespace,podName),uid,container,containerId)
        }
        val session=manager.startTunnel(context,namespace,podName,podName,localTcp,remoteTcp,localHttp,remoteHttp)
        try {
            K8sMcpQueries.checkInstance(K8sMcpQueries.pod(context,namespace,podName),uid,container,containerId)
            val capability=AgentHttpClient.request(URI("http",null,"127.0.0.1",session.localHttpPort,"/capabilities",null,null),emptyMap<String,Any>(),5000)
            AgentHttpClient.requireSuccess(capability)
            val actual=capability.objectBody()
            if(pid!=null && actual["processId"]?.toString()!=pid)throw McpToolException(DebugToolsMcpError("TARGET_PID_MISMATCH","Agent serves a different process than the selected container PID",details=actual))
            val connected=project.getService(McpConnectionManagementService::class.java).execute(project,McpArguments(mapOf("action" to "CONNECT_REMOTE","host" to "127.0.0.1","tcpPort" to session.localTcpPort,"httpPort" to session.localHttpPort,"waitMillis" to wait)))
            val id="remote:127.0.0.1:${session.localTcpPort}"
            ProjectState.getInstance(project).getConnectionInfo(id)?.k8sMetadata=ProjectState.K8sConnectionMetadata(context,namespace,podName,podName,container,remoteTcp,remoteHttp)
            return mapOf("connection" to connected,"connectionId" to id,"podUid" to uid,"containerId" to containerId,"agentInstanceId" to actual["agentInstanceId"],"applicationReadyConfirmed" to false)
        } catch(error:Exception) {
            manager.stopTunnel(podName=podName,localTcpPort=session.localTcpPort,targetName=session.targetName,namespace=namespace,context=context)
            throw error
        }
    }
}

internal object ManageKubernetesConnectionTool:DebugToolsMcpToolDefinition {
    override val name="manage_kubernetes_connection"
    override val description="STATUS, CONNECT or STOP_TUNNEL for exact Kubernetes context/namespace/pod/container. CONNECT requires discovered pod UID/container ID and explicit agent ports. injectAgent=false connects to an existing agent; true explicitly uploads/attaches to selected numeric Java PID. Re-run discovery after instance replacement; never reuse old invocation handles. Multiple concurrent tunnels per project are supported; replacing an existing tunnel for the same target is opt-in."
    override val properties=McpArguments.schema(""""action":{"type":"string","enum":["STATUS","CONNECT","STOP_TUNNEL"],"default":"STATUS"},"context":{"type":"string"},"namespace":{"type":"string"},"pod":{"type":"string"},"container":{"type":"string"},"expectedPodUid":{"type":"string"},"expectedContainerId":{"type":"string"},"pid":{"type":"string"},"injectAgent":{"type":"boolean","default":false},"remoteTcpPort":{"type":"integer","minimum":1,"maximum":65535},"remoteHttpPort":{"type":"integer","minimum":1,"maximum":65535},"localTcpPort":{"type":"integer","minimum":1,"maximum":65535},"localHttpPort":{"type":"integer","minimum":1,"maximum":65535},"replaceExistingTunnel":{"type":"boolean","default":false},"waitMillis":{"type":"integer","minimum":0,"maximum":30000,"default":5000}""")
    override fun execute(project:Project,args:McpArguments):Any=project.getService(McpKubernetesService::class.java).execute(project,args)
}
