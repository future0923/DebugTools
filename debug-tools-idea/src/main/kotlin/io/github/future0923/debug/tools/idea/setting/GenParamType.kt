package io.github.future0923.debug.tools.idea.setting

/**
 * 生成方法参数 JSON 的展开策略。
 */
enum class GenParamType(
    val bundleKey: String,
) {
    SIMPLE("gen.param.type.simple"),
    CURRENT("gen.param.type.current"),
    ALL("gen.param.type.all"),
}
