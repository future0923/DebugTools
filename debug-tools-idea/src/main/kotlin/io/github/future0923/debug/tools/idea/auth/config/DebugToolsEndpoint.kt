package io.github.future0923.debug.tools.idea.auth.config

import java.util.Properties

data class DebugToolsEndpoint(
    val env: String,
    val apiBaseUrl: String,
    val webBaseUrl: String,
) {

    fun apiUrl(path: String): String = join(apiBaseUrl, path)

    fun webUrl(path: String): String = join(webBaseUrl, path)

    private fun join(baseUrl: String, path: String): String {
        val normalizedPath = path.trimStart('/')
        return "$baseUrl/$normalizedPath"
    }

    companion object {
        private const val RESOURCE = "/debug-tools-endpoints.properties"

        // 运行时只读取构建期注入的端点，最终用户不能在 IDEA 设置中切换环境。
        val current: DebugToolsEndpoint by lazy {
            val properties = Properties()
            val stream = DebugToolsEndpoint::class.java.getResourceAsStream(RESOURCE)
                ?: error("Missing $RESOURCE")
            stream.use { properties.load(it) }
            fromProperties(properties)
        }

        fun fromProperties(properties: Properties): DebugToolsEndpoint {
            return DebugToolsEndpoint(
                env = properties.getProperty("debugTools.env").orEmpty(),
                apiBaseUrl = normalizeBaseUrl(properties.getProperty("debugTools.apiBaseUrl").orEmpty()),
                webBaseUrl = normalizeBaseUrl(properties.getProperty("debugTools.webBaseUrl").orEmpty()),
            )
        }

        private fun normalizeBaseUrl(value: String): String {
            return value.trim().trimEnd('/')
        }
    }
}
