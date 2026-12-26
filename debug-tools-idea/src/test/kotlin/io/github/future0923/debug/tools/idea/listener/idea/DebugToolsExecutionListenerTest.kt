package io.github.future0923.debug.tools.idea.listener.idea

import com.intellij.execution.ShortenCommandLine
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.client.socket.ClientConnectState
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils
import java.nio.file.Files

class DebugToolsExecutionListenerTest : BasePlatformTestCase() {

    fun testPidReadyFileTakesPriorityOverLegacyFile() {
        val tempDir = Files.createTempDirectory("debug-tools-auto-attach").toFile()
        try {
            val pidReadyFile = tempDir.resolve("auto_attach_1001.txt").apply { writeText("1") }
            val legacyReadyFile = tempDir.resolve("auto_attach.txt").apply { writeText("1") }

            val readyFile = DebugToolsExecutionListener.selectReadyFile(
                pidReadyFile = pidReadyFile,
                legacyReadyFile = legacyReadyFile,
                processStartMillis = 0L,
                allowLegacy = true,
            )

            assertEquals(pidReadyFile, readyFile)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun testStaleLegacyReadyFileIsIgnored() {
        val tempDir = Files.createTempDirectory("debug-tools-auto-attach").toFile()
        try {
            val pidReadyFile = tempDir.resolve("auto_attach_1001.txt").apply { writeText("0") }
            val legacyReadyFile = tempDir.resolve("auto_attach.txt").apply {
                writeText("1")
                setLastModified(1_000L)
            }

            val readyFile = DebugToolsExecutionListener.selectReadyFile(
                pidReadyFile = pidReadyFile,
                legacyReadyFile = legacyReadyFile,
                processStartMillis = 2_000L,
                allowLegacy = true,
            )

            assertNull(readyFile)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun testStalePidReadyFileIsIgnoredWhenPidIsReused() {
        val tempDir = Files.createTempDirectory("debug-tools-auto-attach").toFile()
        try {
            val pidReadyFile = tempDir.resolve("auto_attach_1001.txt").apply {
                writeText("1")
                setLastModified(1_000L)
            }
            val legacyReadyFile = tempDir.resolve("auto_attach.txt").apply { writeText("0") }

            val readyFile = DebugToolsExecutionListener.selectReadyFile(
                pidReadyFile = pidReadyFile,
                legacyReadyFile = legacyReadyFile,
                processStartMillis = 2_000L,
                allowLegacy = false,
            )

            assertNull(readyFile)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun testFreshLegacyReadyFileRequiresCompatibilityFallback() {
        val tempDir = Files.createTempDirectory("debug-tools-auto-attach").toFile()
        try {
            val pidReadyFile = tempDir.resolve("auto_attach_1001.txt").apply { writeText("0") }
            val legacyReadyFile = tempDir.resolve("auto_attach.txt").apply {
                writeText("1")
                setLastModified(2_000L)
            }

            assertNull(
                DebugToolsExecutionListener.selectReadyFile(
                    pidReadyFile,
                    legacyReadyFile,
                    processStartMillis = 1_000L,
                    allowLegacy = false,
                )
            )
            assertEquals(
                legacyReadyFile,
                DebugToolsExecutionListener.selectReadyFile(
                    pidReadyFile,
                    legacyReadyFile,
                    processStartMillis = 1_000L,
                    allowLegacy = true,
                )
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun testSamePidAttachCannotStartConcurrently() {
        val projectState = ProjectState.getInstance(project)

        assertTrue(projectState.tryStartLocalAttach("1001"))
        assertFalse(projectState.tryStartLocalAttach("1001"))

        projectState.finishLocalAttach("1001")
        assertTrue(projectState.tryStartLocalAttach("1001"))
        projectState.finishLocalAttach("1001")
    }

    fun testSpringBootClasspathFileRunProfileCanBeRemembered() {
        val runProfile = SpringBootApplicationRunConfiguration()

        assertTrue(DebugToolsExecutionListener.supportsRunProfile(runProfile))
        assertTrue(DebugToolsExecutionListener.usesClasspathFile(runProfile))
        assertEquals(
            "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            DebugToolsExecutionListener.mainClassName(runProfile),
        )
    }

    fun testTerminatedLocalProcessStopsClientButKeepsConnectionCard() {
        val projectState = ProjectState.getInstance(project)
        val connectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "1001")
        val info = projectState.connectApplication(
            applicationName = "demo.Application",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22345,
            connectionId = connectionId,
        )

        try {
            val stopped = projectState.stopLocalConnectionByPid("1001")

            assertSame(info, stopped)
            assertSame(info, projectState.getConnectionInfo(connectionId))
            assertEquals(ClientConnectState.STOPPED, info.client.state)
        } finally {
            projectState.closeConnection(connectionId)
        }
    }

    private class SpringBootApplicationRunConfiguration {

        fun getMainClassName(): String {
            return "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis"
        }

        fun getShortenCommandLine(): ShortenCommandLine {
            return ShortenCommandLine.CLASSPATH_FILE
        }
    }
}
