package io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate

/**
 * `generate_method_args_template` 的 MCP 入参。
 */
internal data class GenerateMethodArgsTemplateMcpRequest(
    val className: String,
    val methodName: String,
    val parameterTypes: List<String> = emptyList(),
    val genParamType: String? = null,
)
