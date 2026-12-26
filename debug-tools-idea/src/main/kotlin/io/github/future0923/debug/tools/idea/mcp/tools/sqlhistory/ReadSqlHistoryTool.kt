package io.github.future0923.debug.tools.idea.mcp.tools.sqlhistory

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.patcher.DebugToolsJavaProgramPatcher
import io.github.future0923.debug.tools.idea.toolwindow.sql.SqlHistoryFile
import java.io.RandomAccessFile
import java.io.File

/** 历史查询只读取当前项目分区；旧版无项目归属文件需显式 includeLegacy。 */
internal object ReadSqlHistoryTool:DebugToolsMcpToolDefinition {
    override val name="read_sql_history"
    override val description="List project-scoped saved SQL history or read a bounded byte range by returned historyId. includeLegacy explicitly includes old files without project ownership. Does not query a database. Text is UTF-8 with replacement if a byte boundary splits a character."
    override val properties=McpArguments.schema(""""historyId":{"type":"string"},"includeLegacy":{"type":"boolean","default":false},"applicationName":{"type":"string"},"date":{"type":"string"},"offset":{"type":"integer","minimum":0,"maximum":2147483647,"default":0},"limit":{"type":"integer","minimum":1,"maximum":200,"default":50},"maxBytes":{"type":"integer","minimum":1,"maximum":65536,"default":16384}""")
    override fun execute(project:Project,args:McpArguments):Any {
        val home=System.getProperty("user.home")
        val root=File(SqlHistoryFile.sqlHistoryDirPath(home)).canonicalFile.toPath()
        val partition=File(SqlHistoryFile.buildFilePath(home,project.name,DebugToolsJavaProgramPatcher.projectPathHash(project.basePath ?: throw IllegalArgumentException("Project path is required")),"placeholder","2000-01-01")).parentFile.parentFile.name
        val legacy=args.boolean("includeLegacy")
        val app=args.text("applicationName");val date=args.text("date")
        val files=SqlHistoryFile.load(home).filter { (it.projectName==partition || legacy && it.projectName==null) && (app==null || app==it.applicationName) && (date==null || date==it.date) }
            .filter { it.file.canonicalFile.toPath().startsWith(root) }
        fun id(item:SqlHistoryFile)=root.relativize(item.file.canonicalFile.toPath()).toString()
        val selected=args.text("historyId")
        val offset=args.integer("offset",0,0,Int.MAX_VALUE)
        if(selected==null) {
            val limit=args.integer("limit",50,1,200)
            return mapOf("files" to files.drop(offset).take(limit).map { mapOf("historyId" to id(it),"applicationName" to it.applicationName,"date" to it.date,"legacy" to (it.projectName==null),"sizeBytes" to it.file.length()) },"total" to files.size,"hasMore" to (offset.toLong()+limit<files.size))
        }
        val item=files.singleOrNull { id(it)==selected } ?: throw McpToolException(DebugToolsMcpError("HISTORY_NOT_FOUND","historyId is not in the selected project history"))
        val max=args.integer("maxBytes",16384,1,65536)
        return RandomAccessFile(item.file,"r").use { file ->
            val size=file.length();require(offset.toLong()<=size) { "offset exceeds history size" }
            file.seek(offset.toLong());val bytes=ByteArray(minOf(max.toLong(),size-offset).toInt());file.readFully(bytes)
            mapOf("historyId" to selected,"text" to bytes.toString(Charsets.UTF_8),"encoding" to "UTF-8_WITH_REPLACEMENT","byteOffset" to offset,"nextByteOffset" to (offset.toLong()+bytes.size),"hasMore" to (offset.toLong()+bytes.size<size),"sizeBytes" to size,"modifiedAt" to item.file.lastModified())
        }
    }
}
