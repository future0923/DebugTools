package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpDescriptorFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验 MCP Server 各版本 descriptor 构造器的反射兼容行为。
 */
class DebugToolsMcpDescriptorFactoryTest {

    /** 校验新增展示字段不会挤占原有参数位置，也不会改变工具的稳定 FQN。 */
    @Test
    fun `creates 2026_3 descriptor with display metadata defaults and stable identity`() {
        val schema = TestSchema()
        val toolsetFqn = "io.github.future0923.debug.tools.idea.mcp.DebugToolsConnectionsToolset"
        val toolFqn = "io.github.future0923.debug.tools.idea.mcp.DebugToolsMethodInvocationToolset.list_debug_tools_connections"
        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptorForClasses(
            descriptorClass = DisplayMetadataDescriptor::class.java,
            categoryClass = DisplayMetadataCategory::class.java,
            schema = schema,
            toolName = "list_debug_tools_connections",
            description = "List DebugTools connections",
            toolsetName = "DebugToolsConnectionsToolset",
            toolsetFqn = toolsetFqn,
            toolFqn = toolFqn,
        ) as DisplayMetadataDescriptor

        assertEquals("list_debug_tools_connections", descriptor.name)
        assertNull(descriptor.title)
        assertEquals("List DebugTools connections", descriptor.description)
        assertNull(descriptor.displayDescription)
        assertEquals(toolFqn, descriptor.fullyQualifiedName)
        assertEquals(schema, descriptor.inputSchema)
        assertNull(descriptor.outputSchema)
        assertNull(descriptor.annotations)
        assertEquals("DebugToolsConnectionsToolset", descriptor.category.shortName)
        assertEquals(toolsetFqn, descriptor.category.fullyQualifiedName)
        assertFalse(descriptor.category.experimental)
        assertFalse(descriptor.category.alwaysIncluded)
        assertNull(descriptor.category.displayName)
        assertNull(descriptor.category.displayDescription)
    }

    @Test
    fun `creates 2026_2 descriptor with new optional metadata defaults`() {
        val schema = TestSchema()

        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptorForClasses(
            descriptorClass = ModernDescriptor::class.java,
            categoryClass = ModernCategory::class.java,
            schema = schema,
            toolName = "invoke_java_method",
            description = "Invoke a Java method",
            toolsetName = "DebugToolsMethodInvocationToolset",
            toolsetFqn = "io.github.future0923.debug.tools.idea.mcp.DebugToolsMethodInvocationToolset",
        ) as ModernDescriptor

        assertEquals("invoke_java_method", descriptor.name)
        assertNull(descriptor.title)
        assertEquals("Invoke a Java method", descriptor.description)
        assertEquals(
            "io.github.future0923.debug.tools.idea.mcp.DebugToolsMethodInvocationToolset.invoke_java_method",
            descriptor.fullyQualifiedName,
        )
        assertEquals(schema, descriptor.inputSchema)
        assertNull(descriptor.outputSchema)
        assertNull(descriptor.annotations)
        assertEquals("DebugToolsMethodInvocationToolset", descriptor.category.shortName)
        assertFalse(descriptor.category.experimental)
        assertFalse(descriptor.category.alwaysIncluded)
    }

    @Test
    fun `keeps creating 2026_1 category descriptor`() {
        val schema = TestSchema()

        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptorForClasses(
            descriptorClass = CategoryDescriptor::class.java,
            categoryClass = Category::class.java,
            schema = schema,
            toolName = "invoke_java_method",
            description = "Invoke a Java method",
            toolsetName = "DebugToolsMethodInvocationToolset",
            toolsetFqn = "io.github.future0923.debug.tools.idea.mcp.DebugToolsMethodInvocationToolset",
        ) as CategoryDescriptor

        assertEquals("invoke_java_method", descriptor.name)
        assertEquals("Invoke a Java method", descriptor.description)
        assertEquals("DebugToolsMethodInvocationToolset", descriptor.category.shortName)
        assertEquals(schema, descriptor.inputSchema)
        assertNull(descriptor.outputSchema)
    }

    @Test
    fun `keeps creating legacy descriptor without category api`() {
        val schema = TestSchema()

        val descriptor = DebugToolsMcpDescriptorFactory.createDescriptorForClasses(
            descriptorClass = LegacyDescriptor::class.java,
            categoryClass = null,
            schema = schema,
            toolName = "invoke_java_method",
            description = "Invoke a Java method",
            toolsetName = "DebugToolsMethodInvocationToolset",
            toolsetFqn = "io.github.future0923.debug.tools.idea.mcp.DebugToolsMethodInvocationToolset",
        ) as LegacyDescriptor

        assertEquals("invoke_java_method", descriptor.name)
        assertEquals("Invoke a Java method", descriptor.description)
        assertEquals(schema, descriptor.inputSchema)
        assertNull(descriptor.outputSchema)
    }

    @Test
    fun `reports available constructors when mcp api is unsupported`() {
        val error = try {
            DebugToolsMcpDescriptorFactory.createDescriptorForClasses(
                descriptorClass = UnsupportedDescriptor::class.java,
                categoryClass = UnsupportedCategory::class.java,
                schema = TestSchema(),
                toolName = "invoke_java_method",
                description = "Invoke a Java method",
                toolsetName = "DebugToolsMethodInvocationToolset",
                toolsetFqn = "io.github.future0923.debug.tools.idea.mcp.DebugToolsMethodInvocationToolset",
            )
            throw AssertionError("Expected unsupported MCP descriptor API to fail")
        } catch (error: NoSuchMethodException) {
            error
        }

        assertTrue(error.message.orEmpty().contains("Available category constructors"))
        assertTrue(error.message.orEmpty().contains("Available descriptor constructors"))
    }

    class TestSchema

    class TestAnnotations

    /** 模拟 2026.3 分类 API，包括 Kotlin 生成的默认参数构造器。 */
    class DisplayMetadataCategory(
        val shortName: String,
        val fullyQualifiedName: String,
        val experimental: Boolean = false,
        val alwaysIncluded: Boolean = false,
        val displayName: String? = null,
        val displayDescription: String? = null,
    )

    /** 模拟 2026.3 描述器，确保反射选择实际构造器而非默认参数桥。 */
    class DisplayMetadataDescriptor(
        val name: String,
        val title: String? = null,
        val description: String,
        val displayDescription: String? = null,
        val category: DisplayMetadataCategory,
        val fullyQualifiedName: String,
        val inputSchema: TestSchema,
        val outputSchema: TestSchema? = null,
        val annotations: TestAnnotations? = null,
    )

    class ModernCategory(
        val shortName: String,
        val fullyQualifiedName: String,
        val experimental: Boolean,
        val alwaysIncluded: Boolean,
    )

    class ModernDescriptor(
        val name: String,
        val title: String?,
        val description: String,
        val category: ModernCategory,
        val fullyQualifiedName: String,
        val inputSchema: TestSchema,
        val outputSchema: TestSchema?,
        val annotations: TestAnnotations?,
    )

    class Category(
        val shortName: String,
        val fullyQualifiedName: String,
    )

    class CategoryDescriptor(
        val name: String,
        val description: String,
        val category: Category,
        val fullyQualifiedName: String,
        val inputSchema: TestSchema,
        val outputSchema: TestSchema?,
    )

    class LegacyDescriptor(
        val name: String,
        val description: String,
        val inputSchema: TestSchema,
        val outputSchema: TestSchema?,
    )

    class UnsupportedCategory(val shortName: String)

    class UnsupportedDescriptor(val name: String)
}
