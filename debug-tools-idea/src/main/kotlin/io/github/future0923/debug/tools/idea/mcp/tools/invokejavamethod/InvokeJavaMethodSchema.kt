package io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

/**
 * `invoke_java_method` 工具的 MCP schema 定义。
 *
 * 这个文件只维护该方法自己的入参协议；descriptor 的新旧版本反射构造由
 * `core.DebugToolsMcpDescriptorFactory` 统一处理。
 */
internal object InvokeJavaMethodSchema {

    /**
     * MCP client 调用 Java 方法时必须提供的字段。
     */
    val requiredProperties: Set<String> = linkedSetOf("className", "methodName")

    /**
     * `invoke_java_method` 的 MCP input schema。
     *
     * 每个字段的 type/description 写在这里；必填字段在 `requiredProperties` 中维护。
     */
    val INPUT_SCHEMA_JSON: String = """
        {
          ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
          "agentInstanceId": {"type":"string","description":"Optional expected agent instance ID. New agents enforce it before executing; target changes reject the invocation."},
          "connectionId": {
            "type": "string",
            "description": "DebugTools connection id. Omit when the project has exactly one active connection. When multiple active connections exist, connectionId is required to avoid invoking the wrong JVM."
          },
          "className": {
            "type": "string",
            "description": "Fully qualified target class name."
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
          "argsJson": {
            "type": "string",
            "description": "Method arguments as the same argument JSON produced by the DebugTools UI. argsJson must be a JSON object whose values are RunContentDTO objects, for example {\"name\":{\"type\":\"simple\",\"content\":\"codex\"},\"age\":{\"type\":\"simple\",\"content\":18}}. Use parameter names such as name and age when they are available, and keep entries in method declaration order; when reliable parameter names are unavailable, use ordered fallback keys such as arg0 and arg1. Do not wrap this object in targetMethodContent. Supported type values include simple, json_entity, enum, bean, lambda, request, response, file, and class. When parameter names, default values, or RunContentDTO types are unclear, call generate_method_args_template first and use its argsJson result. Omit argsJson or use {} for no-arg methods."
          },
          "headers": {
            "type": "object",
            "additionalProperties": {
              "type": "string"
            },
            "description": "Headers for this invocation. They override connection headers, which override global headers."
          },
          "xxlJobParam": {
            "type": "string",
            "description": "Optional XXL-JOB parameter passed to the target method invocation context."
          },
          "traceMethodDTO": {
            "type": "object",
            "properties": {
              "traceMethod": {
                "type": "boolean",
                "description": "Whether method tracing is enabled."
              },
              "traceMaxDepth": {
                "type": "integer",
                "description": "Maximum method trace depth."
              },
              "traceMyBatis": {
                "type": "boolean",
                "description": "Whether MyBatis method tracing is enabled."
              },
              "traceSQL": {
                "type": "boolean",
                "description": "Whether SQL tracing is enabled."
              },
              "traceSkipStartGetSetCheckBox": {
                "type": "boolean",
                "description": "Whether getter and setter style methods should be skipped."
              },
              "traceBusinessPackageRegexp": {
                "type": "string",
                "description": "Package prefix or regexp for business methods that should be traced."
              },
              "traceIgnorePackageRegexp": {
                "type": "string",
                "description": "Package prefix or regexp for methods that should be ignored by tracing."
              }
            },
            "description": "Optional TraceMethodDTO configuration passed through to DebugTools."
          },
          "methodAroundContent": {
            "type": "string",
            "description": "Optional Method Around Java source content executed around the target method."
          },
          "methodAroundName": {
            "type": "string",
            "description": "Optional saved Method Around script name without the .java suffix. Use list_method_around_scripts to discover names; methodAroundContent takes precedence when both are provided."
          },
          "methodAroundContentIdentity": {
            "type": "string",
            "description": "Optional identity for Method Around content. If omitted, DebugTools uses the md5 of methodAroundContent."
          },
          "classLoaderIdentity": {
            "type": "string",
            "description": "Optional target classLoader identity. Defaults to the selected classLoader on the connection; omit unless the user selected or requested a specific classLoader."
          },
          "timeoutMillis": {
            "type": "integer",
            "description": "Timeout in milliseconds while waiting for the target JVM response."
          },
          "resultView": {
            "type": "string",
            "enum": ["TO_STRING", "JSON", "DEBUG", "NONE"],
            "description": "Optional result representation. Defaults to TO_STRING; JSON and DEBUG fetch the existing offsetPath HTTP views."
          }
        }
    """
}
