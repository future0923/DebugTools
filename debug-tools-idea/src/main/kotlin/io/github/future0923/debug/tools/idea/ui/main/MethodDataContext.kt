package io.github.future0923.debug.tools.idea.ui.main

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiParameterList
import com.intellij.psi.PsiType
import io.github.future0923.debug.tools.idea.model.ParamCache
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsIdeaClassUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsJsonElementUtil

/**
 * 单个目标方法的快速调试上下文。
 *
 * 缓存 key、展示名称、参数列表和初始 JSON 都在这里集中计算，避免 UI 层反复访问 PSI。
 */
class MethodDataContext(
    private val classDataContext: ClassDataContext,
    val psiMethod: PsiMethod,
) {

    val cacheKey: String = DebugToolsActionUtil.genCacheKey(classDataContext.psiClass, psiMethod)

    val cache: ParamCache

    val initialEditorText: String

    val paramList: PsiParameterList = psiMethod.parameterList

    val displayClassName: String = DebugToolsIdeaClassUtil.tryInnerClassName(classDataContext.psiClass)

    val displayMethodName: String = psiMethod.name

    val targetMethodParameterTypes: List<String> = DebugToolsActionUtil.tryParamTypeNameList(psiMethod)

    val methodSignature: String = DebugToolsIdeaClassUtil.genMethodSignature(psiMethod)

    val methodDescriptor: String = DebugToolsIdeaClassUtil.getMethodDescriptor(psiMethod)

    val supportsStreamDisplayConfig: Boolean = psiMethod.returnType?.isReactivePublisherType() == true

    val classSimpleName: String = classDataContext.psiClass.name.orEmpty()

    val sourceFileUrl: String?

    val sourceFilePath: String?

    val sourceLineNumber: Int?

    val sourceTextOffset: Int = psiMethod.textOffset

    // 请求标签使用短类名和方法名，避免长包名挤占页签空间。
    val displayRequestName: String = "${displayClassName.substringAfterLast('.')}#$displayMethodName"

    // 方法输入框展示短签名，避免长包名在单行输入框里造成噪音。
    val displayMethodInputText: String = "${displayClassName.substringAfterLast('.')}#$displayMethodName(${paramList.parameters.joinToString(", ") { parameter ->
        parameter.type.presentableSignature()
    }}): ${psiMethod.returnType?.presentableSignature() ?: "void"}"

    // 页签 tooltip 保留完整类名，方便确认具体目标方法。
    val displayMethodSignature: String = "${displayClassName}#$displayMethodName(${paramList.parameters.joinToString(", ") { parameter ->
        parameter.type.presentableSignature()
    }}): ${psiMethod.returnType?.presentableSignature() ?: "void"}"

    val psiClass: PsiClass
        get() = classDataContext.psiClass

    init {
        // 运行和历史记录只使用创建上下文时的稳定快照，避免后续源码 PSI 重建后访问失效元素。
        val containingFile = psiMethod.containingFile
        val virtualFile = containingFile?.virtualFile
        sourceFileUrl = virtualFile?.url
        sourceFilePath = virtualFile?.path
        sourceLineNumber = containingFile?.viewProvider?.document
            ?.getLineNumber(sourceTextOffset)
            ?.plus(1)

        val settingState = DebugToolsGlobalSettingState.getInstance()
        cache = settingState.getMethodParamCache(cacheKey)
        initialEditorText = cache.formatContent()
            ?: DebugToolsJsonElementUtil.getJsonText(paramList, settingState.defaultGenParamType)
    }

    private fun PsiType.presentableSignature(): String {
        return presentableText
    }

    private fun PsiType.isReactivePublisherType(): Boolean {
        val typeText = canonicalText
        return typeText.startsWith("reactor.core.publisher.Flux<") ||
                typeText == "reactor.core.publisher.Flux" ||
                typeText.startsWith("reactor.core.publisher.Mono<") ||
                typeText == "reactor.core.publisher.Mono" ||
                typeText.startsWith("org.reactivestreams.Publisher<") ||
                typeText == "org.reactivestreams.Publisher" ||
                typeText.startsWith("java.util.concurrent.Flow.Publisher<") ||
                typeText == "java.util.concurrent.Flow.Publisher"
    }
}
