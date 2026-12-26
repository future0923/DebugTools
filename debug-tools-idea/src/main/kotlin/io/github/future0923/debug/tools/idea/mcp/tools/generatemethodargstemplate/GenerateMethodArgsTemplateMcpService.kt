package io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiParameterList
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.GenParamType
import io.github.future0923.debug.tools.idea.utils.DebugToolsIdeaClassUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsJsonElementUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction

/**
 * 根据项目源码 PSI 生成和 UI 一致的 DebugTools 方法参数 JSON 模板。
 */
internal object GenerateMethodArgsTemplateMcpService {

    fun generate(
        project: Project,
        request: GenerateMethodArgsTemplateMcpRequest,
    ): GenerateMethodArgsTemplateMcpResult {
        return runCatching {
            val genParamType = resolveGenParamType(request.genParamType)

            DebugToolsReadAction.compute {
                val method = resolveMethodInReadAction(project, request)
                    ?: return@compute GenerateMethodArgsTemplateMcpResult.failure(
                        request,
                        "Method not found for ${request.className}#${request.methodName}${request.parameterTypesLabel()}",
                    )
                val parameterList = method.parameterList

                GenerateMethodArgsTemplateMcpResult(
                    success = true,
                    className = request.className,
                    methodName = request.methodName,
                    parameterNames = parameterList.parameters.map { it.name },
                    parameterTypes = request.parameterTypes.ifEmpty { parameterTypeNames(parameterList) },
                    argsJson = DebugToolsJsonElementUtil.getJsonText(parameterList, genParamType),
                    genParamType = genParamType.name,
                    errorMessage = null,
                )
            }
        }.getOrElse { throwable ->
            GenerateMethodArgsTemplateMcpResult.failure(request, throwable.message.orEmpty())
        }
    }

    private fun resolveGenParamType(value: String?): GenParamType {
        if (value.isNullOrBlank()) {
            return DebugToolsGlobalSettingState.getInstance().defaultGenParamType
        }
        return GenParamType.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
            ?: throw IllegalArgumentException("Unsupported genParamType: $value. Supported values are SIMPLE, CURRENT, and ALL.")
    }

    /**
     * 调用方已经持有 read action，这里只做 PSI 查找和重载匹配。
     */
    private fun resolveMethodInReadAction(
        project: Project,
        request: GenerateMethodArgsTemplateMcpRequest,
    ): PsiMethod? {
        val psiClass = DebugToolsIdeaClassUtil.findClass(project, request.className) ?: return null
        val methods = psiClass.findMethodsByName(request.methodName, false).toList()
        if (request.parameterTypes.isNotEmpty()) {
            return methods.firstOrNull { method -> method.matchesParameterTypes(request.parameterTypes) }
        }
        return if (methods.size == 1) {
            methods.single()
        } else {
            throw IllegalArgumentException(
                "Multiple methods named ${request.methodName} found in ${request.className}; provide parameterTypes to select an overload."
            )
        }
    }

    private fun parameterTypeNames(parameterList: PsiParameterList): List<String> {
        return parameterList.parameters.map { parameter ->
            parameter.type.canonicalText.substringBefore("<")
        }
    }

    private fun PsiMethod.matchesParameterTypes(parameterTypes: List<String>): Boolean {
        val parameters = parameterList.parameters
        if (parameters.size != parameterTypes.size) {
            return false
        }
        return parameters.indices.all { index ->
            val actual = parameters[index].type.canonicalText
            val expected = parameterTypes[index]
            val actualRaw = actual.substringBefore("<")
            val expectedRaw = expected.substringBefore("<")
            actual == expected ||
                    actualRaw == expectedRaw ||
                    actualRaw.substringAfterLast('.') == expectedRaw.substringAfterLast('.')
        }
    }

    private fun GenerateMethodArgsTemplateMcpRequest.parameterTypesLabel(): String {
        if (parameterTypes.isEmpty()) {
            return ""
        }
        return "(${parameterTypes.joinToString(",")})"
    }
}
