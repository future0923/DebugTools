package io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate

/**
 * `generate_method_args_template` 返回给 MCP client 的结构化结果。
 */
internal data class GenerateMethodArgsTemplateMcpResult(
    val success: Boolean,
    val className: String?,
    val methodName: String?,
    val parameterNames: List<String>,
    val parameterTypes: List<String>,
    val argsJson: String,
    val genParamType: String?,
    val errorMessage: String?,
) {
    companion object {
        fun failure(request: GenerateMethodArgsTemplateMcpRequest, errorMessage: String): GenerateMethodArgsTemplateMcpResult =
            GenerateMethodArgsTemplateMcpResult(
                success = false,
                className = request.className,
                methodName = request.methodName,
                parameterNames = emptyList(),
                parameterTypes = request.parameterTypes,
                argsJson = "{}",
                genParamType = request.genParamType,
                errorMessage = errorMessage,
            )
    }
}
