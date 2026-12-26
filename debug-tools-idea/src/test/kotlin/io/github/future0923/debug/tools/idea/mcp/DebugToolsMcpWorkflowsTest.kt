package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpDescriptorFactory
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpWorkflows
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpWorkflows.Workflow
import org.junit.Assert.*
import org.junit.Test

/** 分类可变化，调用身份和同一工作流的工具边界必须保持稳定。 */
class DebugToolsMcpWorkflowsTest {
    @Test fun `all tools have exactly one explicit workflow and unknown tools fail`() {
        assertEquals(56, DebugToolsMcpWorkflows.byTool.size)
        assertEquals(9, DebugToolsMcpWorkflows.byTool.values.toSet().size)
        assertThrows(IllegalArgumentException::class.java) { DebugToolsMcpWorkflows.forTool("unclassified_future_tool") }
    }

    @Test fun `invocation results streams trace and recovery stay with invocation`() {
        for (tool in listOf("invoke_java_method", "run_and_invoke", "get_invocation_result", "inspect_run_result",
            "read_invocation_stream", "cancel_invocation_stream", "capture_result_snapshot", "compare_result_snapshots",
            "release_result_snapshot", "release_run_results", "get_method_trace", "diagnose_invocation")) {
            assertEquals(tool, Workflow.METHOD_INVOCATION, DebugToolsMcpWorkflows.forTool(tool))
        }
        assertEquals(Workflow.LOGS_AND_SQL, DebugToolsMcpWorkflows.forTool("aggregate_sql_statements"))
        assertEquals(Workflow.KUBERNETES, DebugToolsMcpWorkflows.forTool("discover_kubernetes_targets"))
        assertEquals(Workflow.HTTP, DebugToolsMcpWorkflows.forTool("execute_http_request"))
        assertEquals(Workflow.SCRIPTS_AND_DEPLOYMENT, DebugToolsMcpWorkflows.forTool("deploy_resources"))
    }

    @Test fun `regrouped descriptors keep legacy tool identity on both category APIs`() {
        for (tool in listOf("aggregate_sql_statements", "discover_kubernetes_targets", "run_and_invoke")) {
            val workflow = DebugToolsMcpWorkflows.forTool(tool)
            val expectedOwner = if (tool == "run_and_invoke") "DebugToolsHotswapToolset" else "DebugToolsMethodInvocationToolset"
            val identity = "io.github.future0923.debug.tools.idea.mcp.$expectedOwner.$tool"
            val schema = DebugToolsMcpDescriptorFactoryTest.TestSchema()
            val modern = DebugToolsMcpDescriptorFactory.createDescriptorForClasses(
                DebugToolsMcpDescriptorFactoryTest.ModernDescriptor::class.java,
                DebugToolsMcpDescriptorFactoryTest.ModernCategory::class.java, schema, tool, "description",
                workflow.shortName, workflow.fullyQualifiedName, DebugToolsMcpWorkflows.stableToolFqn(tool),
            ) as DebugToolsMcpDescriptorFactoryTest.ModernDescriptor
            assertEquals(workflow.fullyQualifiedName, modern.category.fullyQualifiedName)
            assertEquals(identity, modern.fullyQualifiedName)
            val category = DebugToolsMcpDescriptorFactory.createDescriptorForClasses(
                DebugToolsMcpDescriptorFactoryTest.CategoryDescriptor::class.java,
                DebugToolsMcpDescriptorFactoryTest.Category::class.java, schema, tool, "description",
                workflow.shortName, workflow.fullyQualifiedName, DebugToolsMcpWorkflows.stableToolFqn(tool),
            ) as DebugToolsMcpDescriptorFactoryTest.CategoryDescriptor
            assertEquals(workflow.fullyQualifiedName, category.category.fullyQualifiedName)
            assertEquals(identity, category.fullyQualifiedName)
        }
    }
}
