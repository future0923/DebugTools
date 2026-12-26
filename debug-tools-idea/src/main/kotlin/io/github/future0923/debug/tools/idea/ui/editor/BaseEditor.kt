package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.json.psi.JsonArray
import com.intellij.json.psi.JsonObject
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.*
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.ui.EditorTextField
import com.intellij.util.LocalTimeCounter
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.border.Border

/**
 * DebugTools 内嵌代码编辑器基类。
 *
 * 使用临时 PSI 文件创建 Document，以获得语法高亮、补全和 PSI 导航能力。
 */
abstract class BaseEditor(
    project: Project? = null,
    fileType: FileType,
    text: String? = null,
) : EditorTextField(
    text?.let { EditorFactory.getInstance().createDocument(StringUtil.convertLineSeparators(it)) },
    project,
    fileType,
    false,
    false
) {

    private var virtualFile: VirtualFile? = null
    // 追踪手动添加的折叠区域及所属 editor；editor 切换时直接丢弃旧区域，避免跨 editor 调 removeFoldRegion
    private val jsonFoldRegions = mutableSetOf<FoldRegion>()
    private var foldRegionOwner: EditorEx? = null
    private var jsonFoldDocument: Document? = null
    private var jsonFoldDocumentListenerDisposable: Disposable? = null
    private val jsonFoldRebuildVersion = AtomicInteger()
    protected var editorEx: EditorEx? = null
        private set

    protected abstract val editorFileName: String

    /**
     * 子类可覆盖编辑器显示设置，默认按多行代码编辑器处理。
     */
    protected open fun configureSettings(settings: EditorSettings) {
        settings.isFoldingOutlineShown = true
        settings.isLineNumbersShown = true
        settings.isIndentGuidesShown = true
    }

    protected open fun onEditorCreated(editor: EditorEx) = Unit

    protected open fun onDocumentCreated(psiFile: PsiFile) = Unit

    protected open fun configureEditor(editor: EditorEx) {
        configureEditorMode(editor)
        configureSettings(editor.settings)
        editor.setHorizontalScrollbarVisible(true)
        editor.setVerticalScrollbarVisible(true)
    }

    override fun createEditor(): EditorEx {
        val editor = super.createEditor()
        editorEx = editor
        refreshEditorContext()
        onEditorCreated(editor)
        moveToTop()
        return editor
    }

    /**
     * 创建绑定临时 PSI 文件的 Document。
     */
    override fun createDocument(): Document {
        return createPsiDocument("", fileType)
    }

    override fun setFileType(fileType: FileType) {
        setNewDocumentAndFileType(fileType, createPsiDocument(text, fileType))
    }

    open fun setText(text: String?, fileType: FileType) {
        super.setFileType(fileType)
        document = createPsiDocument(text, fileType)
        refreshEditorContext()
        WriteCommandAction.runWriteCommandAction(project) {
            moveToTop()
        }
    }

    override fun setBorder(border: Border?) {
        super.setBorder(JBUI.Borders.empty())
    }

    override fun repaint(tm: Long, x: Int, y: Int, width: Int, height: Int) {
        super.repaint(tm, x, y, width, height)
        (editor as? EditorEx)?.let(::configureEditorMode)
    }

    private fun createPsiDocument(text: String?, fileType: FileType): Document {
        return DebugToolsReadAction.compute {
            // 通过 PsiFileFactory 创建虚拟文件，后续 editor.setFile 才能绑定文件类型上下文。
            val psiFile = PsiFileFactory.getInstance(project).createFileFromText(
                editorFileName,
                fileType,
                text.orEmpty(),
                LocalTimeCounter.currentTime(),
                true,
                false
            )
            onDocumentCreated(psiFile)
            virtualFile = psiFile.virtualFile
            requireNotNull(PsiDocumentManager.getInstance(project).getDocument(psiFile)) {
                "Cannot create document for file: $editorFileName"
            }
        }
    }

    /**
     * 替换 Document 后同步更新现有 Editor 的虚拟文件上下文，保持 IDE 原生高亮和折叠可用。
     *
     * 2026.1 中 setFile 触发 reinitSettings，其内部 EditorThreading.run 可能异步重置折叠状态，
     * 因此折叠区域重建通过 invokeLater 延迟到平台异步操作之后执行。
     */
    private fun refreshEditorContext() {
        val editor = editorEx ?: return
        virtualFile?.let(editor::setFile)
        configureEditor(editor)
        bindJsonFoldDocumentListener(editor)
        scheduleJsonFoldRegionRebuild(editor)
        // 再延迟一次，覆盖 2026.1 中 reinitSettings 异步清除折叠区域的情况
        ApplicationManager.getApplication().invokeLater {
            if (!editor.isDisposed && project?.isDisposed != true) {
                scheduleJsonFoldRegionRebuild(editor)
            }
        }
    }

    /**
     * 嵌入式 JSON 编辑器里平台折叠构建器可能不会自动生成区域，这里按 JSON 容器补齐对象和数组折叠。
     *
     * Document 替换或用户编辑后重新绑定监听器，保证手动折叠区域跟随当前文本生命周期。
     */
    private fun bindJsonFoldDocumentListener(editor: EditorEx) {
        if (!isJsonFoldEditor()) {
            disposeJsonFoldDocumentListener()
            clearJsonFoldRegionsInBatch(editor)
            return
        }
        val document = editor.document
        if (jsonFoldDocument === document) {
            return
        }
        disposeJsonFoldDocumentListener()
        jsonFoldDocument = document
        val listenerDisposable = Disposer.newDisposable("DebugTools JSON fold document listener")
        jsonFoldDocumentListenerDisposable = listenerDisposable
        document.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                scheduleJsonFoldRegionRebuild(editor)
            }
        }, listenerDisposable)
    }

    private fun disposeJsonFoldDocumentListener() {
        jsonFoldDocumentListenerDisposable?.let(Disposer::dispose)
        jsonFoldDocumentListenerDisposable = null
        jsonFoldDocument = null
    }

    /**
     * 异步计算 JSON 容器范围，再回到 UI 线程应用折叠，避免在 EDT 上遍历 PSI。
     */
    private fun scheduleJsonFoldRegionRebuild(editor: EditorEx) {
        val currentProject = project ?: return
        if (!isJsonFoldEditor()) {
            clearJsonFoldRegionsInBatch(editor)
            return
        }
        val document = editor.document
        val rebuildVersion = jsonFoldRebuildVersion.incrementAndGet()
        val psiDocumentManager = PsiDocumentManager.getInstance(currentProject)
        if (!psiDocumentManager.isCommitted(document)) {
            psiDocumentManager.performForCommittedDocument(document) {
                if (!editor.isDisposed && editor.document === document && rebuildVersion == jsonFoldRebuildVersion.get()) {
                    scheduleJsonFoldRegionRebuild(editor)
                }
            }
            return
        }
        val documentModificationStamp = document.modificationStamp
        ApplicationManager.getApplication().executeOnPooledThread {
            val ranges = collectJsonFoldRanges(currentProject, document)
            ApplicationManager.getApplication().invokeLater {
                if (
                    !editor.isDisposed &&
                    !currentProject.isDisposed &&
                    editor.document === document &&
                    document.modificationStamp == documentModificationStamp &&
                    rebuildVersion == jsonFoldRebuildVersion.get()
                ) {
                    applyJsonFoldRegions(editor, ranges)
                }
            }
        }
    }

    private fun collectJsonFoldRanges(currentProject: Project, document: Document): List<TextRange> {
        return DebugToolsReadAction.compute {
            val psiFile = PsiDocumentManager.getInstance(currentProject).getPsiFile(document)
            if (psiFile == null || psiFile.fileType != JsonEditor.JSON_FILE_TYPE) {
                return@compute emptyList()
            }
            val objects = PsiTreeUtil.collectElementsOfType(psiFile, JsonObject::class.java)
            val arrays = PsiTreeUtil.collectElementsOfType(psiFile, JsonArray::class.java)
            (objects + arrays).mapNotNull { element ->
                val range = element.textRange ?: return@mapNotNull null
                if (range.startOffset !in 0..document.textLength ||
                    range.endOffset !in 0..document.textLength
                ) return@mapNotNull null
                if (document.getLineNumber(range.startOffset) == document.getLineNumber(range.endOffset)) {
                    return@mapNotNull null
                }
                range
            }
        }
    }

    /**
     * PSI 遍历在 runBatchFoldingOperation 外部完成，避免 2026.1 中折叠锁与 PSI 读锁的冲突。
     */
    private fun applyJsonFoldRegions(editor: EditorEx, ranges: List<TextRange>) {
        editor.foldingModel.runBatchFoldingOperation {
            clearJsonFoldRegions(editor)
            // 添加新区域
            ranges.forEach { range ->
                editor.foldingModel.addFoldRegion(range.startOffset, range.endOffset, "...")
                    ?.let(jsonFoldRegions::add)
            }
            foldRegionOwner = editor
        }
    }

    private fun clearJsonFoldRegions(editor: EditorEx) {
        // 同一 editor 才清理旧区域；跨 editor 时旧区域随旧 editor 释放，直接丢弃引用即可
        if (foldRegionOwner === editor) {
            jsonFoldRegions.removeIf { region ->
                if (region.isValid) editor.foldingModel.removeFoldRegion(region)
                true
            }
        } else {
            jsonFoldRegions.clear()
        }
    }

    private fun clearJsonFoldRegionsInBatch(editor: EditorEx) {
        editor.foldingModel.runBatchFoldingOperation {
            clearJsonFoldRegions(editor)
        }
    }

    private fun isJsonFoldEditor(): Boolean {
        return editorFileName == JsonEditor.FILE_NAME || editorFileName == MainJsonEditor.FILE_NAME
    }

    private fun configureEditorMode(editor: EditorEx) {
        editor.setOneLineMode(false)
        editor.setColorsScheme(editor.createBoundColorSchemeDelegate(null))
        editor.settings.isCaretRowShown = false
    }

    protected fun moveToTop() {
        editorEx?.let { editor ->
            // 新版平台要求 editor model 交互处于读/写意图读上下文中。
            DebugToolsPlatformCompat.runWriteIntentReadAction {
                val position = LogicalPosition(0, 0)
                editor.caretModel.moveToLogicalPosition(position)
                editor.scrollingModel.scrollTo(position, ScrollType.CENTER)
            }
        }
    }

    override fun removeNotify() {
        disposeJsonFoldDocumentListener()
        editorEx?.let(::clearJsonFoldRegionsInBatch)
        super.removeNotify()
    }
}
