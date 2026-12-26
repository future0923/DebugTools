package io.github.future0923.debug.tools.idea.k8s.model

data class K8sTargetItem(
    val name: String,
    val type: K8sTargetType,
    val namespace: String,
    val status: String,
    val detail: String,
    val containers: MutableList<String> = mutableListOf(),
    val containerPorts: MutableMap<String, MutableList<Int>> = mutableMapOf(),
    var servicePort: Int? = null,
    var hasDebugTools: Boolean = false,
) {
    fun addContainer(container: String) {
        if (!containers.contains(container)) {
            containers.add(container)
        }
    }

    fun addContainerPort(container: String, port: Int) {
        if (port > 0) {
            val list = containerPorts.computeIfAbsent(container) { mutableListOf() }
            if (!list.contains(port)) {
                list.add(port)
            }
        }
    }

    /**
     * 校验并解析属于当前目标的有效容器名。
     * 若传入的 preferredContainer 不在当前目标的 containers 列表中（例如快速切换目标时遗留的旧容器名），
     * 自动回退为当前目标的首个非代理业务容器。
     */
    fun resolveValidContainer(preferredContainer: String? = null): String? {
        if (!preferredContainer.isNullOrEmpty() && containers.contains(preferredContainer)) {
            return preferredContainer
        }
        val nonProxy = containers.firstOrNull {
            !"istio-proxy".equals(it, ignoreCase = true) && !"linkerd-proxy".equals(it, ignoreCase = true)
        }
        return nonProxy ?: containers.firstOrNull()
    }

    /**
     * 获取指定容器或首个业务容器的主业务端口（例如 8080）。
     * 优先从容器声明的 containerPorts 获取，若未声明则降级使用关联 Kubernetes Service 的业务端口。
     */
    fun getPrimaryBusinessPort(container: String? = null): Int? {
        val validContainer = resolveValidContainer(container)
        if (!validContainer.isNullOrEmpty()) {
            val ports = containerPorts[validContainer]
            if (!ports.isNullOrEmpty()) {
                return ports.first()
            }
        }
        for (c in containers) {
            if (!"istio-proxy".equals(c, ignoreCase = true) && !"linkerd-proxy".equals(c, ignoreCase = true)) {
                val ports = containerPorts[c]
                if (!ports.isNullOrEmpty()) {
                    return ports.first()
                }
            }
        }
        val portFromContainer = containerPorts.values.firstOrNull { it.isNotEmpty() }?.firstOrNull()
        if (portFromContainer != null && portFromContainer > 0) {
            return portFromContainer
        }
        return servicePort
    }

    val displayName: String
        get() = "${type.name.lowercase()}/$name"
}
