package io.github.future0923.debug.tools.idea.mcp.tools.resultsnapshots

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.*
import java.util.UUID

/** 保留不可变 JSON 快照，不能用远端可变对象引用替代变更前证据。 */
@Service(Service.Level.PROJECT)
internal class ResultSnapshotStore:Disposable {
    private data class Snapshot(val timestamp:Long,val target:String,val label:String?,val json:String,val incomplete:Boolean)
    private val snapshots=linkedMapOf<String,Snapshot>()
    @Synchronized fun capture(target:String,label:String?,value:Any?,incomplete:Boolean):Map<String,Any?> {
        val json=DebugToolsJsonUtils.toJsonStr(value) ?: "null"
        require(json.toByteArray(Charsets.UTF_8).size<=1048576) { "Snapshot exceeds 1 MiB" }
        cleanup();if(snapshots.size>=32) throw McpToolException(DebugToolsMcpError("SNAPSHOT_CAPACITY_EXCEEDED","Release a snapshot before capturing another"))
        val id=UUID.randomUUID().toString();snapshots[id]=Snapshot(System.currentTimeMillis(),target,label,json,incomplete)
        return mapOf("snapshotId" to id,"label" to label,"target" to target,"incomplete" to incomplete,"retentionMillis" to 1800000)
    }
    @Synchronized fun compare(before:String,after:String,ignore:List<String>,allowDifferentTargets:Boolean):Map<String,Any?> {
        cleanup()
        val left=snapshots[before] ?: throw McpToolException(DebugToolsMcpError("SNAPSHOT_EXPIRED","Before snapshot is missing or expired"))
        val right=snapshots[after] ?: throw McpToolException(DebugToolsMcpError("SNAPSHOT_EXPIRED","After snapshot is missing or expired"))
        require(allowDifferentTargets || left.target==right.target) { "Snapshots belong to different agent instances; explicitly allow cross-target comparison" }
        val result=diff(DebugToolsJsonUtils.parse(left.json),DebugToolsJsonUtils.parse(right.json),ignore)
        return result + mapOf("beforeSnapshotId" to before,"afterSnapshotId" to after,"beforeTarget" to left.target,"afterTarget" to right.target,"incompleteSnapshots" to (left.incomplete || right.incomplete))
    }
    @Synchronized fun release(id:String):Map<String,Any> = mapOf("snapshotId" to id,"removed" to (snapshots.remove(id)!=null))
    private fun cleanup() { val now=System.currentTimeMillis();snapshots.entries.removeIf { now-it.value.timestamp>1800000 } }
    @Synchronized override fun dispose() { snapshots.clear() }
    companion object {
        /** ignorePaths 使用精确 JSON Pointer 前缀，数组保持索引顺序，不模糊匹配字段名。 */
        fun diff(left:Any?,right:Any?,ignore:List<String>):Map<String,Any?> {
            require(ignore.all { it.startsWith('/') && it.length<=1024 }) { "ignorePaths must be JSON Pointers" }
            val changes=mutableListOf<Map<String,Any?>>()
            var truncated=false
            fun preview(value:Any?):String { val text=DebugToolsJsonUtils.toJsonStr(value) ?: "null";return text.take(512) }
            fun walk(a:Any?,b:Any?,path:String,depth:Int) {
                if(ignore.any { path==it || path.startsWith("$it/") })return
                if(changes.size>=200 || depth>30) { truncated=true;return }
                if(a is Map<*,*> && b is Map<*,*>) {
                    (a.keys+b.keys).map { it.toString() }.toSortedSet().forEach { key ->
                        val child="$path/${key.replace("~","~0").replace("/","~1")}"
                        if(!a.containsKey(key) || !b.containsKey(key)) {
                            if(ignore.none { child==it || child.startsWith("$it/") }) {
                                if(changes.size<200)changes+=mapOf("path" to child,"kind" to if(a.containsKey(key))"REMOVED" else "ADDED","before" to preview(a[key]),"after" to preview(b[key])) else truncated=true
                            }
                        } else walk(a[key],b[key],child,depth+1)
                    }
                } else if(a is List<*> && b is List<*>) {
                    for(i in 0 until maxOf(a.size,b.size)) {
                        val child="$path/$i"
                        if(i>=a.size || i>=b.size) {
                            if(ignore.none { child==it || child.startsWith("$it/") }) {
                                if(changes.size<200)changes+=mapOf("path" to child,"kind" to if(i<a.size)"REMOVED" else "ADDED","before" to preview(a.getOrNull(i)),"after" to preview(b.getOrNull(i))) else truncated=true
                            }
                        } else walk(a[i],b[i],child,depth+1)
                    }
                } else if(a!=b) changes+=mapOf("path" to path,"kind" to "CHANGED","before" to preview(a),"after" to preview(b))
            }
            walk(left,right,"",0)
            return mapOf("changes" to changes,"differencesTruncated" to truncated,"equalWithinCapturedData" to (changes.isEmpty() && !truncated),"ignoredPaths" to ignore)
        }
    }
}

internal object CaptureResultSnapshotTool:DebugToolsMcpToolDefinition {
    override val name="capture_result_snapshot"
    override val description="Capture an immutable bounded JSON view of an existing result for before/after comparison. Does not invoke the method. Carries target instance and truncation metadata; retained 30 minutes, max 32 snapshots per project."
    override val properties=McpArguments.schema(""""offsetPath":{"type":"string"},"label":{"type":"string"},"maxDepth":{"type":"integer","minimum":1,"maximum":20,"default":5},"maxNodes":{"type":"integer","minimum":1,"maximum":2000,"default":1000}""")
    override val required=setOf("offsetPath")
    override fun execute(project:Project,args:McpArguments):Any {
        val connection=args.connection(project)
        val capabilities=AgentHttpClient.request(connection,"/capabilities",emptyMap<String,Any>())
        AgentHttpClient.requireSuccess(capabilities)
        val agent=capabilities.objectBody()["agentInstanceId"] as? String ?: throw AgentHttpException("CAPABILITY_UNAVAILABLE","Agent identity is unavailable")
        val response=AgentHttpClient.request(connection,"/result/inspect",mapOf("offsetPath" to args.text("offsetPath",true),"view" to "JSON","maxDepth" to args.integer("maxDepth",5,1,20),"maxNodes" to args.integer("maxNodes",1000,1,2000)))
        AgentHttpClient.requireSuccess(response)
        val value=response.objectBody()
        val check=AgentHttpClient.request(connection,"/capabilities",emptyMap<String,Any>())
        AgentHttpClient.requireSuccess(check)
        if(check.objectBody()["agentInstanceId"]!=agent)throw McpToolException(DebugToolsMcpError("TARGET_INSTANCE_CHANGED","Target changed while capturing snapshot"))
        return project.getService(ResultSnapshotStore::class.java).capture(agent,args.text("label"),value["value"],value["truncated"]==true)
    }
}
internal object CompareResultSnapshotsTool:DebugToolsMcpToolDefinition {
    override val name="compare_result_snapshots"
    override val description="Compare two captured snapshots without invoking methods. Exact JSON Pointer ignorePaths suppress dynamic fields/subtrees. Reports bounded differences and incomplete input coverage; array order is significant."
    override val properties=McpArguments.schema(""""beforeSnapshotId":{"type":"string"},"afterSnapshotId":{"type":"string"},"ignorePaths":{"type":"array","maxItems":100,"items":{"type":"string","maxLength":1024}},"allowDifferentTargets":{"type":"boolean","default":false}""")
    override val required=setOf("beforeSnapshotId","afterSnapshotId")
    override fun execute(project:Project,args:McpArguments):Any=project.getService(ResultSnapshotStore::class.java).compare(args.text("beforeSnapshotId",true)!!,args.text("afterSnapshotId",true)!!,args.strings("ignorePaths"),args.boolean("allowDifferentTargets"))
}
internal object ReleaseResultSnapshotTool:DebugToolsMcpToolDefinition {
    override val name="release_result_snapshot"
    override val description="Release one project-local immutable comparison snapshot; does not clear agent result caches."
    override val properties=McpArguments.schema(""""snapshotId":{"type":"string"}""")
    override val required=setOf("snapshotId")
    override fun execute(project:Project,args:McpArguments):Any=project.getService(ResultSnapshotStore::class.java).release(args.text("snapshotId",true)!!)
}
