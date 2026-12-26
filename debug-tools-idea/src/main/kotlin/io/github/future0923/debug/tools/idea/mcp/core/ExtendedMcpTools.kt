package io.github.future0923.debug.tools.idea.mcp.core

import io.github.future0923.debug.tools.idea.mcp.tools.findclassloaders.FindClassLoadersTool
import io.github.future0923.debug.tools.idea.mcp.tools.getmethodtrace.GetMethodTraceTool
import io.github.future0923.debug.tools.idea.mcp.tools.getspringconfig.GetSpringConfigTool
import io.github.future0923.debug.tools.idea.mcp.tools.inspectrunresult.InspectRunResultTool
import io.github.future0923.debug.tools.idea.mcp.tools.waitforapplicationready.WaitForApplicationReadyTool
import io.github.future0923.debug.tools.idea.mcp.tools.getinvocationresult.GetInvocationResultTool
import io.github.future0923.debug.tools.idea.mcp.tools.stream.ReadInvocationStreamTool
import io.github.future0923.debug.tools.idea.mcp.tools.stream.CancelInvocationStreamTool
import io.github.future0923.debug.tools.idea.mcp.tools.runtimediagnostics.*
import io.github.future0923.debug.tools.idea.mcp.tools.businesslogs.ManageBusinessLogCaptureTool
import io.github.future0923.debug.tools.idea.mcp.tools.sqldiagnostics.*
import io.github.future0923.debug.tools.idea.mcp.tools.kubernetes.*
import io.github.future0923.debug.tools.idea.mcp.tools.methodwatch.ManageMethodWatchTool
import io.github.future0923.debug.tools.idea.mcp.tools.methodwatch.ManageTraceSelectionTool
import io.github.future0923.debug.tools.idea.mcp.tools.runlifecycle.ManageRunInstanceTool
import io.github.future0923.debug.tools.idea.mcp.tools.sqlhistory.ReadSqlHistoryTool
import io.github.future0923.debug.tools.idea.mcp.tools.resultsnapshots.*
import io.github.future0923.debug.tools.idea.mcp.tools.agentoperations.*
import io.github.future0923.debug.tools.idea.mcp.tools.savedinputs.*
import io.github.future0923.debug.tools.idea.mcp.tools.connectionmanagement.*
import io.github.future0923.debug.tools.idea.mcp.tools.httprequests.*
import io.github.future0923.debug.tools.idea.mcp.tools.springdiagnostics.*
import io.github.future0923.debug.tools.idea.mcp.tools.releaserunresults.ReleaseRunResultsTool

/** 工具注册表同时作为契约导出的来源，不保存 Project 或运行态对象。 */
internal object ExtendedMcpTools {
    val definitions: List<DebugToolsMcpToolDefinition> = listOf(
        GetSpringConfigTool, WaitForApplicationReadyTool, FindClassLoadersTool, GetMethodTraceTool, InspectRunResultTool, GetInvocationResultTool,
        ReadInvocationStreamTool, CancelInvocationStreamTool,
        ManageAsyncContextTool, DiagnoseInvocationTool, GetAgentCapabilitiesTool, GetJvmSnapshotTool, GetThreadSnapshotTool, InspectRuntimeClassTool,
        DiscoverKubernetesTargetsTool, ManageKubernetesConnectionTool,
        ManageTraceSelectionTool, ManageMethodWatchTool, ManageRunInstanceTool, ReadSqlHistoryTool, CaptureResultSnapshotTool, CompareResultSnapshotsTool, ReleaseResultSnapshotTool,
        ExecuteGroovyScriptTool, DeployResourcesTool, CompileAndDeployJavaTool, DeployClassFilesTool, GetAgentOperationTool,
        ManageMethodAroundScriptTool, ManageMethodPresetTool,
        ManageDebugToolsConnectionTool, ManageConnectionContextTool,
        BuildControllerHttpRequestTool, ExecuteHttpRequestTool,
        InspectSpringBeansTool, ExplainSpringConfigTool,
        ManageBusinessLogCaptureTool, ManageSqlCaptureTool, AggregateSqlStatementsTool, ReleaseRunResultsTool,
    )
}
