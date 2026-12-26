package io.github.future0923.debug.tools.idea.mcp.tools.savedinputs

import com.intellij.openapi.project.Project
import com.intellij.ide.highlighter.JavaFileType
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.common.enums.RunContentType
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction

/** Around 写入前只做语法检查，明确不宣称目标 JVM 中的类型检查/编译成功。 */
internal object ManageMethodAroundScriptTool : DebugToolsMcpToolDefinition {
    override val name="manage_method_around_script"
    override val description="LIST, GET, VALIDATE, SAVE or DELETE project Method Around Java files. SAVE creates only when absent unless expectedIdentity matches current MD5. DELETE requires that identity. Validation checks Java syntax only; target JVM compilation/type checks occur on invocation. Never executes the script."
    override val properties=McpArguments.schema(""""action":{"type":"string","enum":["LIST","GET","VALIDATE","SAVE","DELETE"]},"name":{"type":"string","maxLength":100},"content":{"type":"string","maxLength":262144},"expectedIdentity":{"type":"string"},"offset":{"type":"integer","minimum":0,"maximum":100000},"limit":{"type":"integer","minimum":1,"maximum":200,"default":50}""")
    override val required=setOf("action")
    override fun execute(project:Project,args:McpArguments):Any {
        val action=args.text("action",true)!!
        require(action in setOf("LIST","GET","VALIDATE","SAVE","DELETE")) { "Invalid saved script action" }
        val store=project.getService(McpProjectFiles::class.java).store
        if(action=="LIST") return store.list("MethodAround",args.integer("offset",0,0,100000),args.integer("limit",50,1,200))
        val name=args.text("name",true)!!
        if(action=="GET") return store.read("MethodAround",name)
        if(action=="DELETE") return store.delete("MethodAround",name,args.text("expectedIdentity",true)!!)
        val content=args.text("content",true)!!
        require(content.toByteArray(Charsets.UTF_8).size<=262144) { "Script exceeds 256 KiB" }
        val errors=DebugToolsReadAction.compute {
            val file=PsiFileFactory.getInstance(project).createFileFromText("$name.java",JavaFileType.INSTANCE,content)
            PsiTreeUtil.findChildrenOfType(file,PsiErrorElement::class.java).take(50).map { mapOf("offset" to it.textOffset,"message" to it.errorDescription) }
        }
        if(action=="VALIDATE") return mapOf("validSyntax" to errors.isEmpty(),"errors" to errors,"validationScope" to "JAVA_SYNTAX_ONLY")
        if(errors.isNotEmpty()) throw McpToolException(DebugToolsMcpError("SCRIPT_SYNTAX_ERROR","Java syntax errors prevent saving",details=errors))
        return store.save("MethodAround",name,content,args.text("expectedIdentity")) + mapOf("validationScope" to "JAVA_SYNTAX_ONLY")
    }
}

internal object ManageMethodPresetTool : DebugToolsMcpToolDefinition {
    override val name="manage_method_preset"
    override val description="LIST, GET, SAVE or DELETE named project method argument presets in .idea/DebugTools/McpPresets. SAVE validates RunContentDTO shape and uses expectedIdentity for updates. GET returns reusable className/methodName/parameterTypes/argsJson; never invokes methods."
    override val properties=McpArguments.schema(""""action":{"type":"string","enum":["LIST","GET","SAVE","DELETE"]},"name":{"type":"string","maxLength":100},"className":{"type":"string"},"methodName":{"type":"string"},"parameterTypes":{"type":"array","items":{"type":"string"}},"argsJson":{"type":"string","maxLength":262144},"expectedIdentity":{"type":"string"},"offset":{"type":"integer","minimum":0,"maximum":100000},"limit":{"type":"integer","minimum":1,"maximum":200,"default":50}""")
    override val required=setOf("action")
    override fun execute(project:Project,args:McpArguments):Any {
        val action=args.text("action",true)!!
        require(action in setOf("LIST","GET","SAVE","DELETE")) { "Invalid preset action" }
        val store=project.getService(McpProjectFiles::class.java).store
        if(action=="LIST") return store.list("McpPresets",args.integer("offset",0,0,100000),args.integer("limit",50,1,200))
        val name=args.text("name",true)!!
        if(action=="GET") { val item=store.read("McpPresets",name); return item + mapOf("preset" to DebugToolsJsonUtils.parse(item["content"] as String)) }
        if(action=="DELETE") return store.delete("McpPresets",name,args.text("expectedIdentity",true)!!)
        val json=args.text("argsJson",true)!!
        val values=DebugToolsJsonUtils.toBean(json,Map::class.java)
        val types=RunContentType.values().map { it.type }.toSet()
        require(values.size<=100 && values.all { (key,value) -> key is String && value is Map<*,*> && value["type"] in types && value.containsKey("content") }) { "argsJson must preserve parameter keys and RunContentDTO type/content entries" }
        val content=DebugToolsJsonUtils.toJsonStr(mapOf("className" to args.text("className",true),"methodName" to args.text("methodName",true),"parameterTypes" to args.strings("parameterTypes"),"argsJson" to json))
        return store.save("McpPresets",name,content,args.text("expectedIdentity"))
    }
}
