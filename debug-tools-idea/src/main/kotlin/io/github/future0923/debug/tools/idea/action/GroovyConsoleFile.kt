package io.github.future0923.debug.tools.idea.action

/**
 * 负责 Groovy 控制台文件名和连接 id 的可逆转换。
 */
object GroovyConsoleFile {
    private const val FILE_EXTENSION = ".groovy"
    private const val CONNECTION_ID_HEADER = "// DebugTools-Connection-Id: "
    private const val CONNECTION_REMARK_HEADER = "// DebugTools-Connection-Remark: "

    fun fileName(applicationName: String): String {
        return readableName(applicationName) + FILE_EXTENSION
    }

    fun relativePath(templateRelativePath: String, applicationName: String): String {
        val groovyDir = templateRelativePath.substringBeforeLast('/', "groovy")
        return groovyDir + "/" + fileName(applicationName)
    }

    fun contentWithDisplayHeader(content: String, connectionId: String, remark: String? = null): String {
        val header = buildString {
            append(CONNECTION_ID_HEADER).append(connectionId).append('\n')
            if (!remark.isNullOrBlank()) {
                append(CONNECTION_REMARK_HEADER).append(remark).append('\n')
            }
        }
        return header + "\n" + content
    }

    fun parseConnectionId(content: String): String? {
        return content
            .lineSequence()
            .firstOrNull { it.startsWith(CONNECTION_ID_HEADER) }
            ?.removePrefix(CONNECTION_ID_HEADER)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private fun readableName(value: String): String {
        return value
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
            .replace(Regex("-+"), "-")
            .trim('-', '.', '_')
            .takeIf { it.isNotBlank() }
            ?.take(24)
            ?: "groovy"
    }

}
