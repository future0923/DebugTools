package io.github.future0923.debug.tools.idea.debugger

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** 源文件 URL 和内容共同确定版本，区分同名文件并避免旧脚本类绑定新行号。 */
data class GroovyDebugSource(
    val fileUrl: String,
    val sourceName: String,
    val classNames: List<String>,
) {
    companion object {
        fun create(fileUrl: String, content: String, packageName: String, declaredClasses: List<String>): GroovyDebugSource {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest((fileUrl + "\u0000" + content).toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            val simpleName = "DebugToolsGroovy_$digest"
            val scriptName = if (packageName.isBlank()) simpleName else "$packageName.$simpleName"
            return GroovyDebugSource(fileUrl, "$simpleName.groovy", (listOf(scriptName) + declaredClasses).distinct())
        }
    }
}
