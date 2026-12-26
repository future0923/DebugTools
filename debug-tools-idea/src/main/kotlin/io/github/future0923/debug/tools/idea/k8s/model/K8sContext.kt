package io.github.future0923.debug.tools.idea.k8s.model

data class K8sContext(
    val name: String,
    val cluster: String = "",
    val user: String = "",
    val namespace: String = "default",
    val isCurrent: Boolean = false,
) {
    override fun toString(): String {
        return name + if (isCurrent) " (current)" else ""
    }
}
