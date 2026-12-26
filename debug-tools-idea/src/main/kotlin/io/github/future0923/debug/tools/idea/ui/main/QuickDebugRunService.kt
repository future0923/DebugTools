package io.github.future0923.debug.tools.idea.ui.main

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.base.utils.DebugToolsDigestUtil
import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.protocal.packet.request.RunTargetMethodRequestPacket
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordStorageService
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import java.io.File
import java.util.UUID

/**
 * @author future0923
 */
class QuickDebugRunService(
    private val project: Project,
    private val settingState: DebugToolsGlobalSettingState
) {

    fun run(
        source: RunTargetSource,
        formData: QuickDebugFormData
    ): String? {
        return run(source, formData, null)
    }

    /**
     * 按指定连接发送目标方法执行请求，并在发送成功后记录本次运行参数。
     */
    fun run(
        source: RunTargetSource,
        formData: QuickDebugFormData,
        connectionId: String?
    ): String? {
        return run(source, formData, connectionId, null)
    }

    /**
     * 按指定连接发送请求，并在请求写入完成、发送前暴露 identity 供调用页登记响应。
     */
    fun run(
        source: RunTargetSource,
        formData: QuickDebugFormData,
        connectionId: String?,
        onRequestReady: ((String, String) -> Unit)?
    ): String? {
        if (connectionId.isNullOrBlank()) {
            DebugToolsActionUtil.showConnectionIdRequired(project)
            return null
        }

        val paramCache = source.buildParamCache(formData)
        settingState.putMethodParamCache(source.cacheKey, paramCache)

        val connectionHeaderMap = ProjectState.getInstance(project).getConnectionInfo(connectionId)?.headerMap.orEmpty()
        val runDTO = source.buildBaseRunDTO().apply {
            headers = mergeHeaders(formData.itemHeaderMap, connectionHeaderMap, settingState.globalHeader)
            isInitializeWebContext = formData.initializeWebContext
            classLoader = formData.classLoader
            targetMethodContent = DebugToolsJsonUtils.toRunContentDTOMap(formData.paramText)
            xxlJobParam = formData.xxlJobParam
            traceMethodDTO = formData.traceMethodDTO
        }

        loadMethodAroundContent(formData.methodAroundName)?.let { content ->
            runDTO.methodAroundContent = content
            runDTO.methodAroundContentIdentity = DebugToolsDigestUtil.md5(content)
        }

        if (StrUtil.isBlank(runDTO.identity)) {
            runDTO.identity = DebugToolsDigestUtil.md5(runDTO.toString())
        }
        val identity = runDTO.identity ?: return null

        if (!writeRunParamToFile(runDTO)) {
            return null
        }
        val recordIdentity = UUID.randomUUID().toString()
        val startTimeMillis = System.currentTimeMillis()
        InvokeRecordStorageService.getInstance(project).registerPendingRequestIdentity(identity, recordIdentity)
        onRequestReady?.invoke(identity, recordIdentity)

        SocketSendUtils.sendAsync(
            project,
            connectionId,
            RunTargetMethodRequestPacket(runDTO),
            Runnable {
                AppExecutorUtil.getAppExecutorService().execute {
                    recordInvokeMethod(source, formData, runDTO, recordIdentity, connectionId, startTimeMillis)
                }
            }
        )
        return identity
    }

    private fun mergeHeaders(
        itemHeaderMap: Map<String, String>,
        connectionHeaderMap: Map<String, String>,
        globalHeaderMap: Map<String, String>
    ): Map<String, String> {
        return LinkedHashMap<String, String>(itemHeaderMap.size + connectionHeaderMap.size + globalHeaderMap.size).apply {
            // Header 优先级：当前请求显式配置 > 当前连接配置 > 全局配置。
            putAll(itemHeaderMap)
            connectionHeaderMap.forEach { (key, value) ->
                putIfAbsent(key, value)
            }
            globalHeaderMap.forEach { (key, value) ->
                putIfAbsent(key, value)
            }
        }
    }

    private fun loadMethodAroundContent(methodAroundName: String): String? {
        if (StrUtil.isBlank(methodAroundName)) {
            return null
        }
        val basePath = project.basePath ?: return null
        val filePath = basePath + IdeaPluginProjectConstants.METHOD_AROUND_DIR + methodAroundName + ".java"
        return if (FileUtil.exist(filePath)) {
            FileUtil.readUtf8String(filePath)
        } else {
            null
        }
    }

    private fun writeRunParamToFile(runDTO: RunDTO): Boolean {
        return try {
            val basePath = project.basePath ?: return false
            val pathname = basePath + IdeaPluginProjectConstants.PARAM_FILE
            val file = File(pathname)
            if (!file.exists()) {
                FileUtil.touch(file)
            }
            FileUtil.writeUtf8String(DebugToolsJsonUtils.toJsonStr(runDTO), file)
            true
        } catch (ex: Exception) {
            log.error("参数写入json文件失败", ex)
            DebugToolsNotifierUtil.notifyError(project, "参数写入json文件失败")
            false
        }
    }

    /**
     * 将发送成功的调用展示到旧版 ToolWindow 历史列表，便于复用和回放。
     */
    private fun recordInvokeMethod(
        source: RunTargetSource,
        formData: QuickDebugFormData,
        runDTO: RunDTO,
        recordIdentity: String,
        connectionId: String,
        startTimeMillis: Long,
    ) {
        val invokeMethodRecordDTO = DebugToolsReadAction.compute {
            source.buildRecordDTO(
                runDTO = runDTO,
                identity = recordIdentity,
                paramText = formData.paramText,
                methodAroundName = formData.methodAroundName,
                connectionId = connectionId,
                startTimeMillis = startTimeMillis,
            )
        }
        fillApplicationRunContextSnapshot(invokeMethodRecordDTO, connectionId)

        InvokeRecordStorageService.getInstance(project).appendRunning(invokeMethodRecordDTO)
    }

    /**
     * 调用记录持久化当前应用上下文，避免连接断开后历史 tooltip 丢失模块/项目信息。
     */
    private fun fillApplicationRunContextSnapshot(record: InvokeRecordDTO, connectionId: String) {
        val projectState = ProjectState.getInstance(project)
        val connectionInfo = projectState.getConnectionInfo(connectionId)
        record.applicationName = connectionInfo?.applicationName.orEmpty()
        val runContext = connectionInfo?.pid?.let(projectState::getRunContext)
        record.applicationModuleName = runContext?.configurationModuleName ?: runContext?.mainClassModuleName
        record.applicationProjectName = runContext?.projectName
    }

    companion object {
        private val log = Logger.getInstance(QuickDebugRunService::class.java)
    }
}
