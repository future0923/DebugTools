package io.github.future0923.debug.tools.idea.mcp.core

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.MCP_TOOL_CALL_RESULT_CLASS
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.MCP_TOOL_CATEGORY_CLASS
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.MCP_TOOL_DESCRIPTOR_CLASS
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpConstants.MCP_TOOL_SCHEMA_CLASS

/**
 * 负责创建 MCP descriptor、schema 和 call result。
 *
 * 这里所有 MCP Server 类型都通过 `classLoader.loadClass(...)` 获取，方法签名只暴露
 * `Any` 和 `ClassLoader`，确保主插件字节码里没有 `com.intellij.mcpserver.*`
 * 直接引用。
 */
internal object DebugToolsMcpDescriptorFactory {

    /**
     * 创建当前 IDE 可接受的 `McpToolDescriptor`。
     *
     * 新版 IDE 需要带 category 和 fully qualified name 的 descriptor，2026.2
     * 又增加了 title、annotations 和 category 标志，2026.3 增加展示元数据。
     * 这里按新到旧匹配构造器，
     * 解决新版 Exposed Tools 不显示和旧版 verifier 兼容之间的冲突。
     */
    fun createDescriptor(
        classLoader: ClassLoader,
        toolName: String,
        description: String,
        inputSchemaJson: String,
        requiredProperties: Set<String>,
    ): Any {
        val workflow = DebugToolsMcpWorkflows.forTool(toolName)
        val schema = createSchema(classLoader, inputSchemaJson, requiredProperties)
        val descriptorClass = classLoader.loadClass(MCP_TOOL_DESCRIPTOR_CLASS)
        val categoryClass = runCatching {
            classLoader.loadClass(MCP_TOOL_CATEGORY_CLASS)
        }.getOrNull()
        return createDescriptorForClasses(
            descriptorClass = descriptorClass,
            categoryClass = categoryClass,
            schema = schema,
            toolName = toolName,
            description = description,
            toolsetName = workflow.shortName,
            toolsetFqn = workflow.fullyQualifiedName,
            toolFqn = DebugToolsMcpWorkflows.stableToolFqn(toolName),
        )
    }

    /**
     * 按当前 MCP Server 暴露的构造器创建 descriptor，便于聚焦测试各代 API。
     */
    internal fun createDescriptorForClasses(
        descriptorClass: Class<*>,
        categoryClass: Class<*>?,
        schema: Any,
        toolName: String,
        description: String,
        toolsetName: String,
        toolsetFqn: String,
        toolFqn: String = "$toolsetFqn.$toolName",
    ): Any {
        if (categoryClass != null) {
            createDisplayMetadataDescriptor(
                descriptorClass, categoryClass, schema, toolName, description, toolsetName, toolsetFqn, toolFqn,
            )?.let { return it }
            createModernDescriptor(
                descriptorClass = descriptorClass,
                categoryClass = categoryClass,
                schema = schema,
                toolName = toolName,
                description = description,
                toolsetName = toolsetName,
                toolsetFqn = toolsetFqn,
                toolFqn = toolFqn,
            )?.let { return it }
            createCategoryDescriptor(
                descriptorClass = descriptorClass,
                categoryClass = categoryClass,
                schema = schema,
                toolName = toolName,
                description = description,
                toolsetName = toolsetName,
                toolsetFqn = toolsetFqn,
                toolFqn = toolFqn,
            )?.let { return it }
        }
        createLegacyDescriptor(descriptorClass, schema, toolName, description)?.let { return it }
        throw NoSuchMethodException(
            "Unsupported MCP descriptor API. " +
                "Available category constructors: ${constructorSignatures(categoryClass)}; " +
                "Available descriptor constructors: ${constructorSignatures(descriptorClass)}"
        )
    }

    /**
     * 创建 MCP 文本结果。
     *
     * 成功时调用 `McpToolCallResult.text`，失败时调用 `McpToolCallResult.error`。
     * 方法和 JsonObject 参数都通过反射获取，避免业务代码直接链接 MCP API。
     */
    fun createTextResult(classLoader: ClassLoader, text: String, isError: Boolean): Any {
        val resultClass = classLoader.loadClass(MCP_TOOL_CALL_RESULT_CLASS)
        val companion = resultClass.getField("Companion").get(null)
        val methodName = if (isError) "error" else "text"
        return companion.javaClass
            .getMethod(methodName, String::class.java, loadJsonObjectClass(classLoader))
            .invoke(companion, text, null)
    }

    /**
     * 尝试创建新版 category descriptor。
     *
     * IDEA 2026.1 的 Exposed Tools 按 `McpToolCategory` 和 tool fqn 展示工具。
     * 构造器不匹配时返回 null，让调用方继续尝试旧 descriptor。
     */
    private fun createCategoryDescriptor(
        descriptorClass: Class<*>,
        categoryClass: Class<*>,
        schema: Any,
        toolName: String,
        description: String,
        toolsetName: String,
        toolsetFqn: String,
        toolFqn: String,
    ): Any? {
        return runCatching {
            val category = categoryClass
                .getConstructor(String::class.java, String::class.java)
                .newInstance(toolsetName, toolsetFqn)
            descriptorClass
                .getConstructor(
                    String::class.java,
                    String::class.java,
                    categoryClass,
                    String::class.java,
                    schema.javaClass,
                    schema.javaClass,
                )
                .newInstance(
                    toolName,
                    description,
                    category,
                    toolFqn,
                    schema,
                    null,
                )
        }.getOrNull()
    }

    /**
     * 适配 IDEA 2026.3 的展示元数据，保持平台默认的 null 值和既有工具身份。
     */
    private fun createDisplayMetadataDescriptor(
        descriptorClass: Class<*>,
        categoryClass: Class<*>,
        schema: Any,
        toolName: String,
        description: String,
        toolsetName: String,
        toolsetFqn: String,
        toolFqn: String,
    ): Any? {
        val categoryConstructor = runCatching {
            categoryClass.getConstructor(
                String::class.java,
                String::class.java,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
            )
        }.getOrNull() ?: return null
        val descriptorConstructor = descriptorClass.constructors.firstOrNull { constructor ->
            val types = constructor.parameterTypes
            types.size == 9 &&
                types[0] == String::class.java &&
                types[1] == String::class.java &&
                types[2] == String::class.java &&
                types[3] == String::class.java &&
                types[4] == categoryClass &&
                types[5] == String::class.java &&
                types[6] == schema.javaClass &&
                types[7] == schema.javaClass &&
                !types[8].isPrimitive
        } ?: return null
        val category = categoryConstructor.newInstance(toolsetName, toolsetFqn, false, false, null, null)
        return descriptorConstructor.newInstance(
            toolName,
            null,
            description,
            null,
            category,
            toolFqn,
            schema,
            null,
            null,
        )
    }

    /**
     * 创建 IDEA 2026.2 包含 title、annotations 和 category 标志的 descriptor。
     */
    private fun createModernDescriptor(
        descriptorClass: Class<*>,
        categoryClass: Class<*>,
        schema: Any,
        toolName: String,
        description: String,
        toolsetName: String,
        toolsetFqn: String,
        toolFqn: String,
    ): Any? {
        val categoryConstructor = runCatching {
            categoryClass.getConstructor(
                String::class.java,
                String::class.java,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
            )
        }.getOrNull() ?: return null
        val descriptorConstructor = descriptorClass.constructors.firstOrNull { constructor ->
            val types = constructor.parameterTypes
            types.size == 8 &&
                types[0] == String::class.java &&
                types[1] == String::class.java &&
                types[2] == String::class.java &&
                types[3] == categoryClass &&
                types[4] == String::class.java &&
                types[5] == schema.javaClass &&
                types[6] == schema.javaClass &&
                !types[7].isPrimitive
        } ?: return null
        val category = categoryConstructor.newInstance(toolsetName, toolsetFqn, false, false)
        return descriptorConstructor.newInstance(
            toolName,
            null,
            description,
            category,
            toolFqn,
            schema,
            null,
            null,
        )
    }

    /**
     * 创建旧版 4 参数 descriptor。
     *
     * IDEA 2025.3 及更早 MCP Server 使用 name、description、inputSchema、
     * outputSchema 构造器。这个回退路径保证旧 MCP Server 仍能暴露工具。
     */
    private fun createLegacyDescriptor(
        descriptorClass: Class<*>,
        schema: Any,
        toolName: String,
        description: String,
    ): Any? {
        val constructor = runCatching {
            descriptorClass.getConstructor(
                String::class.java,
                String::class.java,
                schema.javaClass,
                schema.javaClass,
            )
        }.getOrNull() ?: return null
        return constructor.newInstance(
            toolName,
            description,
            schema,
            null,
        )
    }

    /**
     * 输出反射边界看到的构造器签名，避免新版 API 不匹配时被旧版回退异常掩盖。
     */
    private fun constructorSignatures(type: Class<*>?): String {
        if (type == null) {
            return "not available"
        }
        return type.constructors.joinToString(prefix = "[", postfix = "]") { constructor ->
            constructor.parameterTypes.joinToString(prefix = "(", postfix = ")") { parameter ->
                parameter.name
            }
        }
    }

    /**
     * 创建 MCP input schema。
     *
     * schema 使用 MCP Server 插件自己的 kotlinx.serialization JsonObject 类型，
     * 所以 JSON 字符串也必须通过 MCP Server 插件 classloader 里的 Json 解析。
     */
    private fun createSchema(
        classLoader: ClassLoader,
        inputSchemaJson: String,
        requiredProperties: Set<String>,
    ): Any {
        val schemaClass = classLoader.loadClass(MCP_TOOL_SCHEMA_CLASS)
        val propertiesSchema = parseMcpJsonObject(classLoader, inputSchemaJson)
        return schemaClass
            .getConstructor(
                propertiesSchema.javaClass,
                Set::class.java,
                Map::class.java,
                String::class.java,
            )
            .newInstance(propertiesSchema, requiredProperties, emptyMap<String, Any>(), "#/definitions/")
    }

    /**
     * 使用 MCP Server 插件 classloader 解析 JsonObject。
     *
     * 不能直接使用主插件 classpath 上的 JsonObject 类型，否则反射调用 MCP API
     * 时参数类型不匹配。
     */
    private fun parseMcpJsonObject(classLoader: ClassLoader, json: String): Any {
        val jsonDefault = classLoader.loadClass("kotlinx.serialization.json.Json")
            .getField("Default")
            .get(null)
        val parseMethod = jsonDefault.javaClass.methods.first { method ->
            method.name == "parseToJsonElement" &&
                method.parameterTypes.contentEquals(arrayOf(String::class.java))
        }
        return parseMethod.invoke(jsonDefault, json)
    }

    /**
     * 加载 MCP Server 期望的 `kotlinx.serialization.json.JsonObject` 类型。
     *
     * 返回 `Class<*>` 用于反射查找 `McpToolCallResult` companion 方法签名。
     */
    private fun loadJsonObjectClass(classLoader: ClassLoader): Class<*> {
        return classLoader.loadClass("kotlinx.serialization.json.JsonObject")
    }

}
