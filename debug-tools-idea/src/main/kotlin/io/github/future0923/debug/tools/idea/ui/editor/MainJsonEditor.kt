package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiParameterList
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.SmartPsiElementPointer
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.GenParamType
import io.github.future0923.debug.tools.idea.utils.DebugToolsJsonElementUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import org.jetbrains.jps.incremental.GlobalContextKey
import java.util.concurrent.atomic.AtomicInteger

/**
 * 快速调试参数 JSON 编辑器。
 *
 * 负责初始化参数模板、异步重建 JSON、绑定 PSI 参数上下文和控制行尾 inlay 提示。
 */
open class MainJsonEditor(
    cacheText: String?,
    val psiParameterList: PsiParameterList?,
    private val currentProject: Project,
    initialInlayHintsVisible: Boolean = true,
) : JsonEditor(currentProject, "") {

    private var inlayHintsManager: DebugToolsJsonEditorInlayHintsManager? = null
    private val methodPointer: SmartPsiElementPointer<PsiMethod>? = createMethodPointer(psiParameterList)
    private val generationVersion = AtomicInteger()
    private var inlayHintsVisible = initialInlayHintsVisible

    init {
        if (StrUtil.isBlank(cacheText)) {
            val settingState = DebugToolsGlobalSettingState.getInstance()
            setText("{}")
            regenerateJsonText(settingState.defaultGenParamType)
        } else {
            setText(cacheText)
        }
    }

    override val editorFileName: String
        get() = FILE_NAME

    /**
     * 根据方法参数和生成策略生成完整 DebugTools 参数 JSON。
     */
    fun generateJsonText(
        psiParameterList: PsiParameterList?,
        genParamType: GenParamType,
    ): String {
        return DebugToolsJsonElementUtil.getJsonText(psiParameterList, genParamType)
    }

    /**
     * 后台读 PSI 生成 JSON，再回到 UI 线程替换文本；版本号用于丢弃过期结果。
     */
    fun regenerateJsonText(type: GenParamType) {
        val currentVersion = generationVersion.incrementAndGet()
        ApplicationManager.getApplication().executeOnPooledThread {
            val generatedText = DebugToolsReadAction.compute {
                if (type == GenParamType.SIMPLE) {
                    DebugToolsJsonElementUtil.getSimpleText(psiParameterList)
                } else {
                    generateJsonText(psiParameterList, type)
                }
            }
            ApplicationManager.getApplication().invokeLater {
                if (!currentProject.isDisposed && currentVersion == generationVersion.get()) {
                    setText(generatedText)
                }
            }
        }
    }

    fun prettyJsonText() {
        setText(DebugToolsJsonUtils.pretty(text))
    }

    fun setInlayHintsVisible(visible: Boolean) {
        inlayHintsVisible = visible
        inlayHintsManager?.setVisible(visible)
    }

    override fun setText(text: String?) {
        super.setText(text)
        inlayHintsManager?.handleEditorDocumentChanged()
    }

    /**
     * 将参数列表放到 editor/psiFile user data 中，供补全、导航和 inlay 复用。
     */
    override fun onEditorCreated(editor: EditorEx) {
        editor.putUserData(DEBUG_POWER_EDIT_CONTENT, psiParameterList)
        inlayHintsManager?.let(Disposer::dispose)
        inlayHintsManager = DebugToolsJsonEditorInlayHintsManager(
            currentProject,
            editor,
            methodPointer,
            inlayHintsVisible,
        )
        // 弹窗等延迟创建 Editor 的场景里，初始文本早于 inlay manager 创建，需要补一次初始刷新。
        inlayHintsManager?.handleEditorDocumentChanged()
    }

    override fun onDocumentCreated(psiFile: PsiFile) {
        psiFile.putUserData(DEBUG_POWER_EDIT_CONTENT, psiParameterList)
    }

    /**
     * 测试中创建底层 Editor，用于断言弹窗编辑器上下文和 inlay 状态。
     */
    internal fun createEditorForTest(): EditorEx = createEditor()

    override fun removeNotify() {
        inlayHintsManager?.let(Disposer::dispose)
        inlayHintsManager = null
        super.removeNotify()
    }

    companion object {
        const val FILE_NAME = "DebugToolsContentEditFile.json"

        val DEBUG_POWER_EDIT_CONTENT: GlobalContextKey<PsiParameterList> =
            GlobalContextKey.create("DebugToolsEditContent")

        /**
         * inlay 异步刷新时源码 PSI 可能已重建，用智能指针重新取得当前有效方法。
         */
        private fun createMethodPointer(parameterList: PsiParameterList?): SmartPsiElementPointer<PsiMethod>? {
            return DebugToolsReadAction.compute {
                val method = parameterList?.parent as? PsiMethod ?: return@compute null
                SmartPointerManager.getInstance(method.project).createSmartPsiElementPointer(method)
            }
        }
    }
}
