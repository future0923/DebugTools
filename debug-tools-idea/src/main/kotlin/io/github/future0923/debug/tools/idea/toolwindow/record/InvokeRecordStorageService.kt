package io.github.future0923.debug.tools.idea.toolwindow.record

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamEventType
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.RunStatus
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID

/**
 * 项目级调用历史存储，记录写入用户目录，避免污染项目文件和 IDE 全局配置。
 */
@Service(Service.Level.PROJECT)
class InvokeRecordStorageService(private val project: Project) {

    private val recordIdentityByRequestIdentity = ConcurrentHashMap<String, String>()

    @Synchronized
    fun appendRunning(record: InvokeRecordDTO): InvokeRecordDTO {
        if (!DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled) {
            return record
        }
        val normalized = record.apply {
            if (id.isBlank()) {
                id = UUID.randomUUID().toString()
            }
            if (startTimeMillis <= 0) {
                startTimeMillis = System.currentTimeMillis()
            }
            status = RunStatus.RUNNING
        }
        val records = loadRecordsForRewrite().filterNot { shouldReplaceExistingRecord(it, normalized) }.toMutableList()
        records.add(0, normalized)
        saveRecords(records)
        saveRecordIndex(normalized.identity, normalized.identity, normalized.recordDateText)
        return normalized
    }

    @Synchronized
    fun updateResponse(identity: String?, packet: RunTargetMethodResponsePacket) {
        if (!DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled) {
            return
        }
        if (identity.isNullOrBlank()) {
            return
        }
        val recordIdentity = recordIdentityByRequestIdentity.remove(identity) ?: findIndexedRecordIdentity(identity) ?: identity
        val records = loadRecordsForUpdate(recordIdentity).toMutableList()
        val index = records.indexOfFirst { it.identity == recordIdentity }
        if (index < 0) {
            return
        }
        val now = System.currentTimeMillis()
        val updated = records[index].apply {
            status = if (packet.isSuccess) RunStatus.SUCCESS else RunStatus.FAILED
            durationMillis = packet.duration
            endTimeMillis = now
            applicationName = packet.applicationName ?: applicationName
            resultJson = packet.printResult
            resultType = packet.resultClassType?.name
            throwable = packet.throwable
        }
        records[index] = updated
        saveDateRecords(updated.recordDate, records)
        saveRecordIndex(updated.identity, updated.identity, updated.recordDateText)
    }

    @Synchronized
    fun updateStreamEnd(identity: String?, packet: RunTargetMethodStreamResponsePacket) {
        if (!DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled) {
            return
        }
        if (identity.isNullOrBlank()) {
            return
        }
        val recordIdentity = recordIdentityByRequestIdentity.remove(identity) ?: findIndexedRecordIdentity(identity) ?: identity
        val records = loadRecordsForUpdate(recordIdentity).toMutableList()
        val index = records.indexOfFirst { it.identity == recordIdentity }
        if (index < 0) {
            return
        }
        val now = System.currentTimeMillis()
        val updated = records[index].apply {
            status = if (packet.eventType == RunTargetMethodStreamEventType.COMPLETE) RunStatus.SUCCESS else RunStatus.FAILED
            durationMillis = packet.duration
            endTimeMillis = now
            applicationName = packet.applicationName ?: applicationName
            throwable = packet.throwable
        }
        records[index] = updated
        saveDateRecords(updated.recordDate, records)
        saveRecordIndex(updated.identity, updated.identity, updated.recordDateText)
    }

    fun updateViewedToString(identity: String?, text: String?) {
        updateViewedResult(identity) { record ->
            record.resultJson = text
        }
    }

    fun updateViewedJson(identity: String?, json: String?) {
        updateViewedResult(identity) { record ->
            record.resultJsonText = json
        }
    }

    fun registerRequestIdentity(requestIdentity: String, recordIdentity: String) {
        if (!registerPendingRequestIdentity(requestIdentity, recordIdentity)) {
            return
        }
        val recordDate = findRecordByIdentity(recordIdentity)?.recordDateText ?: return
        saveRequestIndex(requestIdentity, recordIdentity, recordDate)
    }

    /**
     * 仅登记当前进程内的请求映射，避免请求发送前在 EDT 上读取历史文件。
     */
    fun registerPendingRequestIdentity(requestIdentity: String, recordIdentity: String): Boolean {
        if (!DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled ||
            requestIdentity.isBlank() ||
            recordIdentity.isBlank()
        ) {
            return false
        }
        recordIdentityByRequestIdentity[requestIdentity] = recordIdentity
        return true
    }

    @Synchronized
    fun loadRecent(limit: Int = DEFAULT_RECENT_LIMIT): List<InvokeRecordDTO> {
        return loadRecords().take(limit)
    }

    @Synchronized
    fun deleteRecords(predicate: (InvokeRecordDTO) -> Boolean): Int {
        val records = loadRecords()
        val remainingRecords = records.filterNot(predicate)
        val deletedCount = records.size - remainingRecords.size
        if (deletedCount <= 0) {
            return 0
        }
        saveRecords(remainingRecords)
        return deletedCount
    }

    @Synchronized
    fun deleteAllRecords(): Int {
        val records = loadRecords()
        if (records.isEmpty()) {
            return 0
        }
        saveRecords(emptyList())
        return records.size
    }

    @Synchronized
    fun deleteDate(dateText: String): Int {
        val date = dateText.toLocalDateOrNull() ?: return 0
        val records = readRecords(recordFile(date))
        if (records.isEmpty()) {
            return 0
        }
        Files.deleteIfExists(recordFile(date))
        return records.size
    }

    internal fun storagePathForTest(): Path = recordFile(LocalDate.of(1970, 1, 1))

    internal fun storageRootForTest(): Path = storageRoot()

    private fun loadRecords(): List<InvokeRecordDTO> {
        return recordFiles()
            .asSequence()
            .flatMap { readRecords(it).asSequence() }
            .sortedByDescending { it.startTimeMillis }
            .toList()
    }

    private fun loadRecordsForRewrite(): List<InvokeRecordDTO> {
        return loadRecords().take(MAX_RECORD_COUNT)
    }

    private fun loadRecordsForUpdate(recordIdentity: String): List<InvokeRecordDTO> {
        val indexedDate = findIndexedDate(recordIdentity)
        if (indexedDate != null) {
            return readRecords(recordFile(indexedDate))
        }
        return loadRecordsForRewrite()
    }

    @Synchronized
    private fun updateViewedResult(identity: String?, update: (InvokeRecordDTO) -> Unit) {
        if (!DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled || identity.isNullOrBlank()) {
            return
        }
        val recordIdentity = findIndexedRecordIdentity(identity) ?: identity
        val records = loadRecordsForUpdate(recordIdentity).toMutableList()
        val index = records.indexOfFirst { it.identity == recordIdentity }
        if (index < 0) {
            return
        }
        val updated = records[index].apply(update)
        records[index] = updated
        saveDateRecords(updated.recordDate, records)
        saveRecordIndex(updated.identity, updated.identity, updated.recordDateText)
    }

    private fun readRecords(recordFile: Path): List<InvokeRecordDTO> {
        if (!Files.exists(recordFile)) {
            return emptyList()
        }
        return Files.readAllLines(recordFile, StandardCharsets.UTF_8)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                runCatching {
                    DebugToolsJsonUtils.toBean(line, InvokeRecordDTO::class.java)
                }.getOrNull()
            }
            .toList()
    }

    private fun saveRecords(records: List<InvokeRecordDTO>) {
        val limitedRecords = limitRecords(records)
        val recordsByFile = limitedRecords.groupBy { recordFile(it.recordDate) }
        val touchedFiles = existingDateRecordFiles().toSet() + recordsByFile.keys
        touchedFiles.forEach { recordFile ->
            writeRecords(recordFile, recordsByFile[recordFile].orEmpty())
        }
    }

    private fun saveDateRecords(date: LocalDate, records: List<InvokeRecordDTO>) {
        val limitedRecords = records
            .filter { it.recordDate == date }
            .sortedByDescending { it.startTimeMillis }
            .take(MAX_DAILY_RECORD_COUNT)
        writeRecords(recordFile(date), limitedRecords)
    }

    private fun limitRecords(records: List<InvokeRecordDTO>): List<InvokeRecordDTO> {
        val latestRecordsByDate = records
            .groupBy { it.recordDate }
            .values
            .flatMap { dateRecords ->
                // 每天只保留最近的固定数量，旧记录会被新调用自然顶掉。
                dateRecords.sortedByDescending { it.startTimeMillis }.take(MAX_DAILY_RECORD_COUNT)
            }
        return latestRecordsByDate
            .sortedByDescending { it.startTimeMillis }
            .take(MAX_RECORD_COUNT)
    }

    private fun writeRecords(recordFile: Path, records: List<InvokeRecordDTO>) {
        Files.createDirectories(recordFile.parent)
        if (records.isEmpty()) {
            Files.deleteIfExists(recordFile)
            return
        }
        val content = records.joinToString(separator = "\n", postfix = "\n") { DebugToolsJsonUtils.toJsonStr(it) }
        Files.writeString(
            recordFile,
            content,
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE
        )
    }

    private fun shouldReplaceExistingRecord(existing: InvokeRecordDTO, current: InvokeRecordDTO): Boolean {
        if (existing.identity == current.identity) {
            return true
        }
        val state = DebugToolsGlobalSettingState.getInstance()
        val sameMethod = existing.className == current.className &&
                existing.methodName == current.methodName &&
                existing.methodDescriptor == current.methodDescriptor
        if (!sameMethod) {
            return false
        }
        if (state.invokeRecordDeduplicateSameParameter) {
            return existing.parameterJson == current.parameterJson
        }
        return state.invokeRecordDeduplicateSameMethod
    }

    private fun recordFiles(): List<Path> {
        val files = mutableListOf<Path>()
        val recordsRoot = recordsRoot()
        if (Files.exists(recordsRoot)) {
            Files.list(recordsRoot).use { stream ->
                stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".jsonl") }
                    .forEach(files::add)
            }
        }
        return files.sortedByDescending { it.fileName.toString() }
    }

    private fun existingDateRecordFiles(): List<Path> {
        val recordsRoot = recordsRoot()
        if (!Files.exists(recordsRoot)) {
            return emptyList()
        }
        return Files.list(recordsRoot).use { stream ->
            stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".jsonl") }
                .toList()
        }
    }

    private fun recordFile(date: LocalDate): Path = recordsRoot().resolve("${date.format(RECORD_DATE_FORMATTER)}.jsonl")

    private fun recordsRoot(): Path = storageRoot().resolve(RECORDS_DIR_NAME)

    private fun indexRoot(): Path = storageRoot().resolve(INDEX_DIR_NAME)

    private fun requestIndexFile(): Path = indexRoot().resolve(REQUEST_INDEX_FILE_NAME)

    private fun storageRoot(): Path {
        val home = Path.of(System.getProperty("user.home"))
        return home.resolve(".debugTools")
            .resolve("invoke-record")
    }

    private fun findIndexedDate(recordIdentity: String): LocalDate? {
        val recordIndex = readRequestIndexes().firstOrNull {
            it.requestIdentity == recordIdentity || it.recordIdentity == recordIdentity
        }
        return recordIndex?.recordDate?.toLocalDateOrNull()
            ?: findRecordByIdentity(recordIdentity)?.recordDate
    }

    private fun findIndexedRecordIdentity(requestIdentity: String): String? {
        return readRequestIndexes().firstOrNull { it.requestIdentity == requestIdentity }?.recordIdentity
    }

    private fun findRecordByIdentity(recordIdentity: String): InvokeRecordDTO? {
        return loadRecords().firstOrNull { it.identity == recordIdentity || it.id == recordIdentity }
    }

    private fun saveRequestIndex(requestIdentity: String, recordIdentity: String, recordDate: String) {
        val index = InvokeRecordRequestIndex(requestIdentity, recordIdentity, recordDate)
        val indexes = readRequestIndexes()
            .filterNot { it.requestIdentity == requestIdentity || it.recordIdentity == recordIdentity }
            .toMutableList()
        indexes.add(0, index)
        writeRequestIndexes(indexes)
    }

    private fun saveRecordIndex(requestIdentity: String, recordIdentity: String, recordDate: String) {
        saveRequestIndex(requestIdentity, recordIdentity, recordDate)
    }

    private fun readRequestIndexes(): List<InvokeRecordRequestIndex> {
        val indexFile = requestIndexFile()
        if (!Files.exists(indexFile)) {
            return emptyList()
        }
        return Files.readAllLines(indexFile, StandardCharsets.UTF_8)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                runCatching { DebugToolsJsonUtils.toBean(line, InvokeRecordRequestIndex::class.java) }.getOrNull()
            }
            .toList()
    }

    private fun writeRequestIndexes(indexes: List<InvokeRecordRequestIndex>) {
        val indexFile = requestIndexFile()
        Files.createDirectories(indexFile.parent)
        val content = indexes
            .take(MAX_INDEX_COUNT)
            .joinToString(separator = "\n", postfix = "\n") { DebugToolsJsonUtils.toJsonStr(it) }
        Files.writeString(
            indexFile,
            content,
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE
        )
    }

    companion object {
        private const val RECORDS_DIR_NAME = "records"
        private const val INDEX_DIR_NAME = "index"
        private const val REQUEST_INDEX_FILE_NAME = "request-identity.jsonl"
        private const val MAX_DAILY_RECORD_COUNT = 20
        private const val MAX_RECORD_COUNT = 100
        private const val MAX_INDEX_COUNT = 1000
        private const val DEFAULT_RECENT_LIMIT = 200
        private val RECORD_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

        fun getInstance(project: Project): InvokeRecordStorageService =
            DebugToolsPlatformCompat.service(project, InvokeRecordStorageService::class.java)
    }
}

private data class InvokeRecordRequestIndex(
    var requestIdentity: String = "",
    var recordIdentity: String = "",
    var recordDate: String = "",
)

private val InvokeRecordDTO.recordDate: LocalDate
    get() = Instant.ofEpochMilli(startTimeMillis).atZone(ZoneId.systemDefault()).toLocalDate()

private val InvokeRecordDTO.recordDateText: String
    get() = recordDate.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))

private fun String.toLocalDateOrNull(): LocalDate? {
    return runCatching { LocalDate.parse(this, DateTimeFormatter.ofPattern("yyyy-MM-dd")) }.getOrNull()
}
