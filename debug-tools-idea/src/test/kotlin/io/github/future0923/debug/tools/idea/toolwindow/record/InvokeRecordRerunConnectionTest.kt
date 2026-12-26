package io.github.future0923.debug.tools.idea.toolwindow.record

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.state.ProjectState

/**
 * 校验历史记录重跑时能从旧 PID 连接迁移到当前同名应用连接。
 */
class InvokeRecordRerunConnectionTest : BasePlatformTestCase() {

    override fun setUp() {
        super.setUp()
        ProjectState.getInstance(project).removeAllConnectionInfos().forEach { it.client.stop() }
    }

    override fun tearDown() {
        try {
            ProjectState.getInstance(project).removeAllConnectionInfos().forEach { it.client.stop() }
        } finally {
            super.tearDown()
        }
    }

    fun testResolveRerunConnectionUsesCurrentConnectionWhenOldLocalPidIsGone() {
        val projectState = ProjectState.getInstance(project)
        projectState.connectApplication(
            applicationName = "io.github.demo.DemoApplication",
            pid = "2002",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "local:io.github.demo.DemoApplication:2002",
        )
        val record = InvokeRecordDTO(
            applicationName = "io.github.demo.DemoApplication",
            connectionId = "local:io.github.demo.DemoApplication:1001",
        )

        val selection = resolveRerunConnection(projectState, record)

        assertTrue(selection is RerunConnectionSelection.Direct)
        assertEquals(
            "local:io.github.demo.DemoApplication:2002",
            (selection as RerunConnectionSelection.Direct).connectionId
        )
    }

    fun testResolveRerunConnectionKeepsExistingRecordConnection() {
        val projectState = ProjectState.getInstance(project)
        projectState.connectApplication(
            applicationName = "io.github.demo.DemoApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "local:io.github.demo.DemoApplication:1001",
        )
        val record = InvokeRecordDTO(
            applicationName = "io.github.demo.DemoApplication",
            connectionId = "local:io.github.demo.DemoApplication:1001",
        )

        val selection = resolveRerunConnection(projectState, record)

        assertTrue(selection is RerunConnectionSelection.Direct)
        assertEquals(
            "local:io.github.demo.DemoApplication:1001",
            (selection as RerunConnectionSelection.Direct).connectionId
        )
    }

    fun testResolveRerunConnectionReportsAmbiguousWhenMultipleCurrentApplicationsMatch() {
        val projectState = ProjectState.getInstance(project)
        projectState.connectApplication(
            applicationName = "io.github.demo.DemoApplication",
            pid = "2002",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "local:io.github.demo.DemoApplication:2002",
        )
        projectState.connectApplication(
            applicationName = "io.github.demo.DemoApplication",
            pid = "3003",
            host = "127.0.0.1",
            port = 10003,
            httpPort = 10004,
            connectionId = "local:io.github.demo.DemoApplication:3003",
        )
        val record = InvokeRecordDTO(
            applicationName = "io.github.demo.DemoApplication",
            connectionId = "local:io.github.demo.DemoApplication:1001",
        )

        val selection = resolveRerunConnection(projectState, record)

        assertTrue(selection is RerunConnectionSelection.Ambiguous)
        assertEquals(
            listOf(
                "local:io.github.demo.DemoApplication:2002",
                "local:io.github.demo.DemoApplication:3003",
            ),
            (selection as RerunConnectionSelection.Ambiguous).connections.map { it.connectionId }
        )
    }

    fun testApplyRerunConnectionContextReplacesClassLoaderWhenConnectionChanges() {
        val projectState = ProjectState.getInstance(project)
        projectState.connectApplication(
            applicationName = "io.github.demo.DemoApplication",
            pid = "2002",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "local:io.github.demo.DemoApplication:2002",
        ).defaultClassLoader = classLoader("demo.NewClassLoader", "new-loader")
        val record = InvokeRecordDTO(
            applicationName = "io.github.demo.DemoApplication",
            connectionId = "local:io.github.demo.DemoApplication:1001",
        )
        val runDTO = RunDTO().apply {
            classLoader = classLoader("demo.OldClassLoader", "old-loader")
        }

        applyRerunConnectionContext(projectState, record, runDTO, "local:io.github.demo.DemoApplication:2002")

        assertEquals("new-loader", runDTO.classLoader.identity)
        assertEquals("demo.NewClassLoader", runDTO.classLoader.name)
    }

    fun testApplyRerunConnectionContextClearsClassLoaderWhenNewConnectionHasNoDefault() {
        val projectState = ProjectState.getInstance(project)
        projectState.connectApplication(
            applicationName = "io.github.demo.DemoApplication",
            pid = "2002",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "local:io.github.demo.DemoApplication:2002",
        )
        val record = InvokeRecordDTO(
            applicationName = "io.github.demo.DemoApplication",
            connectionId = "local:io.github.demo.DemoApplication:1001",
        )
        val runDTO = RunDTO().apply {
            classLoader = classLoader("demo.OldClassLoader", "old-loader")
        }

        applyRerunConnectionContext(projectState, record, runDTO, "local:io.github.demo.DemoApplication:2002")

        assertNull(runDTO.classLoader)
    }

    private fun classLoader(name: String, identity: String): AllClassLoaderRes.Item {
        return AllClassLoaderRes.Item().apply {
            this.name = name
            this.identity = identity
        }
    }
}
