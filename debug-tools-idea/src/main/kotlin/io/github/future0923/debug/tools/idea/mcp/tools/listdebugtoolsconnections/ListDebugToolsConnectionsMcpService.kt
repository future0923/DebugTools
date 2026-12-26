package io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsconnections

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.state.ProjectState

/**
 * 从 ProjectState 读取当前项目内所有 DebugTools 连接的只读快照。
 */
internal object ListDebugToolsConnectionsMcpService {

    fun list(project: Project): ListDebugToolsConnectionsMcpResult {
        val connections = ProjectState.getInstance(project).getConnectionInfos()
            .map { info ->
                DebugToolsConnectionInfo(
                    connectionId = info.connectionId,
                    applicationName = info.applicationName,
                    pid = info.pid,
                    source = info.source.name,
                    host = info.host,
                    port = info.port,
                    httpPort = info.httpPort,
                    remark = info.remark,
                    state = info.client.state.name,
                    active = info.client.isActive,
                    defaultClassLoader = info.defaultClassLoader?.let { classLoader ->
                        ClassLoaderInfo(
                            name = classLoader.name,
                            identity = classLoader.identity,
                        )
                    },
                    headers = info.headerMap.toMap(),
                    printSqlType = info.printSqlType?.name,
                )
            }
        return ListDebugToolsConnectionsMcpResult(
            count = connections.size,
            connections = connections,
        )
    }
}
