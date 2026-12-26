package io.github.future0923.debug.tools.idea.toolwindow.record

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.common.enums.ResultClassType
import io.github.future0923.debug.tools.common.protocal.packet.Packet
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamEventType
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.RunStatus
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import java.nio.file.Files
import java.nio.file.Path

/**
 * 校验调用历史写入用户目录，并按 identity 更新响应结果。
 */
class InvokeRecordStorageServiceTest : BasePlatformTestCase() {

    private lateinit var oldUserHome: String

    override fun setUp() {
        super.setUp()
        oldUserHome = System.getProperty("user.home")
        System.setProperty("user.home", Files.createTempDirectory("debug-tools-home").toString())
        DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled = true
        DebugToolsGlobalSettingState.getInstance().invokeRecordDeduplicateSameMethod = false
        DebugToolsGlobalSettingState.getInstance().invokeRecordDeduplicateSameParameter = false
    }

    override fun tearDown() {
        try {
            System.setProperty("user.home", oldUserHome)
        } finally {
            super.tearDown()
        }
    }

    fun testAppendRunningRecordAndUpdateResponseInUserHome() {
        val service = InvokeRecordStorageService.getInstance(project)

        service.appendRunning(createRecord())
        service.updateResponse("identity-1", createResponsePacket())

        val records = service.loadRecent()
        assertEquals(1, records.size)
        assertTrue(service.storagePathForTest().startsWith(Files.createDirectories(Path.of(System.getProperty("user.home")))))
        assertTrue(service.storagePathForTest().toString().contains(".debugTools/invoke-record/records/"))
        assertEquals("1970-01-01.jsonl", service.storagePathForTest().fileName.toString())
        assertEquals(RunStatus.SUCCESS, records.single().status)
        assertEquals(12L, records.single().durationMillis)
        assertEquals("ok", records.single().resultJson)
        assertEquals(ResultClassType.SIMPLE.name, records.single().resultType)
    }

    fun testDefaultDeduplicateSettingsKeepEveryInvokeRecord() {
        val service = InvokeRecordStorageService.getInstance(project)
        val state = DebugToolsGlobalSettingState.getInstance()
        state.invokeRecordDeduplicateSameMethod = false
        state.invokeRecordDeduplicateSameParameter = false

        service.appendRunning(createRecord(identity = "identity-1"))
        service.appendRunning(createRecord(identity = "identity-2"))

        assertEquals(2, service.loadRecent().size)
    }

    fun testSameMethodDeduplicateKeepsLatestMethodRecord() {
        val service = InvokeRecordStorageService.getInstance(project)
        val state = DebugToolsGlobalSettingState.getInstance()
        state.invokeRecordDeduplicateSameMethod = true
        state.invokeRecordDeduplicateSameParameter = false

        service.appendRunning(createRecord(identity = "identity-1", parameterJson = """{"name":"a"}"""))
        service.appendRunning(createRecord(identity = "identity-2", parameterJson = """{"name":"b"}"""))

        val records = service.loadRecent()
        assertEquals(1, records.size)
        assertEquals("identity-2", records.single().identity)
    }

    fun testSameParameterDeduplicateKeepsLatestMatchingParameterRecord() {
        val service = InvokeRecordStorageService.getInstance(project)
        val state = DebugToolsGlobalSettingState.getInstance()
        state.invokeRecordDeduplicateSameMethod = false
        state.invokeRecordDeduplicateSameParameter = true

        service.appendRunning(createRecord(identity = "identity-1", parameterJson = """{"name":"a"}"""))
        service.appendRunning(createRecord(identity = "identity-2", parameterJson = """{"name":"b"}"""))
        service.appendRunning(createRecord(identity = "identity-3", parameterJson = """{"name":"a"}"""))

        val records = service.loadRecent()
        assertEquals(2, records.size)
        assertEquals(listOf("identity-3", "identity-2"), records.map { it.identity })
    }

    fun testRegisteredRequestIdentityUpdatesMappedRecord() {
        val service = InvokeRecordStorageService.getInstance(project)

        service.appendRunning(createRecord(identity = "record-identity"))
        service.registerRequestIdentity("request-identity", "record-identity")
        service.updateResponse("request-identity", createResponsePacket())

        val record = service.loadRecent().single()
        assertEquals("record-identity", record.identity)
        assertEquals(RunStatus.SUCCESS, record.status)
        assertEquals(12L, record.durationMillis)
    }

    fun testPendingRequestIdentityUpdatesMappedRecordWithoutPersistedLookup() {
        val service = InvokeRecordStorageService.getInstance(project)

        service.appendRunning(createRecord(identity = "record-identity"))
        assertTrue(service.registerPendingRequestIdentity("request-identity", "record-identity"))
        service.updateResponse("request-identity", createResponsePacket())

        val record = service.loadRecent().single()
        assertEquals("record-identity", record.identity)
        assertEquals(RunStatus.SUCCESS, record.status)
    }

    fun testViewedResultUpdatesOnlyStoredResultText() {
        val service = InvokeRecordStorageService.getInstance(project)

        service.appendRunning(createRecord())
        service.updateResponse("identity-1", createResponsePacket())
        service.updateViewedToString("identity-1", "viewed tostring")
        service.updateViewedJson("identity-1", """{"result":"viewed"}""")

        val record = service.loadRecent().single()
        assertEquals(RunStatus.SUCCESS, record.status)
        assertEquals(12L, record.durationMillis)
        assertEquals("viewed tostring", record.resultJson)
        assertEquals("""{"result":"viewed"}""", record.resultJsonText)
        assertEquals(ResultClassType.SIMPLE.name, record.resultType)
    }

    fun testUpdatingIndexedRecordKeepsOtherDateRecords() {
        val service = InvokeRecordStorageService.getInstance(project)

        service.appendRunning(createRecord(identity = "identity-old", startTimeMillis = 1L))
        service.appendRunning(createRecord(identity = "identity-new", startTimeMillis = 86_400_000L))
        service.updateResponse("identity-new", createResponsePacket())

        val records = service.loadRecent()
        assertEquals(listOf("identity-new", "identity-old"), records.map { it.identity })
        assertEquals(RunStatus.SUCCESS, records.first().status)
        assertEquals(RunStatus.RUNNING, records.last().status)
    }

    fun testRegisteredRequestIdentityUpdatesMappedRecordWhenStreamCompletes() {
        val service = InvokeRecordStorageService.getInstance(project)

        service.appendRunning(createRecord(identity = "record-identity"))
        service.registerRequestIdentity("request-identity", "record-identity")
        service.updateStreamEnd("request-identity", createStreamPacket(RunTargetMethodStreamEventType.COMPLETE))

        val record = service.loadRecent().single()
        assertEquals("record-identity", record.identity)
        assertEquals(RunStatus.SUCCESS, record.status)
        assertEquals(34L, record.durationMillis)
        assertNotNull(record.endTimeMillis)
    }

    fun testRegisteredRequestIdentityMarksStreamErrorAsFailed() {
        val service = InvokeRecordStorageService.getInstance(project)

        service.appendRunning(createRecord(identity = "record-identity"))
        service.registerRequestIdentity("request-identity", "record-identity")
        service.updateStreamEnd(
            "request-identity",
            createStreamPacket(RunTargetMethodStreamEventType.ERROR).apply {
                throwable = "boom"
            }
        )

        val record = service.loadRecent().single()
        assertEquals(RunStatus.FAILED, record.status)
        assertEquals("boom", record.throwable)
    }

    fun testLoadRecentReadsRecordsAcrossDateFilesByTimeDesc() {
        val service = InvokeRecordStorageService.getInstance(project)

        service.appendRunning(createRecord(identity = "identity-old", startTimeMillis = 1L))
        service.appendRunning(createRecord(identity = "identity-new", startTimeMillis = 86_400_000L))

        assertEquals(listOf("identity-new", "identity-old"), service.loadRecent().map { it.identity })
    }

    fun testAppendRunningKeepsLatestTwentyRecordsPerDate() {
        val service = InvokeRecordStorageService.getInstance(project)

        repeat(21) { index ->
            service.appendRunning(
                createRecord(
                    identity = "identity-$index",
                    startTimeMillis = 1_700_000_000_000L + index,
                )
            )
        }

        val records = service.loadRecent()
        assertEquals(20, records.size)
        assertEquals((20 downTo 1).map { "identity-$it" }, records.map { it.identity })
    }

    fun testAppendRunningKeepsLatestOneHundredRecordsGlobally() {
        val service = InvokeRecordStorageService.getInstance(project)
        val baseTimeMillis = 1_700_000_000_000L

        repeat(120) { index ->
            service.appendRunning(
                createRecord(
                    identity = "identity-$index",
                    startTimeMillis = baseTimeMillis + index * 86_400_000L,
                )
            )
        }

        val records = service.loadRecent(200)
        assertEquals(100, records.size)
        assertEquals("identity-119", records.first().identity)
        assertEquals("identity-20", records.last().identity)
        assertFalse(records.any { it.identity == "identity-19" })
    }

    fun testRegisteredRequestIdentityPersistsIndexForResponseUpdate() {
        val service = InvokeRecordStorageService.getInstance(project)

        service.appendRunning(createRecord(identity = "record-identity"))
        service.registerRequestIdentity("request-identity", "record-identity")

        val reloadedService = InvokeRecordStorageService(project)
        reloadedService.updateResponse("request-identity", createResponsePacket())

        val record = reloadedService.loadRecent().single()
        assertEquals("record-identity", record.identity)
        assertEquals(RunStatus.SUCCESS, record.status)
    }

    fun testDeleteRecordsRemovesMatchingRecordsAcrossDateFiles() {
        val service = InvokeRecordStorageService.getInstance(project)
        service.appendRunning(createRecord(identity = "identity-1", startTimeMillis = 1L, applicationName = "DemoA"))
        service.appendRunning(createRecord(identity = "identity-2", startTimeMillis = 86_400_000L, applicationName = "DemoB"))
        service.appendRunning(createRecord(identity = "identity-3", startTimeMillis = 86_400_001L, applicationName = "DemoA"))

        val deletedCount = service.deleteRecords { it.applicationName == "DemoA" }

        assertEquals(2, deletedCount)
        assertEquals(listOf("identity-2"), service.loadRecent().map { it.identity })
    }

    fun testDeleteDateRemovesDateFileRecords() {
        val service = InvokeRecordStorageService.getInstance(project)
        service.appendRunning(createRecord(identity = "identity-1", startTimeMillis = 1L))
        service.appendRunning(createRecord(identity = "identity-2", startTimeMillis = 86_400_000L))

        val deletedCount = service.deleteDate("1970-01-01")

        assertEquals(1, deletedCount)
        assertEquals(listOf("identity-2"), service.loadRecent().map { it.identity })
    }

    fun testDeleteAllRecordsRemovesEveryRecord() {
        val service = InvokeRecordStorageService.getInstance(project)
        service.appendRunning(createRecord(identity = "identity-1", startTimeMillis = 1L))
        service.appendRunning(createRecord(identity = "identity-2", startTimeMillis = 86_400_000L))

        val deletedCount = service.deleteAllRecords()

        assertEquals(2, deletedCount)
        assertTrue(service.loadRecent().isEmpty())
    }

    fun testDisabledInvokeRecordDoesNotWriteRunningRecord() {
        val service = InvokeRecordStorageService.getInstance(project)
        DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled = false

        service.appendRunning(createRecord())

        assertTrue(service.loadRecent().isEmpty())
    }

    private fun createRecord(
        identity: String = "identity-1",
        parameterJson: String = """{"name":"debug"}""",
        startTimeMillis: Long = 1L,
        applicationName: String = "DemoApplication",
    ): InvokeRecordDTO {
        return InvokeRecordDTO(
            id = identity,
            identity = identity,
            applicationName = applicationName,
            connectionId = "test-connection",
            className = "demo.DemoService",
            classSimpleName = "DemoService",
            methodName = "hello",
            methodSignature = "hello(String): String",
            methodDescriptor = "(Ljava/lang/String;)Ljava/lang/String;",
            status = RunStatus.RUNNING,
            startTimeMillis = startTimeMillis,
            parameterJson = parameterJson,
        )
    }

    private fun createResponsePacket(): RunTargetMethodResponsePacket {
        return RunTargetMethodResponsePacket().apply {
            identity = "identity-1"
            resultFlag = Packet.SUCCESS
            applicationName = "DemoApplication"
            printResult = "ok"
            resultClassType = ResultClassType.SIMPLE
            duration = 12L
        }
    }

    private fun createStreamPacket(eventType: RunTargetMethodStreamEventType): RunTargetMethodStreamResponsePacket {
        return RunTargetMethodStreamResponsePacket().apply {
            identity = "identity-1"
            applicationName = "DemoApplication"
            this.eventType = eventType
            duration = 34L
        }
    }
}
