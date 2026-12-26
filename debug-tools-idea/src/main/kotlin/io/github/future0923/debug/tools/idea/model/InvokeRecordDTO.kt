package io.github.future0923.debug.tools.idea.model

import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * 方法调用历史的纯数据快照，用于本地持久化、列表展示、重新运行和源码定位。
 */
data class InvokeRecordDTO(
    var id: String = "",
    var identity: String = "",
    var applicationName: String = "",
    var connectionId: String = "",
    var applicationModuleName: String? = null,
    var applicationProjectName: String? = null,
    var classLoaderName: String? = null,
    var className: String = "",
    var classSimpleName: String = "",
    var methodName: String = "",
    var methodSignature: String = "",
    var methodDescriptor: String = "",
    var status: RunStatus = RunStatus.RUNNING,
    var durationMillis: Long? = null,
    var startTimeMillis: Long = 0,
    var endTimeMillis: Long? = null,
    var parameterTypes: List<String> = emptyList(),
    var parameterJson: String = "",
    var headers: Map<String, String> = emptyMap(),
    var methodAroundName: String = "",
    var runDTOJson: String = "",
    var resultJson: String? = null,
    var resultJsonText: String? = null,
    var resultType: String? = null,
    var throwable: String? = null,
    var sourceFileUrl: String? = null,
    var sourceFilePath: String? = null,
    var sourceLineNumber: Int? = null,
    var sourceTextOffset: Int? = null,
) {

    fun parseRunDTO(): RunDTO {
        return DebugToolsJsonUtils.toBean(runDTOJson, RunDTO::class.java)
    }

    fun formatRunDTO(runDTO: RunDTO) {
        runDTOJson = DebugToolsJsonUtils.toJsonStr(runDTO)
    }
}
