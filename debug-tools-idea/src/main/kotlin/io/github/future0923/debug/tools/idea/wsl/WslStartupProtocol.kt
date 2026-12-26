package io.github.future0923.debug.tools.idea.wsl

import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.Properties
import java.util.UUID

/** agent 的启动协议只传实例身份和实际端口，不依赖 Windows 的 Process.pid。 */
internal object WslStartupProtocol {
    const val STARTUP_PROPERTY = "debug.tools.startup.id"
    const val STARTING_PREFIX = "DEBUG_TOOLS_STARTING_V1:"
    const val READY_PREFIX = "DEBUG_TOOLS_READY_V1:"
    const val MAX_LINE_LENGTH = 16_384

    data class Ready(
        val startupId: String,
        val agentInstanceId: String,
        val pid: String,
        val tcpPort: Int,
        val httpPort: Int,
        val applicationName: String,
    )

    /** 严格验证版本、UUID 和端口，未知或截断的控制台文本不会触发连接。 */
    fun parseReady(line: String): Ready? = runCatching {
        if (line.length > MAX_LINE_LENGTH) return null
        val start = line.indexOf(READY_PREFIX).takeIf { it >= 0 } ?: return null
        val data = Base64.getDecoder().decode(line.substring(start + READY_PREFIX.length).trim())
        val properties = Properties().apply { ByteArrayInputStream(data).use { load(it) } }
        if (properties.getProperty("protocolVersion") != "1") return null
        val startupId = canonicalUuid(properties.getProperty("startupId")) ?: return null
        val agentInstanceId = canonicalUuid(properties.getProperty("agentInstanceId")) ?: return null
        val pid = properties.getProperty("pid")?.takeIf { (it.toLongOrNull() ?: 0) > 0 } ?: return null
        val tcp = properties.getProperty("tcpPort")?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val http = properties.getProperty("httpPort")?.toIntOrNull()?.takeIf { it in 1..65535 && it != tcp } ?: return null
        val name = properties.getProperty("applicationName")?.takeIf { it.isNotBlank() && it.length <= 4096 } ?: return null
        Ready(startupId, agentInstanceId, pid, tcp, http, name)
    }.getOrNull()

    /** Java 的 UUID 解析接受短段写法，必须再核对标准形式以拒绝畸形标识。 */
    fun canonicalUuid(value: String?): String? = runCatching {
        value?.takeIf { UUID.fromString(it).toString() == it }
    }.getOrNull()

    /** 按行增量解析，兼容任意分块；超长业务输出不会无限占用内存。 */
    class Lines(private val consumer: (String) -> Unit) {
        private val pending = StringBuilder()
        private var overflow = false

        @Synchronized
        fun accept(text: String) {
            for (character in text) {
                if (character == '\n') {
                    if (!overflow) consumer(pending.toString())
                    pending.setLength(0)
                    overflow = false
                } else if (character != '\r' && !overflow) {
                    if (pending.length >= MAX_LINE_LENGTH) {
                        pending.setLength(0)
                        overflow = true
                    } else pending.append(character)
                }
            }
        }
    }
}
