package io.github.future0923.debug.tools.idea.k8s.service

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.base.utils.DebugToolsLibUtils
import io.github.future0923.debug.tools.idea.action.QuickDebugAction
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

class K8sAgentInjector private constructor() {

    companion object {
        private val LOG = Logger.getInstance(K8sAgentInjector::class.java)
        val instance = K8sAgentInjector()
    }

    @Synchronized
    @Throws(Exception::class)
    fun extractResourceJar(jarName: String): File {
        if (jarName.startsWith("debug-tools-agent")) {
            val agentPath = DebugToolsGlobalSettingState.getInstance().loadAgentPath()
            if (agentPath.isNotEmpty() && File(agentPath).exists()) {
                return File(agentPath)
            }
        }

        val cacheDir = DebugToolsLibUtils.getDebugToolsLibDir()
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
        val targetFile = File(cacheDir, jarName)
        if (targetFile.exists() && targetFile.length() > 0 && !ProjectConstants.DEBUG) {
            return targetFile
        }

        val inStream = openResourceStream("/lib/$jarName")
            ?: openResourceStream(jarName)

        if (inStream == null) {
            if (targetFile.exists() && targetFile.length() > 0) {
                return targetFile
            }
            throw IllegalStateException("Embedded jar not found in plugin resources: /lib/$jarName")
        }

        inStream.use { input ->
            FileOutputStream(targetFile).use { out ->
                val buf = ByteArray(8192)
                var len: Int
                while (input.read(buf).also { len = it } > 0) {
                    out.write(buf, 0, len)
                }
            }
        }
        return targetFile
    }

    private fun openResourceStream(resName: String): InputStream? {
        val cleanName = resName.removePrefix("/")
        return javaClass.getResourceAsStream(resName)
            ?: javaClass.classLoader?.getResourceAsStream(cleanName)
            ?: QuickDebugAction::class.java.getResourceAsStream(resName)
            ?: QuickDebugAction::class.java.classLoader?.getResourceAsStream(cleanName)
            ?: Thread.currentThread().contextClassLoader?.getResourceAsStream(cleanName)
    }

    fun areContainerPortsListening(
        context: String?,
        namespace: String,
        pod: String,
        container: String?,
        tcpPort: Int,
        httpPort: Int
    ): Boolean {
        val hexTcp = String.format("%04X", tcpPort)
        val hexHttp = String.format("%04X", httpPort)
        val checkCmd = "if grep -i ':$hexTcp ' /proc/net/tcp /proc/net/tcp6 2>/dev/null | grep -q ' 0A ' && grep -i ':$hexHttp ' /proc/net/tcp /proc/net/tcp6 2>/dev/null | grep -q ' 0A '; then echo STATUS_LISTENING; else echo STATUS_NOT_LISTENING; fi"
        return try {
            val res = K8sCliService.instance.execInPod(context, namespace, pod, container, checkCmd, timeoutMs = 8000).trim()
            res.lines().any { it.trim() == "STATUS_LISTENING" }
        } catch (e: Exception) {
            LOG.warn("Failed to check if container ports are listening: ${e.message}")
            false
        }
    }

    fun waitForContainerPortsListening(
        context: String?,
        namespace: String,
        pod: String,
        container: String?,
        tcpPort: Int,
        httpPort: Int,
        timeoutSeconds: Int = 30,
        indicator: ProgressIndicator? = null
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            if (indicator?.isCanceled == true) {
                return false
            }
            if (areContainerPortsListening(context, namespace, pod, container, tcpPort, httpPort)) {
                return true
            }
            try {
                Thread.sleep(1000)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return false
    }

    @Throws(Exception::class)
    fun injectAgent(
        project: Project?,
        context: String? = null,
        namespace: String,
        pod: String,
        container: String?,
        remoteTcp: Int,
        remoteHttp: Int,
        indicator: ProgressIndicator? = null,
        targetPid: String? = null,
    ): Pair<Int, Int> {
        require(targetPid == null || targetPid.matches(Regex("[1-9][0-9]*"))) { "An explicit numeric Java PID is required" }
        val cli = K8sCliService.instance

        if (indicator != null) {
            indicator.text = "Checking if DebugTools agent is already running in pod $pod..."
            indicator.fraction = 0.2
        }

        // 1. Check if the Agent is ALREADY RUNNING & LISTENING on remoteTcp and remoteHttp
        if (areContainerPortsListening(context, namespace, pod, container, remoteTcp, remoteHttp) &&
            K8sPodPortDetector.instance.verifyDefaultAgentInPod(context, namespace, pod, container, remoteHttp)
        ) {
            LOG.info("DebugTools Agent is already running and listening on $remoteTcp/$remoteHttp in pod $pod (deployment integrated)")
            if (indicator != null) {
                indicator.text = "Agent is already running and listening on $remoteTcp/$remoteHttp"
                indicator.fraction = 0.8
            }
            return Pair(remoteTcp, remoteHttp)
        }

        // If not listening on derived remoteTcp/remoteHttp, check if already running on default 12345/22222
        if (remoteTcp != 12345 &&
            areContainerPortsListening(context, namespace, pod, container, 12345, 22222) &&
            K8sPodPortDetector.instance.verifyDefaultAgentInPod(context, namespace, pod, container, 22222)
        ) {
            LOG.info("DebugTools Agent is already running and listening on default 12345/22222 in pod $pod (deployment integrated)")
            if (indicator != null) {
                indicator.text = "Agent is already running on default 12345/22222"
                indicator.fraction = 0.8
            }
            return Pair(12345, 22222)
        }

        // 2. Agent is not running yet. Check if Agent jar already exists in container (e.g. integrated in deployment image)
        if (indicator != null) {
            indicator.text = "Detecting existing agent jar in container..."
            indicator.fraction = 0.3
        }

        val jarDetectCmd = "for p in /tmp/debug-tools-agent.jar /app/debug-tools-agent.jar /opt/agent/debug-tools-agent.jar /opt/debug-tools/debug-tools-agent.jar /root/.debugTools/lib/debug-tools-agent.jar; do if [ -f \"\$p\" ]; then echo \"JAR:\$p\"; exit 0; fi; done; CMD_JAR=\$(cat /proc/1/cmdline 2>/dev/null | tr '\\0' '\\n' | grep -o -- '-javaagent:[^= ]*debug-tools-agent[^= ]*\\.jar' | head -n 1 | cut -d: -f2-); if [ -n \"\$CMD_JAR\" ] && [ -f \"\$CMD_JAR\" ]; then echo \"JAR:\$CMD_JAR\"; exit 0; fi; FOUND=\$(find / -maxdepth 4 -name 'debug-tools-agent*.jar' 2>/dev/null | head -n 1); if [ -n \"\$FOUND\" ]; then echo \"JAR:\$FOUND\"; exit 0; fi; echo 'JAR:NONE'"

        var remoteAgentJar = "/tmp/debug-tools-agent.jar"
        var needUploadAgent = true

        try {
            val jarRes = cli.execInPod(context, namespace, pod, container, jarDetectCmd, timeoutMs = 10000).trim()
            val match = Regex("""JAR:(.+)""").find(jarRes)
            if (match != null) {
                val foundPath = match.groupValues[1].trim()
                if (foundPath != "NONE" && foundPath.isNotEmpty()) {
                    LOG.info("Found existing agent jar integrated in pod: $foundPath")
                    remoteAgentJar = foundPath
                    needUploadAgent = false
                }
            }
        } catch (e: Exception) {
            LOG.warn("Failed to check existing agent jar in pod: ${e.message}")
        }

        // Check if attach.jar exists
        val attachCheckCmd = "if [ -f /tmp/attach.jar ]; then echo EXISTS; else echo NONE; fi"
        val attachExists = try {
            cli.execInPod(context, namespace, pod, container, attachCheckCmd, timeoutMs = 8000).lines().any { it.trim() == "EXISTS" }
        } catch (_: Exception) {
            false
        }

        // 3. Upload jars if needed
        if (needUploadAgent) {
            if (indicator != null) {
                indicator.text = "Uploading debug-tools-agent.jar to pod..."
                indicator.fraction = 0.4
            }
            val settingAgentPath = DebugToolsGlobalSettingState.getInstance().loadAgentPath(project)
            val agentJar = if (settingAgentPath.isNotEmpty() && File(settingAgentPath).exists()) {
                File(settingAgentPath)
            } else {
                extractResourceJar("debug-tools-agent.jar")
            }
            cli.copyToPod(context, agentJar, namespace, pod, remoteAgentJar, container)
        }

        if (!attachExists) {
            if (indicator != null) {
                indicator.text = "Uploading attach.jar to pod..."
                indicator.fraction = 0.5
            }
            val attachJar = extractResourceJar("attach.jar")
            cli.copyToPod(context, attachJar, namespace, pod, "/tmp/attach.jar", container)
        }

        // 4. Discover Java PID via jps -l
        if (indicator != null) {
            indicator.text = "Detecting Java process in container..."
            indicator.fraction = 0.6
        }

        var pid = targetPid ?: "1"
        if (targetPid == null) {
            try {
                val jpsOut = cli.execInPod(context, namespace, pod, container, "jps -l", timeoutMs = 10000)
                for (rawLine in jpsOut.split("\\r?\\n".toRegex())) {
                    val line = rawLine.trim()
                    val parts = line.split("\\s+".toRegex())
                    if (parts.size >= 2 && !parts[1].endsWith("Jps")) {
                        pid = parts[0]
                        break
                    }
                }
            } catch (e: Exception) {
                LOG.warn("jps command failed, defaulting to PID 1", e)
                pid = "1"
            }
        }

        // 5. Discover tools.jar (Required by Java 8; Java 9+ has built-in jdk.attach module and does not use tools.jar)
        val findToolsCmd = "if [ -f /usr/local/openjdk-8/lib/tools.jar ]; then echo /usr/local/openjdk-8/lib/tools.jar; else find /usr /opt /lib -name 'tools.jar' 2>/dev/null | head -n 1; fi"
        var toolsJar = ""
        try {
            val found = cli.execInPod(context, namespace, pod, container, findToolsCmd, timeoutMs = 10000).trim()
            if (found.isNotEmpty()) {
                toolsJar = found
            }
        } catch (ignored: Exception) {
        }

        // 6. Ensure target remote ports inside Pod are available (not occupied by another process)
        val availablePorts = K8sPodPortDetector.instance.findAvailableRemotePortsInPod(
            context = context,
            namespace = namespace,
            pod = pod,
            container = container,
            preferredTcp = remoteTcp,
            preferredHttp = remoteHttp
        )
        val actualRemoteTcp = availablePorts.first
        val actualRemoteHttp = availablePorts.second
        if (actualRemoteTcp != remoteTcp || actualRemoteHttp != remoteHttp) {
            LOG.info("Preferred remote ports ($remoteTcp/$remoteHttp) were occupied in Pod $pod; auto-selected ($actualRemoteTcp/$actualRemoteHttp)")
        }

        // 7. Attach agent to target PID
        if (indicator != null) {
            indicator.text = "Attaching agent to Java PID $pid (TCP:$actualRemoteTcp, HTTP:$actualRemoteHttp)..."
            indicator.fraction = 0.65
        }

        val cp = if (toolsJar.isNotEmpty()) "$toolsJar:/tmp/attach.jar" else "/tmp/attach.jar"
        val attachCmd = "java -cp ${shellQuote(cp)} AttachTool $pid ${shellQuote(remoteAgentJar)} 'server=true,tcpPort=$actualRemoteTcp,httpPort=$actualRemoteHttp'"
        var attachOut = ""
        try {
            attachOut = cli.execInPod(context, namespace, pod, container, attachCmd, timeoutMs = 60000)
            LOG.info("Attach output: $attachOut")
        } catch (e: Exception) {
            LOG.warn("Attach command executed with notice: ${e.message}")
        }

        // 8. CRITICAL: Wait and verify that agent is ACTUALLY LISTENING on actualRemoteTcp and actualRemoteHttp
        if (indicator != null) {
            indicator.text = "Waiting for DebugTools agent to listen on port $actualRemoteTcp in container..."
            indicator.fraction = 0.75
        }

        val isReady = waitForContainerPortsListening(
            context = context,
            namespace = namespace,
            pod = pod,
            container = container,
            tcpPort = actualRemoteTcp,
            httpPort = actualRemoteHttp,
            timeoutSeconds = 30,
            indicator = indicator
        )

        if (!isReady) {
            throw RuntimeException("DebugTools Agent failed to listen on ports $actualRemoteTcp/$actualRemoteHttp in pod $pod within 30s. Attach output: $attachOut")
        }

        LOG.info("DebugTools Agent is verified listening on $actualRemoteTcp/$actualRemoteHttp in pod $pod")
        if (indicator != null) {
            indicator.fraction = 0.8
        }
        return Pair(actualRemoteTcp, actualRemoteHttp)
    }

    /** 文件路径来自容器探测输出，作为单个 shell 参数传递。 */
    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

}
