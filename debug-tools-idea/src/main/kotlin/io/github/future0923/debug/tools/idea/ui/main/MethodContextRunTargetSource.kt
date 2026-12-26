package io.github.future0923.debug.tools.idea.ui.main

import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.RunStatus

/**
 * 以当前 Java PSI 方法作为运行目标的数据源。
 */
class MethodContextRunTargetSource(
    private val methodDataContext: MethodDataContext,
) : RunTargetSource {

    override val cacheKey: String
        get() = methodDataContext.cacheKey

    override fun buildBaseRunDTO(): RunDTO {
        return RunDTO().apply {
            targetClassName = methodDataContext.displayClassName
            targetMethodName = methodDataContext.displayMethodName
            targetMethodParameterTypes = methodDataContext.targetMethodParameterTypes
        }
    }

    override fun buildRecordDTO(
        runDTO: RunDTO,
        identity: String,
        paramText: String,
        methodAroundName: String,
        connectionId: String,
        startTimeMillis: Long,
    ): InvokeRecordDTO {
        return InvokeRecordDTO(
            id = identity,
            identity = identity,
            connectionId = connectionId,
            className = runDTO.targetClassName,
            classLoaderName = runDTO.classLoader?.name,
            classSimpleName = methodDataContext.classSimpleName,
        ).apply {
            methodName = runDTO.targetMethodName
            methodSignature = methodDataContext.methodSignature
            methodDescriptor = methodDataContext.methodDescriptor
            status = RunStatus.RUNNING
            this.startTimeMillis = startTimeMillis
            parameterTypes = runDTO.targetMethodParameterTypes ?: emptyList()
            parameterJson = paramText
            headers = runDTO.headers ?: emptyMap()
            this.methodAroundName = methodAroundName
            sourceFileUrl = methodDataContext.sourceFileUrl
            sourceFilePath = methodDataContext.sourceFilePath
            sourceLineNumber = methodDataContext.sourceLineNumber
            sourceTextOffset = methodDataContext.sourceTextOffset
            formatRunDTO(runDTO)
        }
    }
}
