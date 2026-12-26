package io.github.future0923.debug.tools.idea.toolwindow.record

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.RunStatus
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val InvokeRecordDTO.methodDisplayName: String
    get() = "${classSimpleName.ifBlank { className.substringAfterLast('.') }}.$methodName"

internal val InvokeRecordDTO.applicationShortName: String
    get() = applicationName.substringAfterLast('.').ifBlank { applicationName }

internal val InvokeRecordDTO.statusDisplayText: String
    get() = when (status) {
        RunStatus.SUCCESS -> DebugToolsBundle.message("toolwindow.record.status.success")
        RunStatus.FAILED -> DebugToolsBundle.message("toolwindow.record.status.failed")
        RunStatus.RUNNING -> DebugToolsBundle.message("toolwindow.record.status.running")
    }

internal fun InvokeRecordDTO.tooltipText(column: Int, projectState: ProjectState): String? {
    return when (column) {
        1 -> methodSignature.ifBlank { methodDisplayName }
        2 -> applicationTooltipText(projectState)
        else -> null
    }
}

/**
 * 调用记录只持久化连接 ID，模块/项目按当前项目运行上下文尽力补充。
 */
internal fun InvokeRecordDTO.applicationTooltipText(projectState: ProjectState): String? {
    val fullApplicationName = applicationName.ifBlank { return null }
    val snapshotModuleName = applicationModuleName?.trim()?.takeIf { it.isNotEmpty() }
    val snapshotProjectName = applicationProjectName?.trim()?.takeIf { it.isNotEmpty() }
    if (snapshotModuleName != null || snapshotProjectName != null) {
        return applicationTooltipText(fullApplicationName, snapshotModuleName, snapshotProjectName)
    }
    val runContext = projectState.getConnectionInfo(connectionId)?.pid?.let(projectState::getRunContext)
    return applicationTooltipText(
        fullApplicationName = fullApplicationName,
        moduleName = runContext?.configurationModuleName ?: runContext?.mainClassModuleName,
        projectName = runContext?.projectName,
    )
}

internal fun applicationTooltipText(
    fullApplicationName: String,
    runContext: ProjectState.RunContext?,
): String {
    return applicationTooltipText(
        fullApplicationName = fullApplicationName,
        moduleName = runContext?.configurationModuleName ?: runContext?.mainClassModuleName,
        projectName = runContext?.projectName,
    )
}

internal fun applicationTooltipText(
    fullApplicationName: String,
    moduleName: String?,
    projectName: String?,
): String {
    val rows = mutableListOf(fullApplicationName)
    moduleName?.trim()?.takeIf { it.isNotEmpty() }?.let {
        rows.add("${DebugToolsBundle.message("attach.server.module")} $it")
    }
    projectName?.trim()?.takeIf { it.isNotEmpty() }?.let {
        rows.add("${DebugToolsBundle.message("attach.server.project")} $it")
    }
    return rows.joinToString(separator = "<br>", prefix = "<html>", postfix = "</html>") { escapeHtml(it) }
}

internal val InvokeRecordDTO.statusDurationText: String
    get() = when (status) {
        RunStatus.SUCCESS -> durationMillis?.let { "$it ms" } ?: DebugToolsBundle.message("toolwindow.record.status.success")
        RunStatus.FAILED -> DebugToolsBundle.message("toolwindow.record.status.failed")
        RunStatus.RUNNING -> DebugToolsBundle.message("toolwindow.record.status.running")
    }

internal val InvokeRecordDTO.runTimeText: String
    get() = startTimeMillis.formatTime(RUN_TIME_FORMATTER)

internal val InvokeRecordDTO.dateText: String
    get() = startTimeMillis.formatTime(DATE_FORMATTER)

internal val InvokeRecordDTO.timeOnlyText: String
    get() = startTimeMillis.formatTime(TIME_FORMATTER)

internal fun String.isJsonLike(): Boolean {
    if (isBlank()) {
        return false
    }
    return runCatching { DebugToolsJsonUtils.parse(this) }.isSuccess
}

private fun Long.formatTime(formatter: DateTimeFormatter): String {
    if (this <= 0) {
        return ""
    }
    return LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneId.systemDefault()).format(formatter)
}

private fun escapeHtml(value: String): String {
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}

private val RUN_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
