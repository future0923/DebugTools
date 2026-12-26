package io.github.future0923.debug.tools.idea.ui.main

import junit.framework.TestCase
import java.nio.file.Files
import java.nio.file.Paths

/**
 * 普通调用成功后的历史记录写入不能阻塞发送回调所在的 UI 链路。
 */
class QuickDebugRunServiceThreadingTest : TestCase() {

    fun testInvokeRecordAppendRunsOnBackgroundExecutorAfterSendSuccess() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/main/QuickDebugRunService.kt")
        )
        val sendCallback = source.substringAfter("SocketSendUtils.sendAsync(")
            .substringBefore(")\n        return identity")

        assertTrue(
            "send success callback must dispatch invoke record append to AppExecutorUtil background executor",
            sendCallback.contains("AppExecutorUtil.getAppExecutorService().execute")
        )
        assertTrue(sendCallback.contains("recordInvokeMethod("))
    }

    fun testRequestIdentityMappingIsRegisteredBeforePanelAndSocketUseIt() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/main/QuickDebugRunService.kt")
        )
        val runMethod = source.substringAfter("val recordIdentity = UUID.randomUUID().toString()")
            .substringBefore("return identity")

        val registerIndex = runMethod.indexOf("registerPendingRequestIdentity(identity, recordIdentity)")
        val panelCallbackIndex = runMethod.indexOf("onRequestReady?.invoke(identity, recordIdentity)")
        val sendIndex = runMethod.indexOf("SocketSendUtils.sendAsync(")

        assertTrue(registerIndex >= 0)
        assertTrue(registerIndex < panelCallbackIndex)
        assertTrue(panelCallbackIndex < sendIndex)
    }

    fun testInvokeRecordDtoIsBuiltInsideReadActionOnBackgroundExecutor() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/main/QuickDebugRunService.kt")
        )
        val recordInvokeMethod = source.substringAfter("private fun recordInvokeMethod(")
            .substringBefore("companion object")

        assertTrue(
            "record DTO construction touches PSI and must run inside DebugToolsReadAction.compute",
            recordInvokeMethod.contains("DebugToolsReadAction.compute")
        )
        assertTrue(
            "buildRecordDTO must be the work protected by the read action",
            recordInvokeMethod.indexOf("DebugToolsReadAction.compute") <
                recordInvokeMethod.indexOf("source.buildRecordDTO(")
        )
    }

    fun testInvokeRecordStoresApplicationRunContextSnapshotBeforeAppend() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/main/QuickDebugRunService.kt")
        )
        val recordInvokeMethod = source.substringAfter("private fun recordInvokeMethod(")
            .substringBefore("companion object")

        assertTrue(
            "invoke record must store module/project snapshot while the connection run context is still available",
            recordInvokeMethod.contains("fillApplicationRunContextSnapshot(")
        )
        assertTrue(
            "run context snapshot must be filled before appendRunning persists the record",
            recordInvokeMethod.indexOf("fillApplicationRunContextSnapshot(") <
                recordInvokeMethod.indexOf("appendRunning(")
        )
    }

    fun testConnectionHeadersAreMergedBetweenRequestAndGlobalHeaders() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/main/QuickDebugRunService.kt")
        )
        val runMethod = source.substringAfter("fun run(\n        source: RunTargetSource,")
            .substringBefore("private fun mergeHeaders(")
        val mergeHeaders = source.substringAfter("private fun mergeHeaders(")
            .substringBefore("private fun loadMethodAroundContent(")

        assertTrue(
            "run request must read the selected connection header map before building RunDTO",
            runMethod.contains("ProjectState.getInstance(project).getConnectionInfo(connectionId)?.headerMap")
        )
        assertTrue(
            "RunDTO headers must include request headers, connection headers, and global headers",
            runMethod.contains("mergeHeaders(formData.itemHeaderMap, connectionHeaderMap, settingState.globalHeader)")
        )
        assertTrue(
            "request headers must keep the highest priority",
            mergeHeaders.indexOf("putAll(itemHeaderMap)") < mergeHeaders.indexOf("connectionHeaderMap.forEach")
        )
        assertTrue(
            "connection headers must override global headers",
            mergeHeaders.indexOf("connectionHeaderMap.forEach") < mergeHeaders.indexOf("globalHeaderMap.forEach")
        )
        assertTrue(
            "lower-priority headers must not replace higher-priority values",
            mergeHeaders.contains("putIfAbsent(key, value)")
        )
    }
}
