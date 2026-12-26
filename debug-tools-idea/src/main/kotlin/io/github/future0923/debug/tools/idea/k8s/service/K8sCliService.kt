package io.github.future0923.debug.tools.idea.k8s.service

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessOutput
import com.intellij.execution.util.ExecUtil
import com.intellij.openapi.diagnostic.Logger
import io.github.future0923.debug.tools.idea.k8s.model.K8sContext
import io.github.future0923.debug.tools.idea.k8s.model.K8sTargetItem
import io.github.future0923.debug.tools.idea.k8s.model.K8sTargetType
import java.io.BufferedReader
import java.io.File
import java.io.FileReader
import java.nio.charset.StandardCharsets

class K8sCliService private constructor() {

    companion object {
        private val LOG = Logger.getInstance(K8sCliService::class.java)
        val instance = K8sCliService()
    }

    fun resolveKubectlPath(): String {
        val userHome = System.getProperty("user.home")
        val candidates = arrayOf(
            "$userHome\\AppData\\Local\\Microsoft\\WinGet\\Links\\kubectl.exe",
            "$userHome\\AppData\\Local\\Microsoft\\WinGet\\Packages\\Kubernetes.kubectl_Microsoft.Winget.Source_8wekyb3d8bbwe\\kubectl.exe",
            "C:\\Program Files\\Kubernetes\\kubectl.exe",
            "C:\\ProgramData\\chocolatey\\bin\\kubectl.exe",
            "kubectl.exe",
            "kubectl"
        )
        for (c in candidates) {
            val f = File(c)
            if (f.isAbsolute && f.exists()) {
                return f.absolutePath
            }
        }
        return "kubectl"
    }

    private fun createBaseCommandLine(context: String?, vararg args: String): GeneralCommandLine {
        return createBaseCommandLineWithWorkDir(context, null, *args)
    }

    private fun createBaseCommandLineWithWorkDir(context: String?, workDir: File?, vararg args: String): GeneralCommandLine {
        val commandLine = GeneralCommandLine()
        commandLine.exePath = resolveKubectlPath()
        if (workDir != null && workDir.exists()) {
            commandLine.setWorkDirectory(workDir)
        }
        if (!context.isNullOrEmpty()) {
            commandLine.addParameters("--context", context)
        }
        commandLine.addParameters(*args)
        commandLine.charset = StandardCharsets.UTF_8
        commandLine.withEnvironment("PYTHONIOENCODING", "utf-8")
        return commandLine
    }

    @Throws(Exception::class)
    fun runKubectlWithWorkDir(context: String?, timeoutMs: Int, workDir: File?, vararg args: String): ProcessOutput {
        val cmd = createBaseCommandLineWithWorkDir(context, workDir, *args)
        LOG.info("Running: ${cmd.commandLineString}")
        val output = ExecUtil.execAndGetOutput(cmd, timeoutMs)
        if (output.exitCode != 0) {
            LOG.warn("Command failed (exit ${output.exitCode}): ${output.stderr}")
        }
        return output
    }

    @Throws(Exception::class)
    fun runKubectl(context: String?, timeoutMs: Int, vararg args: String): ProcessOutput {
        return runKubectlWithWorkDir(context, timeoutMs, null, *args)
    }

    @Throws(Exception::class)
    fun runKubectl(timeoutMs: Int, vararg args: String): ProcessOutput {
        return runKubectl(null, timeoutMs, *args)
    }

    fun getKubeConfigFile(): File {
        val env = System.getenv("KUBECONFIG")
        if (!env.isNullOrBlank()) {
            val f = File(env)
            if (f.exists()) return f
        }
        return File(System.getProperty("user.home"), ".kube/config")
    }

    fun getCurrentContext(): String {
        try {
            val output = runKubectl(5000, "config", "current-context")
            if (output.exitCode == 0) {
                return output.stdout.trim()
            }
        } catch (e: Exception) {
            LOG.warn("Failed to get current context via CLI", e)
        }
        val config = getKubeConfigFile()
        if (config.exists()) {
            try {
                BufferedReader(FileReader(config, StandardCharsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val trimmed = line!!.trim()
                        if (trimmed.startsWith("current-context:")) {
                            return trimmed.substring("current-context:".length).trim().replace("\"", "").replace("'", "")
                        }
                    }
                }
            } catch (ignored: Exception) {
            }
        }
        return ""
    }

    fun getContexts(): List<K8sContext> {
        val contexts = mutableListOf<K8sContext>()
        try {
            val output = runKubectl(8000, "config", "view", "-o", "json")
            if (output.exitCode == 0) {
                val root = JsonParser.parseString(output.stdout).asJsonObject
                val current = if (root.has("current-context") && !root.get("current-context").isJsonNull) {
                    root.get("current-context").asString
                } else ""

                if (root.has("contexts") && root.get("contexts").isJsonArray) {
                    val ctxList = root.getAsJsonArray("contexts")
                    for (el in ctxList) {
                        val item = el.asJsonObject
                        val name = if (item.has("name")) item.get("name").asString else ""
                        val ctxObj = if (item.has("context")) item.getAsJsonObject("context") else null
                        val cluster = if (ctxObj != null && ctxObj.has("cluster")) ctxObj.get("cluster").asString else ""
                        val user = if (ctxObj != null && ctxObj.has("user")) ctxObj.get("user").asString else ""
                        val ns = if (ctxObj != null && ctxObj.has("namespace")) ctxObj.get("namespace").asString else "default"
                        contexts.add(K8sContext(name, cluster, user, ns, name == current))
                    }
                }
            }
        } catch (e: Exception) {
            LOG.warn("Failed to list contexts via kubectl", e)
        }

        if (contexts.isEmpty()) {
            contexts.addAll(parseKubeConfigFileDirectly())
        }
        return contexts
    }

    private fun parseKubeConfigFileDirectly(): List<K8sContext> {
        val result = mutableListOf<K8sContext>()
        val config = getKubeConfigFile()
        if (!config.exists()) return result

        try {
            BufferedReader(FileReader(config, StandardCharsets.UTF_8)).use { reader ->
                var currentCtx = ""
                val allLines = mutableListOf<String>()
                reader.forEachLine { line ->
                    allLines.add(line)
                    val trimmed = line.trim()
                    if (trimmed.startsWith("current-context:")) {
                        currentCtx = trimmed.substring("current-context:".length).trim().replace("\"", "").replace("'", "")
                    }
                }

                var inContexts = false
                var ctxName: String? = null
                var cluster = ""
                var user = ""
                var ns = "default"

                for (raw in allLines) {
                    val trimmed = raw.trim()
                    if (trimmed == "contexts:") {
                        inContexts = true
                        continue
                    }
                    if (inContexts && raw.startsWith("- context:") || raw.startsWith("- name:") || (inContexts && !raw.startsWith(" ") && !raw.startsWith("-") && raw.contains(":"))) {
                        if (ctxName != null) {
                            result.add(K8sContext(ctxName, cluster, user, ns, ctxName == currentCtx))
                            ctxName = null
                            cluster = ""
                            user = ""
                            ns = "default"
                        }
                        if (!raw.startsWith(" ") && !raw.startsWith("-")) {
                            inContexts = false
                        }
                    }
                    if (inContexts) {
                        if (trimmed.startsWith("name:")) {
                            ctxName = trimmed.substring("name:".length).trim().replace("\"", "").replace("'", "")
                        } else if (trimmed.startsWith("cluster:")) {
                            cluster = trimmed.substring("cluster:".length).trim().replace("\"", "").replace("'", "")
                        } else if (trimmed.startsWith("user:")) {
                            user = trimmed.substring("user:".length).trim().replace("\"", "").replace("'", "")
                        } else if (trimmed.startsWith("namespace:")) {
                            ns = trimmed.substring("namespace:".length).trim().replace("\"", "").replace("'", "")
                        }
                    }
                }
                if (ctxName != null) {
                    result.add(K8sContext(ctxName, cluster, user, ns, ctxName == currentCtx))
                }
            }
        } catch (e: Exception) {
            LOG.warn("Failed to parse ~/.kube/config directly", e)
        }
        return result
    }

    fun getNamespaces(context: String? = null): List<String> {
        val namespaces = mutableListOf<String>()
        try {
            val output = runKubectl(context, 10000, "get", "namespaces", "-o", "json")
            if (output.exitCode == 0) {
                val root = JsonParser.parseString(output.stdout).asJsonObject
                if (root.has("items") && root.get("items").isJsonArray) {
                    for (el in root.getAsJsonArray("items")) {
                        val item = el.asJsonObject
                        if (item.has("metadata")) {
                            val meta = item.getAsJsonObject("metadata")
                            if (meta.has("name")) {
                                val name = meta.get("name").asString
                                if (name.isNotEmpty()) {
                                    namespaces.add(name)
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            LOG.warn("Failed to list namespaces via kubectl", e)
        }
        if (namespaces.isEmpty()) {
            namespaces.add("default")
        }
        return namespaces
    }

    private fun isDebuggingToolSpec(vararg strings: String?): Boolean {
        return strings.any { str ->
            if (str.isNullOrBlank()) false
            else {
                val lower = str.lowercase()
                lower.contains("debug-tool") || lower.contains("debugtool")
            }
        }
    }

    internal fun checkContainerHasDebugTools(containerObj: JsonObject): Boolean {
        if (containerObj.has("env") && containerObj.get("env").isJsonArray) {
            for (eEl in containerObj.getAsJsonArray("env")) {
                if (eEl.isJsonObject) {
                    val eObj = eEl.asJsonObject
                    val eName = if (eObj.has("name")) eObj.get("name").asString else ""
                    val eVal = if (eObj.has("value")) eObj.get("value").asString else ""
                    if (isDebuggingToolSpec(eName, eVal)) return true
                }
            }
        }
        if (containerObj.has("args") && containerObj.get("args").isJsonArray) {
            for (aEl in containerObj.getAsJsonArray("args")) {
                if (aEl.isJsonPrimitive && isDebuggingToolSpec(aEl.asString)) return true
            }
        }
        if (containerObj.has("command") && containerObj.get("command").isJsonArray) {
            for (cmdEl in containerObj.getAsJsonArray("command")) {
                if (cmdEl.isJsonPrimitive && isDebuggingToolSpec(cmdEl.asString)) return true
            }
        }
        if (containerObj.has("ports") && containerObj.get("ports").isJsonArray) {
            for (pEl in containerObj.getAsJsonArray("ports")) {
                if (pEl.isJsonObject) {
                    val pObj = pEl.asJsonObject
                    val port = if (pObj.has("containerPort")) pObj.get("containerPort").asInt else 0
                    val portName = if (pObj.has("name")) pObj.get("name").asString else ""
                    if (port == 12345 || port == 22222 || isDebuggingToolSpec(portName)) return true
                }
            }
        }
        return false
    }

    internal fun checkSpecHasDebugTools(spec: JsonObject, meta: JsonObject? = null): Boolean {
        if (meta != null) {
            val labels = if (meta.has("labels")) meta.get("labels").toString() else ""
            val annotations = if (meta.has("annotations")) meta.get("annotations").toString() else ""
            if (isDebuggingToolSpec(labels, annotations)) return true
        }
        if (spec.has("containers") && spec.get("containers").isJsonArray) {
            for (c in spec.getAsJsonArray("containers")) {
                if (c.isJsonObject && checkContainerHasDebugTools(c.asJsonObject)) return true
            }
        }
        return false
    }

    fun getPods(context: String? = null, namespace: String): List<K8sTargetItem> {
        val result = mutableListOf<K8sTargetItem>()
        try {
            val output = runKubectl(context, 12000, "get", "pods", "-n", namespace, "-o", "json")
            if (output.exitCode == 0) {
                val root = JsonParser.parseString(output.stdout).asJsonObject
                if (root.has("items") && root.get("items").isJsonArray) {
                    for (el in root.getAsJsonArray("items")) {
                        val item = el.asJsonObject
                        if (item.has("metadata") && item.has("status")) {
                            val meta = item.getAsJsonObject("metadata")
                            val status = item.getAsJsonObject("status")
                            val name = if (meta.has("name")) meta.get("name").asString else ""
                            val phase = if (status.has("phase")) status.get("phase").asString else "Unknown"
                            val targetItem = K8sTargetItem(name, K8sTargetType.POD, namespace, phase, phase)

                            if (item.has("spec")) {
                                val spec = item.getAsJsonObject("spec")
                                targetItem.hasDebugTools = checkSpecHasDebugTools(spec, meta)
                                if (spec.has("containers") && spec.get("containers").isJsonArray) {
                                    for (cEl in spec.getAsJsonArray("containers")) {
                                        val containerObj = cEl.asJsonObject
                                        if (containerObj.has("name")) {
                                            val cName = containerObj.get("name").asString
                                            targetItem.addContainer(cName)
                                            if (containerObj.has("ports") && containerObj.get("ports").isJsonArray) {
                                                for (pEl in containerObj.getAsJsonArray("ports")) {
                                                    val pObj = pEl.asJsonObject
                                                    if (pObj.has("containerPort")) {
                                                        targetItem.addContainerPort(cName, pObj.get("containerPort").asInt)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            result.add(targetItem)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            LOG.warn("Failed to get pods in $namespace", e)
        }
        return result
    }

    fun getDeployments(context: String? = null, namespace: String): List<K8sTargetItem> {
        val result = mutableListOf<K8sTargetItem>()
        try {
            val output = runKubectl(context, 12000, "get", "deployments", "-n", namespace, "-o", "json")
            if (output.exitCode == 0) {
                val root = JsonParser.parseString(output.stdout).asJsonObject
                if (root.has("items") && root.get("items").isJsonArray) {
                    for (el in root.getAsJsonArray("items")) {
                        val item = el.asJsonObject
                        if (item.has("metadata")) {
                            val meta = item.getAsJsonObject("metadata")
                            val status = if (item.has("status")) item.getAsJsonObject("status") else null
                            val name = if (meta.has("name")) meta.get("name").asString else ""
                            val ready = if (status != null && status.has("readyReplicas")) status.get("readyReplicas").asInt else 0
                            val total = if (status != null && status.has("replicas")) status.get("replicas").asInt else 0
                            val statusStr = "$ready/$total ready"
                            val targetItem = K8sTargetItem(name, K8sTargetType.DEPLOYMENT, namespace, statusStr, statusStr)

                            if (item.has("spec")) {
                                val spec = item.getAsJsonObject("spec")
                                targetItem.hasDebugTools = checkSpecHasDebugTools(spec, meta)
                                if (spec.has("template")) {
                                    val template = spec.getAsJsonObject("template")
                                    if (template.has("spec")) {
                                        val tSpec = template.getAsJsonObject("spec")
                                        val tMeta = if (template.has("metadata")) template.getAsJsonObject("metadata") else null
                                        if (!targetItem.hasDebugTools) {
                                            targetItem.hasDebugTools = checkSpecHasDebugTools(tSpec, tMeta)
                                        }
                                        if (tSpec.has("containers") && tSpec.get("containers").isJsonArray) {
                                            for (cEl in tSpec.getAsJsonArray("containers")) {
                                                val containerObj = cEl.asJsonObject
                                                if (containerObj.has("name")) {
                                                    val cName = containerObj.get("name").asString
                                                    targetItem.addContainer(cName)
                                                    if (containerObj.has("ports") && containerObj.get("ports").isJsonArray) {
                                                        for (pEl in containerObj.getAsJsonArray("ports")) {
                                                            val pObj = pEl.asJsonObject
                                                            if (pObj.has("containerPort")) {
                                                                targetItem.addContainerPort(cName, pObj.get("containerPort").asInt)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            result.add(targetItem)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            LOG.warn("Failed to get deployments in $namespace", e)
        }
        return result
    }

    fun getServicePorts(context: String? = null, namespace: String): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        try {
            val output = runKubectl(context, 12000, "get", "svc", "-n", namespace, "-o", "json")
            if (output.exitCode == 0) {
                val json = JsonParser.parseString(output.stdout).asJsonObject
                if (json.has("items") && json.get("items").isJsonArray) {
                    for (itemEl in json.getAsJsonArray("items")) {
                        val item = itemEl.asJsonObject
                        val metadata = item.getAsJsonObject("metadata") ?: continue
                        val svcName = metadata.get("name")?.asString ?: continue
                        val spec = item.getAsJsonObject("spec") ?: continue
                        if (spec.has("ports") && spec.get("ports").isJsonArray) {
                            for (pEl in spec.getAsJsonArray("ports")) {
                                val pObj = pEl.asJsonObject
                                var port = 0
                                if (pObj.has("targetPort")) {
                                    try {
                                        port = pObj.get("targetPort").asInt
                                    } catch (_: Exception) {
                                    }
                                }
                                if (port <= 0 && pObj.has("port")) {
                                    try {
                                        port = pObj.get("port").asInt
                                    } catch (_: Exception) {
                                    }
                                }
                                if (port > 0) {
                                    result[svcName] = port
                                    break
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            LOG.warn("Failed to parse services json in $namespace", e)
        }
        return result
    }

    fun resolvePodItemForDeployment(context: String? = null, namespace: String, deploymentName: String): K8sTargetItem? {
        val pods = getPods(context, namespace)
        for (pod in pods) {
            if ("Running".equals(pod.status, ignoreCase = true) && pod.name.startsWith("$deploymentName-")) {
                return pod
            }
        }
        for (pod in pods) {
            if (pod.name.startsWith("$deploymentName-")) {
                return pod
            }
        }
        return null
    }

    fun resolvePodForDeployment(context: String? = null, namespace: String, deploymentName: String): String? {
        return resolvePodItemForDeployment(context, namespace, deploymentName)?.name
    }

    @Throws(Exception::class)
    fun execInPod(
        context: String? = null,
        namespace: String,
        pod: String,
        container: String?,
        command: String,
        timeoutMs: Int = 30000
    ): String {
        val args = mutableListOf("exec", pod, "-n", namespace)
        if (!container.isNullOrEmpty()) {
            args.add("-c")
            args.add(container)
        }
        args.addAll(listOf("--", "sh", "-c", command))

        val output = runKubectl(context, timeoutMs, *args.toTypedArray())
        return output.stdout
    }

    @Throws(Exception::class)
    fun copyToPod(
        context: String? = null,
        localFile: File,
        namespace: String,
        pod: String,
        remotePath: String,
        container: String? = null
    ) {
        val parentDir = localFile.parentFile
        val localParam = if (parentDir != null && parentDir.exists()) {
            // On Windows, absolute paths like C:\... contain colons which confuses kubectl cp.
            // Using relative path with working directory completely avoids the colon issue.
            "./${localFile.name}"
        } else {
            localFile.name
        }
        val args = mutableListOf(
            "cp",
            localParam,
            "$namespace/$pod:$remotePath"
        )
        if (!container.isNullOrEmpty()) {
            args.add("-c")
            args.add(container)
        }
        val output = runKubectlWithWorkDir(context, 60000, parentDir, *args.toTypedArray())
        if (output.exitCode != 0) {
            val errMsg = output.stderr.trim()
            LOG.warn("kubectl cp failed: $errMsg. Trying stream upload fallback via kubectl exec...")
            try {
                uploadViaStream(context, localFile, namespace, pod, remotePath, container)
            } catch (e: Exception) {
                LOG.error("Stream upload fallback also failed: ${e.message}", e)
                throw RuntimeException("kubectl cp failed: $errMsg (stream fallback: ${e.message})")
            }
        }
    }

    @Throws(Exception::class)
    fun uploadViaStream(
        context: String? = null,
        localFile: File,
        namespace: String,
        pod: String,
        remotePath: String,
        container: String? = null
    ) {
        val args = mutableListOf("exec", "-i", "-n", namespace, pod)
        if (!container.isNullOrEmpty()) {
            args.add("-c")
            args.add(container)
        }
        args.addAll(listOf("--", "sh", "-c", "cat > '$remotePath'"))
        val cmd = createBaseCommandLine(context, *args.toTypedArray())
        val process = cmd.createProcess()
        val stderrFuture = java.util.concurrent.CompletableFuture.supplyAsync {
            runCatching { process.errorStream.bufferedReader().readText().trim() }.getOrDefault("")
        }
        var copyError: Exception? = null
        try {
            localFile.inputStream().use { input ->
                process.outputStream.use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
        } catch (e: Exception) {
            copyError = e
        }
        val exitCode = process.waitFor()
        val err = stderrFuture.join()
        if (exitCode != 0 || copyError != null) {
            val detail = err.ifEmpty { copyError?.message ?: "unknown error" }
            throw RuntimeException("Stream upload failed (exit $exitCode): $detail", copyError)
        }
    }

    @Throws(Exception::class)
    fun startPortForward(
        context: String? = null,
        namespace: String,
        pod: String,
        localTcp: Int,
        remoteTcp: Int,
        localHttp: Int,
        remoteHttp: Int
    ): ProcessHandler {
        val cmd = createBaseCommandLine(
            context,
            "port-forward",
            "pod/$pod",
            "$localTcp:$remoteTcp",
            "$localHttp:$remoteHttp",
            "-n", namespace
        )
        return OSProcessHandler(cmd)
    }
}
