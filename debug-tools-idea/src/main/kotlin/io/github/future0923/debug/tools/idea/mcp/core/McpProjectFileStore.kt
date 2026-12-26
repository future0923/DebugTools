package io.github.future0923.debug.tools.idea.mcp.core

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.utils.DebugToolsDigestUtil
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** 项目文件的有界读写和乐观版本校验；不跟随 .idea 下的符号链接。 */
internal class McpProjectFileStore(private val root: Path) {
    private val maxBytes=262144
    private fun directory(kind:String):Path {
        require(kind in setOf("MethodAround","McpPresets")) { "Invalid file collection" }
        var current=root.toAbsolutePath().normalize()
        for(part in listOf(".idea","DebugTools",kind)) {
            current=current.resolve(part)
            require(!Files.isSymbolicLink(current)) { "Symbolic link is not allowed in project data path" }
        }
        return current
    }
    private fun file(kind:String,name:String):Path {
        require(name.isNotBlank() && name == name.trim() && name.length <= 100 && name !in setOf(".","..") && name.none { it == '/' || it == '\\' || it.code < 32 } && !name.endsWith(".java",true) && !name.endsWith(".json",true)) { "Invalid saved item name; omit extension" }
        val path=directory(kind).resolve(name+if(kind=="MethodAround")".java" else ".json")
        require(!Files.isSymbolicLink(path)) { "Symbolic link item is not allowed" }
        return path
    }
    @Synchronized fun read(kind:String,name:String):Map<String,Any?> {
        val path=file(kind,name)
        if(!Files.isRegularFile(path,NOFOLLOW_LINKS)) throw McpToolException(DebugToolsMcpError("ITEM_NOT_FOUND","Saved item not found: $name"))
        require(Files.size(path)<=maxBytes) { "Saved item exceeds $maxBytes bytes" }
        val bytes=Files.newInputStream(path,NOFOLLOW_LINKS).use { it.readNBytes(maxBytes+1) }
        require(bytes.size<=maxBytes) { "Saved item exceeds $maxBytes bytes" }
        val content=bytes.toString(Charsets.UTF_8)
        return mapOf("name" to name,"content" to content,"identity" to DebugToolsDigestUtil.md5(content),"sizeBytes" to bytes.size)
    }
    @Synchronized fun list(kind:String,offset:Int,limit:Int):Map<String,Any?> {
        val dir=directory(kind)
        if(!Files.isDirectory(dir,NOFOLLOW_LINKS)) return mapOf("items" to emptyList<Any>(),"hasMore" to false)
        val suffix=if(kind=="MethodAround")".java" else ".json"
        val names=Files.list(dir).use { files -> files.filter { Files.isRegularFile(it,NOFOLLOW_LINKS) && it.fileName.toString().endsWith(suffix) }.map { it.fileName.toString().removeSuffix(suffix) }.sorted().skip(offset.toLong()).limit(limit.toLong()+1).toList() }
        return mapOf("items" to names.take(limit),"hasMore" to (names.size>limit),"nextOffset" to (offset+minOf(limit,names.size)))
    }
    @Synchronized fun save(kind:String,name:String,content:String,expectedIdentity:String?):Map<String,Any?> {
        val bytes=content.toByteArray(Charsets.UTF_8)
        require(bytes.size<=maxBytes) { "Saved item exceeds $maxBytes bytes" }
        val path=file(kind,name)
        val exists=Files.exists(path,NOFOLLOW_LINKS)
        val previous=if(exists) read(kind,name)["identity"] as String else null
        if(previous != expectedIdentity) throw McpToolException(DebugToolsMcpError("CONTENT_CONFLICT","Saved content changed, or creation/update expectation does not match",details=mapOf("currentIdentity" to previous)))
        Files.createDirectories(path.parent)
        directory(kind)
        val temp=Files.createTempFile(path.parent,".mcp-",".tmp")
        try {
            Files.write(temp,bytes)
            // 写入前再核对一次用户/IDE 的外部修改；同进程 MCP 写入由项目服务串行化。
            val current=if(Files.exists(path,NOFOLLOW_LINKS)) read(kind,name)["identity"] else null
            if(current!=previous) throw McpToolException(DebugToolsMcpError("CONTENT_CONFLICT","Saved item changed during write"))
            Files.move(temp,path,ATOMIC_MOVE,REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp) }
        return read(kind,name)
    }
    @Synchronized fun delete(kind:String,name:String,expectedIdentity:String):Map<String,Any?> {
        val current=read(kind,name)
        if(current["identity"]!=expectedIdentity) throw McpToolException(DebugToolsMcpError("CONTENT_CONFLICT","Saved item changed; read it before deletion"))
        Files.delete(file(kind,name))
        return mapOf("name" to name,"deleted" to true)
    }
}

/** 不在静态 map 中保存 Project；服务生命周期归所属项目。 */
@Service(Service.Level.PROJECT)
internal class McpProjectFiles(project:Project) {
    val store=McpProjectFileStore(Path.of(project.basePath ?: throw IllegalArgumentException("Project has no base path")))
}
