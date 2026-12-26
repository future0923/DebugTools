package io.github.future0923.debug.tools.idea.model

/**
 * @author future0923
 */
data class VirtualMachineDescriptorDTO(

    /**
     * JVM 进程 ID，对应 JDK Attach API `VirtualMachineDescriptor.id()`。
     */
    var pid: String,

    /**
     * 列表展示名称，可能来自 Attach API 原始 displayName 或 shorten command line 解析结果。
     */
    var displayName: String,

    /**
     * 实际 attach 使用的应用名，允许列表展示追加诊断信息而不影响连接标识。
     */
    var attachName: String = displayName,

    /**
     * IDEA 运行配置名称，仅在和应用名不一致时作为辅助标签展示。
     */
    var configurationName: String? = null,

    /**
     * IDEA 运行配置关联模块，用于区分 DDD 等同名启动类场景。
     */
    var moduleName: String? = null,

    /**
     * IDEA 项目名称，用于多个项目同时运行时辅助区分。
     */
    var projectName: String? = null,
)
