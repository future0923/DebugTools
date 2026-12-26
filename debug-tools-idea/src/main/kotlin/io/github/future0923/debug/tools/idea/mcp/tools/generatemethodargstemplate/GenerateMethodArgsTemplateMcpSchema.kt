package io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

/**
 * `generate_method_args_template` 工具的 MCP schema 定义。
 */
internal object GenerateMethodArgsTemplateMcpSchema {

    /**
     * MCP client 生成方法参数模板时必须提供的字段。
     */
    val requiredProperties: Set<String> = linkedSetOf("className", "methodName")

    /**
     * `generate_method_args_template` 的 MCP input schema。
     */
    val INPUT_SCHEMA_JSON: String = """
        {
          ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
          "className": {
            "type": "string",
            "description": "Fully qualified Java class name that contains the target method."
          },
          "methodName": {
            "type": "string",
            "description": "Target method name."
          },
          "parameterTypes": {
            "type": "array",
            "items": {
              "type": "string"
            },
            "description": "Target method parameter type names in declaration order. Provide fully qualified type names when overloads exist."
          },
          "genParamType": {
            "type": "string",
            "description": "Optional DebugTools parameter template generation mode. Supported values are SIMPLE, CURRENT, and ALL. Omit to use the current DebugTools global default."
          }
        }
    """
}
