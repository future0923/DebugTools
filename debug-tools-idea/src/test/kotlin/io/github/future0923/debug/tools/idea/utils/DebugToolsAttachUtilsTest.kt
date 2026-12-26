package io.github.future0923.debug.tools.idea.utils

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.base.config.AgentArgs
import io.github.future0923.debug.tools.base.enums.PrintSqlType
import io.github.future0923.debug.tools.base.logging.Logger
import io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.io.IOException

/**
 * 校验本地 attach 复用条件，避免应用重启后旧连接误挡住新进程。
 */
class DebugToolsAttachUtilsTest : BasePlatformTestCase() {

    fun testLocalAttachPassesLogLevelWithoutEnablingStartupFeatures() {
        val settings = DebugToolsGlobalSettingState().apply { logLevel = Logger.Level.DEBUG }
        val args = DebugToolsAttachUtils.localAttachAgentArgs(project, "demo.Application", 12345, 22222, settings)
        val parsed = AgentArgs.parse(args.format())

        assertEquals(Logger.Level.DEBUG, parsed.logLevel)
        assertEquals("demo.Application", parsed.applicationName)
        assertEquals("12345", parsed.tcpPort)
        assertEquals("22222", parsed.httpPort)
        assertNull(parsed.printSql)
        assertNull(parsed.hotswap)
        assertNull(parsed.autoHotswap)
    }

    fun testAttachFileConflictIsRetriedUntilSuccess() {
        var attempts = 0
        val delays = mutableListOf<Long>()

        DebugToolsAttachUtils.runWithAttachConflictRetry(
            maxAttempts = 5,
            retryDelayMillis = 20,
            sleeper = delays::add,
        ) {
            attempts++
            if (attempts < 3) {
                throw IOException("File exists")
            }
        }

        assertEquals(3, attempts)
        assertEquals(listOf(20L, 20L), delays)
    }

    fun testNonConflictIoExceptionIsNotRetried() {
        var attempts = 0

        assertThrows(IOException::class.java) {
            DebugToolsAttachUtils.runWithAttachConflictRetry(
                maxAttempts = 5,
                sleeper = {},
            ) {
                attempts++
                throw IOException("Connection refused")
            }
        }

        assertEquals(1, attempts)
    }

    fun testAttachFileConflictStopsAfterConfiguredAttempts() {
        var attempts = 0

        assertThrows(IOException::class.java) {
            DebugToolsAttachUtils.runWithAttachConflictRetry(
                maxAttempts = 3,
                sleeper = {},
            ) {
                attempts++
                throw IOException("File exists")
            }
        }

        assertEquals(3, attempts)
    }

    fun testActiveLocalConnectionWithSamePidCanBeReused() {
        val info = connectionInfo(pid = "1001", connectionId = "local:demo.Application:1001")

        assertTrue(
            DebugToolsAttachUtils.canReuseLocalConnection(
                info = info,
                pid = "1001",
                applicationName = "demo.Application",
                active = true,
            )
        )
    }

    fun testActiveLocalConnectionWithDifferentPidCannotBeReused() {
        val info = connectionInfo(pid = "1001", connectionId = "local:demo.Application:1001")

        assertFalse(
            DebugToolsAttachUtils.canReuseLocalConnection(
                info = info,
                pid = "2002",
                applicationName = "demo.Application",
                active = true,
            )
        )
    }

    fun testLocalAttachConnectionIdSeparatesSameApplicationDifferentPid() {
        assertEquals(
            "local:demo.Application:1001",
            DebugToolsAttachUtils.localConnectionId("demo.Application", "1001"),
        )
        assertEquals(
            "local:demo.Application:2002",
            DebugToolsAttachUtils.localConnectionId("demo.Application", "2002"),
        )
        assertTrue(
            DebugToolsAttachUtils.localConnectionId("demo.Application", "1001") !=
                    DebugToolsAttachUtils.localConnectionId("demo.Application", "2002"),
        )
    }

    fun testProjectStateKeepsSameApplicationWhenLocalConnectionIdsUseDifferentPid() {
        val projectState = ProjectState.getInstance(project)
        val firstConnectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "1001")
        val secondConnectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "2002")

        try {
            projectState.connectApplication(
                applicationName = "demo.Application",
                pid = "1001",
                host = "127.0.0.1",
                port = 12345,
                httpPort = 22345,
                connectionId = firstConnectionId,
            )
            projectState.connectApplication(
                applicationName = "demo.Application",
                pid = "2002",
                host = "127.0.0.1",
                port = 12355,
                httpPort = 22355,
                connectionId = secondConnectionId,
            )

            assertNotNull(projectState.getConnectionInfo(firstConnectionId))
            assertNotNull(projectState.getConnectionInfo(secondConnectionId))
        } finally {
            projectState.closeConnection(firstConnectionId)
            projectState.closeConnection(secondConnectionId)
        }
    }

    fun testStaleLocalConnectionIsReplacedWhenSameApplicationStartsWithNewPid() {
        val oldConnectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "1001")
        val newConnectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "2002")
        val staleInfo = connectionInfo(pid = "1001", connectionId = oldConnectionId)

        val staleConnectionIds = DebugToolsAttachUtils.staleLocalConnectionIdsForReplacement(
            infos = listOf(staleInfo),
            applicationName = "demo.Application",
            pid = "2002",
            isAlive = { candidatePid -> candidatePid == "2002" },
        )

        assertEquals(listOf(oldConnectionId), staleConnectionIds)
        assertFalse(staleConnectionIds.contains(newConnectionId))
    }

    fun testStaleLocalConnectionIsReplacedWhenNewAttachUsesFullMainClassName() {
        val oldConnectionId = DebugToolsAttachUtils.localConnectionId("KingdeeApplication", "1001")
        val staleInfo = connectionInfo(
            pid = "1001",
            connectionId = oldConnectionId,
            applicationName = "KingdeeApplication",
        )

        val staleConnectionIds = DebugToolsAttachUtils.staleLocalConnectionIdsForReplacement(
            infos = listOf(staleInfo),
            applicationName = "com.estate.biz.kingdee.KingdeeApplication",
            pid = "2002",
            isAlive = { candidatePid -> candidatePid == "2002" },
        )

        assertEquals(listOf(oldConnectionId), staleConnectionIds)
    }

    fun testStaleLocalConnectionIsNotReplacedWhenShortNameMatchesMultipleStoppedConnections() {
        val firstInfo = connectionInfo(
            pid = "1001",
            connectionId = DebugToolsAttachUtils.localConnectionId("KingdeeApplication", "1001"),
            applicationName = "KingdeeApplication",
        )
        val secondInfo = connectionInfo(
            pid = "1002",
            connectionId = DebugToolsAttachUtils.localConnectionId("KingdeeApplication", "1002"),
            applicationName = "KingdeeApplication",
        )

        val staleConnectionIds = DebugToolsAttachUtils.staleLocalConnectionIdsForReplacement(
            infos = listOf(firstInfo, secondInfo),
            applicationName = "com.estate.biz.kingdee.KingdeeApplication",
            pid = "2002",
            isAlive = { candidatePid -> candidatePid == "2002" },
        )
        val replacementConnectionId = DebugToolsAttachUtils.localConnectionIdForAttach(
            infos = listOf(firstInfo, secondInfo),
            applicationName = "com.estate.biz.kingdee.KingdeeApplication",
            pid = "2002",
            isAlive = { candidatePid -> candidatePid == "2002" },
        )

        assertTrue(staleConnectionIds.isEmpty())
        assertEquals(
            DebugToolsAttachUtils.localConnectionId("com.estate.biz.kingdee.KingdeeApplication", "2002"),
            replacementConnectionId,
        )
    }

    fun testRunningSameApplicationConnectionIsKeptWhenNewPidAttaches() {
        val oldConnectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "1001")
        val staleInfo = connectionInfo(pid = "1001", connectionId = oldConnectionId)

        val staleConnectionIds = DebugToolsAttachUtils.staleLocalConnectionIdsForReplacement(
            infos = listOf(staleInfo),
            applicationName = "demo.Application",
            pid = "2002",
            isAlive = { true },
        )

        assertTrue(staleConnectionIds.isEmpty())
    }

    fun testLocalAttachAdoptsStaleConnectionAndKeepsUserSettings() {
        val projectState = ProjectState.getInstance(project)
        val oldConnectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "1001")
        val newConnectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "2002")
        val oldInfo = projectState.connectApplication(
            applicationName = "demo.Application",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22345,
            connectionId = oldConnectionId,
            remark = "local remark",
        )
        oldInfo.headerMap["X-Debug"] = "keep"
        oldInfo.printSqlType = PrintSqlType.PRETTY
        projectState.bindGroovyConsoleConnection("/scratch/demo.groovy", oldConnectionId)
        DebugToolsGlobalSettingState.getInstance().setDefaultMethodAroundName(oldConnectionId, "around")

        try {
            val replacementConnectionId = DebugToolsAttachUtils.localConnectionIdForAttach(
                infos = projectState.getConnectionInfos(),
                applicationName = "demo.Application",
                pid = "2002",
                isAlive = { candidatePid -> candidatePid == "2002" },
            )
            projectState.connectApplication(
                applicationName = "demo.Application",
                pid = "2002",
                host = "127.0.0.1",
                port = 12355,
                httpPort = 22355,
                connectionId = replacementConnectionId,
            )

            assertNull(projectState.getConnectionInfo(oldConnectionId))
            val newInfo = projectState.getConnectionInfo(newConnectionId)
            assertNotNull(newInfo)
            assertEquals("2002", newInfo!!.pid)
            assertEquals(12355, newInfo.port)
            assertEquals(22355, newInfo.httpPort)
            assertEquals("local remark", newInfo.remark)
            assertEquals("keep", newInfo.headerMap["X-Debug"])
            assertEquals(PrintSqlType.PRETTY, newInfo.printSqlType)
            assertNull(newInfo.defaultClassLoader)
            assertEquals(newConnectionId, projectState.getGroovyConsoleConnectionId("/scratch/demo.groovy"))
            assertEquals("around", DebugToolsGlobalSettingState.getInstance().getDefaultMethodAroundName(newConnectionId))
            assertNull(DebugToolsGlobalSettingState.getInstance().getDefaultMethodAroundName(oldConnectionId))
        } finally {
            DebugToolsGlobalSettingState.getInstance().setDefaultMethodAroundName(oldConnectionId, null)
            DebugToolsGlobalSettingState.getInstance().setDefaultMethodAroundName(newConnectionId, null)
            projectState.closeConnection(oldConnectionId)
            projectState.closeConnection(newConnectionId)
        }
    }

    fun testLocalAttachAdoptsStaleShortNameConnectionAndKeepsUserSettings() {
        val projectState = ProjectState.getInstance(project)
        val oldConnectionId = DebugToolsAttachUtils.localConnectionId("KingdeeApplication", "1001")
        val newConnectionId = DebugToolsAttachUtils.localConnectionId(
            "com.estate.biz.kingdee.KingdeeApplication",
            "2002",
        )
        val oldInfo = projectState.connectApplication(
            applicationName = "KingdeeApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22345,
            connectionId = oldConnectionId,
            remark = "local remark",
        )
        oldInfo.headerMap["X-Debug"] = "keep"
        oldInfo.printSqlType = PrintSqlType.PRETTY
        projectState.bindGroovyConsoleConnection("/scratch/kingdee.groovy", oldConnectionId)
        DebugToolsGlobalSettingState.getInstance().setDefaultMethodAroundName(oldConnectionId, "around")

        try {
            val replacementConnectionId = DebugToolsAttachUtils.localConnectionIdForAttach(
                infos = projectState.getConnectionInfos(),
                applicationName = "com.estate.biz.kingdee.KingdeeApplication",
                pid = "2002",
                isAlive = { candidatePid -> candidatePid == "2002" },
            )
            projectState.connectApplication(
                applicationName = "com.estate.biz.kingdee.KingdeeApplication",
                pid = "2002",
                host = "127.0.0.1",
                port = 12355,
                httpPort = 22355,
                connectionId = replacementConnectionId,
            )

            assertNull(projectState.getConnectionInfo(oldConnectionId))
            val newInfo = projectState.getConnectionInfo(newConnectionId)
            assertNotNull(newInfo)
            assertEquals("com.estate.biz.kingdee.KingdeeApplication", newInfo!!.applicationName)
            assertEquals("2002", newInfo.pid)
            assertEquals("local remark", newInfo.remark)
            assertEquals("keep", newInfo.headerMap["X-Debug"])
            assertEquals(PrintSqlType.PRETTY, newInfo.printSqlType)
            assertEquals(newConnectionId, projectState.getGroovyConsoleConnectionId("/scratch/kingdee.groovy"))
            assertEquals("around", DebugToolsGlobalSettingState.getInstance().getDefaultMethodAroundName(newConnectionId))
            assertNull(DebugToolsGlobalSettingState.getInstance().getDefaultMethodAroundName(oldConnectionId))
        } finally {
            DebugToolsGlobalSettingState.getInstance().setDefaultMethodAroundName(oldConnectionId, null)
            DebugToolsGlobalSettingState.getInstance().setDefaultMethodAroundName(newConnectionId, null)
            projectState.closeConnection(oldConnectionId)
            projectState.closeConnection(newConnectionId)
        }
    }

    fun testLocalAttachDoesNotAdoptRunningSameApplicationConnection() {
        val oldConnectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "1001")
        val runningInfo = connectionInfo(pid = "1001", connectionId = oldConnectionId)

        val replacementConnectionId = DebugToolsAttachUtils.localConnectionIdForAttach(
            infos = listOf(runningInfo),
            applicationName = "demo.Application",
            pid = "2002",
            isAlive = { true },
        )

        assertEquals(
            DebugToolsAttachUtils.localConnectionId("demo.Application", "2002"),
            replacementConnectionId,
        )
    }

    fun testAdoptedOldPidConnectionIsNotClosedBeforeAttach() {
        val oldInfo = connectionInfo(
            pid = "1001",
            connectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "1001"),
        )

        assertFalse(DebugToolsAttachUtils.shouldCloseExistingLocalConnectionBeforeAttach(oldInfo, "2002"))
    }

    fun testSamePidConnectionIsClosedBeforeAttachRetry() {
        val oldInfo = connectionInfo(
            pid = "1001",
            connectionId = DebugToolsAttachUtils.localConnectionId("demo.Application", "1001"),
        )

        assertTrue(DebugToolsAttachUtils.shouldCloseExistingLocalConnectionBeforeAttach(oldInfo, "1001"))
    }

    fun testJarToolProcessIsExcludedFromAttachList() {
        assertFalse(
            DebugToolsAttachUtils.isAttachableDisplayName(
                "jdk.jartool/sun.tools.jar.Main tf /Applications/IntelliJ IDEA.app/Contents/lib/intellij.code.provenance.ui.jar"
            )
        )
    }

    fun testClasspathWrapperProcessIsAttachableWhenRememberedAsMainClass() {
        assertTrue(
            DebugToolsAttachUtils.isAttachableDisplayName(
                "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis"
            )
        )
    }

    fun testClasspathWrapperDisplayNameUsesMainClassArgument() {
        assertEquals(
            "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            DebugToolsAttachUtils.normalizeDisplayName(
                "com.intellij.rt.execution.CommandLineWrapper " +
                        "/private/var/folders/idea_classpath2014908713 " +
                        "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis " +
                        "--server.port=8111"
            )
        )
    }

    fun testMergeRunContextKeepsIdeaStartedProcessWhenAttachListMissesIt() {
        val descriptors = DebugToolsAttachUtils.mergeRunContextDescriptors(
            attachDescriptors = emptyList(),
            runContexts = mapOf(
                "80292" to ProjectState.RunContext(
                    mainClassName = "com.estate.biz.kingdee.KingdeeApplication",
                    configurationName = "KingdeeApplication",
                    configurationModuleName = "business-kingdee",
                    mainClassModuleName = null,
                    projectName = "platform4",
                )
            ),
            isAlive = { pid -> pid == "80292" },
        )

        assertEquals(1, descriptors.size)
        assertEquals("80292", descriptors.first().pid)
        assertEquals("KingdeeApplication", descriptors.first().attachName)
        assertEquals("com.estate.biz.kingdee.KingdeeApplication", descriptors.first().displayName)
        assertEquals("business-kingdee", descriptors.first().moduleName)
        assertEquals("platform4", descriptors.first().projectName)
    }

    fun testMergeRunContextUsesMainClassModuleWhenConfigurationModuleIsMissing() {
        val descriptors = DebugToolsAttachUtils.mergeRunContextDescriptors(
            attachDescriptors = listOf(
                VirtualMachineDescriptorDTO(
                    pid = "80292",
                    displayName = "com.estate.biz.kingdee.KingdeeApplication",
                    attachName = "com.estate.biz.kingdee.KingdeeApplication",
                )
            ),
            runContexts = mapOf(
                "80292" to ProjectState.RunContext(
                    mainClassName = "com.estate.biz.kingdee.KingdeeApplication",
                    configurationName = "KingdeeApplication",
                    configurationModuleName = null,
                    mainClassModuleName = "business-kingdee",
                    projectName = "platform4",
                )
            ),
            isAlive = { true },
        )

        assertEquals("business-kingdee", descriptors.first().moduleName)
        assertEquals("platform4", descriptors.first().projectName)
    }

    fun testMergeRunContextDoesNotCopyStaleModuleWhenPidIsReusedByAnotherMainClass() {
        val descriptors = DebugToolsAttachUtils.mergeRunContextDescriptors(
            attachDescriptors = listOf(
                VirtualMachineDescriptorDTO(
                    pid = "80292",
                    displayName = "com.estate.biz.kingdee.KingdeeApplication",
                    attachName = "com.estate.biz.kingdee.KingdeeApplication",
                )
            ),
            runContexts = mapOf(
                "80292" to ProjectState.RunContext(
                    mainClassName = "com.example.OldApplication",
                    configurationName = "OldApplication",
                    configurationModuleName = "old-module",
                    mainClassModuleName = "old-module",
                    projectName = "old-project",
                )
            ),
            isAlive = { true },
        )

        assertEquals("80292", descriptors.first().pid)
        assertEquals("com.estate.biz.kingdee.KingdeeApplication", descriptors.first().displayName)
        assertNull(descriptors.first().moduleName)
        assertNull(descriptors.first().projectName)
    }

    fun testDescriptorsMissingModulePrepareMainClassModuleLookups() {
        val lookups = DebugToolsAttachUtils.descriptorsMissingMainClassModule(
            listOf(
                VirtualMachineDescriptorDTO(
                    pid = "91383",
                    displayName = "com.estate.biz.kingdee.KingdeeApplication",
                    attachName = "com.estate.biz.kingdee.KingdeeApplication",
                ),
                VirtualMachineDescriptorDTO(
                    pid = "90839",
                    displayName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
                    attachName = "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
                    moduleName = "debug-tools-test-spring-boot-mybatis",
                ),
                VirtualMachineDescriptorDTO(
                    pid = "1001",
                    displayName = "org.codehaus.plexus.classworlds.launcher.Launcher",
                    attachName = "org.codehaus.plexus.classworlds.launcher.Launcher",
                )
            )
        )

        assertEquals(listOf("91383" to "com.estate.biz.kingdee.KingdeeApplication"), lookups)
    }

    fun testReconnectTargetKeepsOldPidWhenItIsStillRunning() {
        val result = DebugToolsAttachUtils.resolveLocalReconnectTarget(
            oldPid = "1001",
            applicationName = "demo.Application",
            descriptors = listOf(
                descriptor("1001", "demo.Application"),
                descriptor("2002", "demo.OtherApplication"),
            )
        )

        assertEquals(
            DebugToolsAttachUtils.LocalReconnectTarget.Resolved(
                pid = "1001",
                applicationName = "demo.Application",
            ),
            result
        )
    }

    fun testReconnectTargetUsesNewPidWhenApplicationNameMatchesUniquely() {
        val result = DebugToolsAttachUtils.resolveLocalReconnectTarget(
            oldPid = "1001",
            applicationName = "demo.Application",
            descriptors = listOf(
                descriptor("2002", "demo.Application"),
                descriptor("3003", "demo.OtherApplication"),
            )
        )

        assertEquals(
            DebugToolsAttachUtils.LocalReconnectTarget.Resolved(
                pid = "2002",
                applicationName = "demo.Application",
            ),
            result
        )
    }

    fun testReconnectTargetUsesFullMainClassWhenShortApplicationNameMatchesUniquely() {
        val result = DebugToolsAttachUtils.resolveLocalReconnectTarget(
            oldPid = "1001",
            applicationName = "KingdeeApplication",
            descriptors = listOf(
                VirtualMachineDescriptorDTO(
                    pid = "2002",
                    displayName = "com.estate.biz.kingdee.KingdeeApplication",
                    attachName = "com.estate.biz.kingdee.KingdeeApplication",
                    configurationName = "KingdeeApplication",
                ),
                descriptor("3003", "demo.OtherApplication"),
            )
        )

        assertEquals(
            DebugToolsAttachUtils.LocalReconnectTarget.Resolved(
                pid = "2002",
                applicationName = "com.estate.biz.kingdee.KingdeeApplication",
            ),
            result
        )
    }

    fun testReconnectTargetReportsAmbiguousWhenShortApplicationNameMatchesMultipleFullNames() {
        val result = DebugToolsAttachUtils.resolveLocalReconnectTarget(
            oldPid = "1001",
            applicationName = "KingdeeApplication",
            descriptors = listOf(
                VirtualMachineDescriptorDTO(
                    pid = "2002",
                    displayName = "com.estate.biz.kingdee.KingdeeApplication",
                    attachName = "com.estate.biz.kingdee.KingdeeApplication",
                ),
                VirtualMachineDescriptorDTO(
                    pid = "3003",
                    displayName = "com.other.biz.kingdee.KingdeeApplication",
                    attachName = "com.other.biz.kingdee.KingdeeApplication",
                ),
            )
        )

        assertSame(DebugToolsAttachUtils.LocalReconnectTarget.Ambiguous, result)
    }

    fun testReconnectTargetReportsNotFoundWhenApplicationIsMissing() {
        val result = DebugToolsAttachUtils.resolveLocalReconnectTarget(
            oldPid = "1001",
            applicationName = "demo.Application",
            descriptors = listOf(
                descriptor("2002", "demo.OtherApplication"),
            )
        )

        assertSame(DebugToolsAttachUtils.LocalReconnectTarget.NotFound, result)
    }

    fun testReconnectTargetReportsAmbiguousWhenMultipleApplicationsMatch() {
        val result = DebugToolsAttachUtils.resolveLocalReconnectTarget(
            oldPid = "1001",
            applicationName = "demo.Application",
            descriptors = listOf(
                descriptor("2002", "demo.Application"),
                descriptor("3003", "demo.Application"),
            )
        )

        assertSame(DebugToolsAttachUtils.LocalReconnectTarget.Ambiguous, result)
    }

    private fun connectionInfo(
        pid: String,
        connectionId: String = "demo.Application",
        applicationName: String = "demo.Application",
    ): ProjectState.ConnectionInfo {
        return ProjectState.getInstance(project).createConnectionInfo(
            applicationName = applicationName,
            pid = pid,
            host = "127.0.0.1",
            port = 12345,
            httpPort = 22345,
            connectionId = connectionId,
        )
    }

    private fun descriptor(pid: String, displayName: String): VirtualMachineDescriptorDTO {
        return VirtualMachineDescriptorDTO(pid, displayName)
    }
}
