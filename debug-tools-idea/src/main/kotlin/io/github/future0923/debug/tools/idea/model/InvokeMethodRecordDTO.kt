package io.github.future0923.debug.tools.idea.model

import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * @author future0923
 */
data class InvokeMethodRecordDTO(

    var identity: String = "",

    /**
     * 全类名
     */
    var className: String = "",

    var cacheKey: String = "",

    var runStatus: RunStatus = RunStatus.RUNNING,

    var duration: Long? = null,

    var runTime: String? = null,

    /**
     * 简类名
     */
    var classSimpleName: String = "",

    /**
     * 方法名
     */
    var methodName: String = "",

    var methodSignature: String = "",

    /**
     * 方法参数
     */
    var methodParamJson: String = "",

    var methodAroundName: String = "",

    /**
     * 调用参数
     */
    var runDTO: String = "",
) {

    fun parseRunDTO(): RunDTO {
        return DebugToolsJsonUtils.toBean(runDTO, RunDTO::class.java)
    }

    fun formatRunDTO(runDTO: RunDTO) {
        this.runDTO = DebugToolsJsonUtils.toJsonStr(runDTO)
    }

    fun formatRunTime() {
        runTime = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }

}