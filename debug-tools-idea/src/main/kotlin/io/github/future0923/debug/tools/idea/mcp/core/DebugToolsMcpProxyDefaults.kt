package io.github.future0923.debug.tools.idea.mcp.core

/**
 * JDK dynamic proxy 的通用返回值兜底。
 *
 * MCP Server 接口如果未来增加本插件没有显式处理的方法，primitive 返回值不能
 * 直接返回 null。这里集中处理 JVM 默认值，避免各个 handler 重复维护同一段逻辑。
 */
internal object DebugToolsMcpProxyDefaults {

    /**
     * 根据 JVM 返回类型给动态代理未处理的方法返回默认值。
     *
     * 引用类型返回 null，primitive 类型返回对应零值，避免平台调用新增方法时
     * 因 primitive unboxing 触发 NPE。
     */
    fun defaultValue(returnType: Class<*>): Any? {
        return when (returnType) {
            java.lang.Boolean.TYPE -> false
            java.lang.Byte.TYPE -> 0.toByte()
            java.lang.Short.TYPE -> 0.toShort()
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            java.lang.Character.TYPE -> 0.toChar()
            else -> null
        }
    }
}
