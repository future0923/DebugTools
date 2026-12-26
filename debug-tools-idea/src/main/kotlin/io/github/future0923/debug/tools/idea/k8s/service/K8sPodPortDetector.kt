package io.github.future0923.debug.tools.idea.k8s.service

import com.intellij.openapi.diagnostic.Logger

/**
 * Pod 运行时探针服务，负责探测容器内部实际运行的 Java 进程、DebugTools Agent 参数与端口配置。
 */
class K8sPodPortDetector private constructor() {

    companion object {
        private val LOG = Logger.getInstance(K8sPodPortDetector::class.java)
        val instance = K8sPodPortDetector()

        private val TCP_PORT_REGEX = Regex("""[?&,]tcpPort=(\d+)""")
        private val HTTP_PORT_REGEX = Regex("""[?&,]httpPort=(\d+)""")
        private val APP_NAME_REGEX = Regex("""[?&,]applicationName=([^, &]+)""")

        private val SERVER_PORT_REGEX = Regex("""^SERVER_PORT=(\d+)$""", RegexOption.MULTILINE)
        private val PORT_REGEX = Regex("""^PORT=(\d+)$""", RegexOption.MULTILINE)
        private val SERVICE_PORT_HTTP_REGEX = Regex("""^[A-Z0-9_-]+_SERVICE_PORT_HTTP=(\d+)$""", RegexOption.MULTILINE)
        private val K8S_PORT_REGEX = Regex("""^[A-Z0-9_-]+_PORT_(\d+)_TCP_PORT=\1$""", RegexOption.MULTILINE)
    }

    data class PortProbeResult(
        val isAgentRunning: Boolean,
        val tcpPort: Int? = null,
        val httpPort: Int? = null,
        val bizPort: Int? = null,
        val applicationName: String? = null,
        val rawCmdline: String? = null,
    )

    internal fun evaluateProbeState(
        cmdlineOutput: String,
        arePortsListening: (tcpPort: Int, httpPort: Int) -> Boolean,
        verifyDefaultAgent: () -> Boolean,
        envOutput: String = "",
    ): PortProbeResult {
        var rawCmdline = ""
        var isAgentRunning = false
        var detectedTcp: Int? = null
        var detectedHttp: Int? = null
        var detectedAppName: String? = null

        for (line in cmdlineOutput.lines()) {
            val trimmed = line.trim()
            if (trimmed.contains("debug-tools-agent") || (trimmed.contains("tcpPort=") && trimmed.contains("httpPort="))) {
                rawCmdline = trimmed
                break
            }
        }

        if (rawCmdline.isNotEmpty()) {
            val tcpMatch = TCP_PORT_REGEX.find(rawCmdline) ?: Regex("""tcpPort=(\d+)""").find(rawCmdline)
            val httpMatch = HTTP_PORT_REGEX.find(rawCmdline) ?: Regex("""httpPort=(\d+)""").find(rawCmdline)
            val appMatch = APP_NAME_REGEX.find(rawCmdline) ?: Regex("""applicationName=([^, &]+)""").find(rawCmdline)

            val cmdTcp = tcpMatch?.groupValues?.get(1)?.toIntOrNull()
            val cmdHttp = httpMatch?.groupValues?.get(1)?.toIntOrNull()
            detectedAppName = appMatch?.groupValues?.get(1)

            if (cmdTcp != null && cmdHttp != null) {
                val isListening = arePortsListening(cmdTcp, cmdHttp)
                if (isListening) {
                    isAgentRunning = true
                    detectedTcp = cmdTcp
                    detectedHttp = cmdHttp
                }
            }
        }

        if (!isAgentRunning) {
            if (arePortsListening(12345, 22222) && (rawCmdline.contains("debug-tools-agent") || verifyDefaultAgent())) {
                isAgentRunning = true
                detectedTcp = 12345
                detectedHttp = 22222
            }
        }

        val serverPortMatch = SERVER_PORT_REGEX.find(envOutput)
        val portMatch = PORT_REGEX.find(envOutput)
        val serviceHttpMatch = SERVICE_PORT_HTTP_REGEX.find(envOutput)
        val k8sPortMatch = K8S_PORT_REGEX.find(envOutput)

        val detectedBizPort = serverPortMatch?.groupValues?.get(1)?.toIntOrNull()
            ?: portMatch?.groupValues?.get(1)?.toIntOrNull()
            ?: serviceHttpMatch?.groupValues?.get(1)?.toIntOrNull()
            ?: k8sPortMatch?.groupValues?.get(1)?.toIntOrNull()

        return PortProbeResult(
            isAgentRunning = isAgentRunning,
            tcpPort = detectedTcp,
            httpPort = detectedHttp,
            bizPort = detectedBizPort,
            applicationName = detectedAppName,
            rawCmdline = rawCmdline.takeIf { it.isNotEmpty() },
        )
    }

    /**
     * 校验容器内默认端口 (12345/22222) 上监听的进程是否确为 DebugTools Agent（而非恰巧占用该端口的业务进程）：
     * 优先请求容器内 http://127.0.0.1:{httpPort}/capabilities 校验响应契约字段，若无 curl/wget 则检查进程内存映射 /proc/<pid>/maps 是否已加载 debug-tools-agent。
     */
    fun verifyDefaultAgentInPod(
        context: String? = null,
        namespace: String,
        pod: String,
        container: String? = null,
        httpPort: Int = 22222,
        timeoutMs: Int = 5000,
    ): Boolean {
        val verifyCmd =
            "if command -v curl >/dev/null 2>&1; then " +
                "curl -fsS --max-time 2 http://127.0.0.1:$httpPort/capabilities 2>/dev/null; " +
            "elif command -v wget >/dev/null 2>&1; then " +
                "wget -qO- --timeout=2 http://127.0.0.1:$httpPort/capabilities 2>/dev/null; " +
            "elif grep -qa 'debug-tools-agent' /proc/[0-9]*/maps /proc/[0-9]*/cmdline 2>/dev/null; then " +
                "echo 'AGENT_VERIFIED_BY_PROC'; " +
            "fi"
        return try {
            val out = K8sCliService.instance.execInPod(context, namespace, pod, container, verifyCmd, timeoutMs = timeoutMs).trim()
            out.contains("agentInstanceId") || out.contains("processId") || out.contains("AGENT_VERIFIED_BY_PROC")
        } catch (e: Exception) {
            LOG.debug("Default agent verification on port $httpPort in pod $pod failed: ${e.message}")
            false
        }
    }

    /**
     * 探测目标 Pod / Container 的运行状态：
     * 1. 检查是否存在已挂载/注入的 DebugTools Agent 及具体 tcpPort / httpPort；
     * 2. 检查 Agent 端口是否处于监听状态；
     * 3. 提取业务端口作为推导兜底。
     */
    fun detectPorts(
        context: String? = null,
        namespace: String,
        pod: String,
        container: String? = null,
        timeoutMs: Int = 8000,
    ): PortProbeResult {
        val cli = K8sCliService.instance
        var cmdlineOutput = ""
        try {
            val cmdlineScanCmd = "for c in /proc/[0-9]*/cmdline; do tr '\\0' ' ' < \"\$c\" 2>/dev/null; echo \"\"; done"
            cmdlineOutput = cli.execInPod(context, namespace, pod, container, cmdlineScanCmd, timeoutMs = timeoutMs)
            if (cmdlineOutput.isBlank()) {
                cmdlineOutput = cli.execInPod(context, namespace, pod, container, "cat /proc/1/cmdline 2>/dev/null | tr '\\0' ' '", timeoutMs = timeoutMs)
            }
        } catch (e: Exception) {
            LOG.warn("Failed to probe pod cmdline in $pod: ${e.message}")
        }

        var envOutput = ""
        try {
            val envCmd = "env 2>/dev/null | grep -iE 'port'"
            envOutput = cli.execInPod(context, namespace, pod, container, envCmd, timeoutMs = 5000)
        } catch (e: Exception) {
            LOG.debug("Could not probe business port from env: ${e.message}")
        }

        return evaluateProbeState(
            cmdlineOutput = cmdlineOutput,
            arePortsListening = { tcp, http ->
                try {
                    val listening = K8sAgentInjector.instance.areContainerPortsListening(context, namespace, pod, container, tcp, http)
                    LOG.info("Probed DebugTools agent in pod $pod: tcpPort=$tcp, httpPort=$http, listening=$listening")
                    listening
                } catch (e: Exception) {
                    false
                }
            },
            verifyDefaultAgent = {
                verifyDefaultAgentInPod(context, namespace, pod, container, 22222)
            },
            envOutput = envOutput,
        )
    }

    /**
     * 在容器内检测并寻找未被占用的端口（自适应避让推导冲突）：
     * 读取容器内的 /proc/net/tcp 和 /proc/net/tcp6，若候选端口已被 LISTEN (0A)，
     * 则自动递增寻找下一个空闲端口，返回安全无冲突的 Pair(freeTcpPort, freeHttpPort)。
     */
    fun findAvailableRemotePortsInPod(
        context: String? = null,
        namespace: String,
        pod: String,
        container: String? = null,
        preferredTcp: Int,
        preferredHttp: Int,
        timeoutMs: Int = 8000,
    ): Pair<Int, Int> {
        val safePreferredTcp = if (preferredTcp in 1024..65535) preferredTcp else 28001
        val safePreferredHttp = if (preferredHttp in 1024..65535) preferredHttp else 18001

        val script = """
            find_free() {
              p=${'$'}1
              ex=${'$'}2
              while [ ${'$'}p -le 65535 ]; do
                if [ "${'$'}p" != "${'$'}ex" ]; then
                  h=$(printf "%04X" ${'$'}p)
                  if ! grep -i ":${'$'}h " /proc/net/tcp /proc/net/tcp6 2>/dev/null | grep -q " 0A "; then
                    echo ${'$'}p
                    return 0
                  fi
                fi
                p=${'$'}((p + 1))
              done
              echo ${'$'}1
            }
            TCP=$(find_free $safePreferredTcp 0)
            HTTP=$(find_free $safePreferredHttp ${'$'}TCP)
            echo "PORTS:${'$'}TCP,${'$'}HTTP"
        """.trimIndent()

        return try {
            val output = K8sCliService.instance.execInPod(context, namespace, pod, container, script, timeoutMs = timeoutMs)
            val match = Regex("""PORTS:(\d+),(\d+)""").find(output)
            if (match != null) {
                val actualTcp = match.groupValues[1].toInt()
                val actualHttp = match.groupValues[2].toInt()
                LOG.info("Resolved conflict-free remote ports in pod $pod: preferred=($safePreferredTcp, $safePreferredHttp), actual=($actualTcp, $actualHttp)")
                Pair(actualTcp, actualHttp)
            } else {
                Pair(safePreferredTcp, safePreferredHttp)
            }
        } catch (e: Exception) {
            LOG.warn("Failed to find available remote ports in pod $pod: ${e.message}, falling back to preferred ports", e)
            Pair(safePreferredTcp, safePreferredHttp)
        }
    }
}
