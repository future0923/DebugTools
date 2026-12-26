package io.github.future0923.debug.tools.idea.ui.main

import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.ParamCache

/**
 * 抽象“从哪里运行目标方法”，用于当前 PSI 方法和历史记录复用同一套运行服务。
 */
interface RunTargetSource {

    val cacheKey: String

    /**
     * 将表单快照转换成可持久化的参数缓存。
     */
    fun buildParamCache(formData: QuickDebugFormData): ParamCache {
        return ParamCache().apply {
            itemHeaderMap = formData.itemHeaderMap
            paramContent = formData.paramText
            xxlJobParam = formData.xxlJobParam
            traceMethodDTO = formData.traceMethodDTO
            methodAround = formData.methodAroundName
            initializeWebContext = formData.initializeWebContext
        }
    }

    fun buildBaseRunDTO(): RunDTO

    /**
     * 根据最终 RunDTO 构造调用历史记录。
     */
    fun buildRecordDTO(
        runDTO: RunDTO,
        identity: String,
        paramText: String,
        methodAroundName: String,
        connectionId: String,
        startTimeMillis: Long
    ): InvokeRecordDTO
}
