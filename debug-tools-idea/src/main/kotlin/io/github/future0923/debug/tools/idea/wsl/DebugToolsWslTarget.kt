package io.github.future0923.debug.tools.idea.wsl

import com.intellij.execution.configurations.JavaParameters
import com.intellij.openapi.util.SystemInfo
import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.base.utils.DebugToolsLibUtils
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.jar.JarFile

/** WSL 发行版及其文件系统入口；不把 Linux PID 或路径解释成 Windows 资源。 */
internal data class DebugToolsWslTarget(val distribution: String, val uncServer: String = "wsl.localhost") {
    init {
        require(distribution.isNotBlank() && distribution !in listOf(".", "..") &&
                distribution.none { it == '/' || it == '\\' || it == '\u0000' })
        require(uncServer.equals("wsl.localhost", true) || uncServer.equals("wsl$", true))
    }

    /** 使用 SDK 所属发行版，项目位于 WSL 而实际使用 Windows SDK 时不会误判。 */
    fun hostPath(linuxPath: String): Path {
        require(linuxPath.startsWith('/') && linuxPath.split('/').none { it == ".." })
        return Path.of("//$uncServer/$distribution$linuxPath")
    }

    /** 仅在后台且 localhost 转发不可用时查询目标发行版地址，命令参数不经 shell。 */
    fun ipv4Addresses(): List<String> {
        val output = Files.createTempFile("debug-tools-wsl-ip-", ".txt")
        var process: Process? = null
        try {
            process = ProcessBuilder("wsl.exe", "--distribution", distribution, "--exec", "hostname", "-I")
                .redirectErrorStream(true).redirectOutput(output.toFile()).start()
            if (!process.waitFor(5, TimeUnit.SECONDS) || process.exitValue() != 0 || Files.size(output) > 16_384) {
                return emptyList()
            }
            return parseAddresses(Files.readString(output))
        } finally {
            process?.takeIf { it.isAlive }?.destroyForcibly()
            Files.deleteIfExists(output)
        }
    }

    companion object {
        /** 只读取 SDK 路径做环境路由，不执行 JDK，也不读取或校验版本。 */
        fun detect(parameters: JavaParameters): DebugToolsWslTarget? {
            if (!SystemInfo.isWindows) return null
            val sdk = parameters.jdk ?: return null
            return fromSdkPath(sdk.homePath) ?: fromSdkPath(sdk.homeDirectory?.path)
        }

        /** 只识别 SDK 的 WSL UNC 命名空间，普通网络共享不能被当作发行版。 */
        internal fun fromSdkPath(path: String?): DebugToolsWslTarget? {
            val normalized = path?.replace('\\', '/') ?: return null
            val match = Regex("^//(wsl\\$|wsl\\.localhost)/([^/]+)(?:/.*)?$", RegexOption.IGNORE_CASE)
                .matchEntire(normalized) ?: return null
            return runCatching { DebugToolsWslTarget(match.groupValues[2], match.groupValues[1]) }.getOrNull()
        }

        /** 过滤诊断文本及无效地址，防止把命令输出当作任意主机名解析。 */
        internal fun parseAddresses(output: String): List<String> = output.trim().split(Regex("\\s+"))
            .filter { value ->
                val parts = value.split('.')
                parts.size == 4 && parts.all { it.isNotEmpty() && it.all(Char::isDigit) && (it.toIntOrNull() ?: -1) in 0..255 } &&
                        parts[0] != "0" && parts[0] != "127"
            }.distinct().take(8)
    }
}

/** 一次启动独占一个目标目录，SQL/热部署配置随 agent 一起复制，避免 Windows 路径泄漏。 */
internal class WslLaunchFiles(val startupId: String, val linuxRoot: String, val hostRoot: Path) {
    /** 所有注入参数都使用 Linux 绝对路径，源文件名不进入目标命令行。 */
    fun targetPath(fileName: String): String = "$linuxRoot/$fileName"

    /** 默认缓存可能仍是同版本旧 jar；复制内置资源确保新握手实现生效。 */
    fun copyAgent(source: Path): String {
        val cached = Path.of(DebugToolsLibUtils.getDebugToolsLibDir().absolutePath,
            IdeaPluginProjectConstants.AGENT_TMP_PREFIX + ProjectConstants.VERSION + ".jar")
        val destination = hostRoot.resolve("agent.jar")
        if (source.toAbsolutePath().normalize() == cached.toAbsolutePath().normalize()) {
            val input = WslLaunchFiles::class.java.getResourceAsStream(IdeaPluginProjectConstants.AGENT_JAR_PATH)
                ?: error(DebugToolsBundle.message("error.wsl.agent.missing"))
            input.use { Files.copy(it, destination) }
        } else {
            Files.copy(source, destination)
        }
        JarFile(destination.toFile()).use { jar ->
            require(jar.getJarEntry("io/github/future0923/debug/tools/attach/DebugToolsStartupHandshake.class") != null) {
                DebugToolsBundle.message("error.wsl.agent.unsupported")
            }
        }
        return targetPath("agent.jar")
    }

    /** 配置文件通过复制保持内容不变，agent 参数只包含 Linux 侧路径。 */
    fun copyConfig(source: String?, fileName: String): String? {
        if (source.isNullOrBlank()) return null
        Files.copy(Path.of(source), hostRoot.resolve(fileName))
        return targetPath(fileName)
    }

    /** 只删除本次创建的目录，遍历不跟随符号链接。 */
    fun cleanup() {
        if (!Files.exists(hostRoot)) return
        Files.walk(hostRoot).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }

    companion object {
        fun create(target: DebugToolsWslTarget): WslLaunchFiles {
            val id = UUID.randomUUID().toString()
            val root = "/tmp/debug-tools-$id"
            val hostRoot = target.hostPath(root)
            Files.createDirectory(hostRoot)
            return WslLaunchFiles(id, root, hostRoot)
        }
    }
}
