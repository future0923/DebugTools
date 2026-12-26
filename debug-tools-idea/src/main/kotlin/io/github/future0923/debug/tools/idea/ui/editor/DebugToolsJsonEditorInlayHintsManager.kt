package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.json.psi.JsonProperty
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.EditorCustomElementRenderer
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.openapi.editor.colors.FontPreferences
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.ex.util.EditorUIUtil
import com.intellij.openapi.editor.impl.ComplementaryFontsRegistry
import com.intellij.openapi.editor.impl.FontInfo
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiParameterList
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.ui.JBColor
import io.github.future0923.debug.tools.idea.completion.DebugToolsJsonCompletionContextResolver
import io.github.future0923.debug.tools.idea.completion.DebugToolsJsonDocUtil
import io.github.future0923.debug.tools.idea.completion.DebugToolsJsonPsiTypeResolver
import io.github.future0923.debug.tools.idea.completion.JsonCompletionContext
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Rectangle
import java.awt.font.FontRenderContext

/**
 * 为参数 JSON 的字段行尾展示 Java 类型和 JavaDoc 摘要。
 *
 * PSI 解析放在后台读动作中完成，真正的 inlay 增删回到 UI 线程执行，避免编辑器回调阻塞 EDT。
 */
internal class DebugToolsJsonEditorInlayHintsManager(
    private val project: Project,
    private val editor: EditorEx,
    private val methodPointer: SmartPsiElementPointer<PsiMethod>?,
    initialVisible: Boolean = true,
) : Disposable {

    private val inlays = mutableListOf<Inlay<*>>()
    private var refreshScheduled = false
    private var commitRefreshScheduled = false
    private var disposed = false
    private var visible = initialVisible
    private var boundDocument = editor.document
    private var documentListenerDisposable = Disposer.newDisposable("DebugTools JSON inlay document listener")

    private val documentListener = object : DocumentListener {
        override fun documentChanged(event: DocumentEvent) {
            bindDocument()
            scheduleRefresh()
        }
    }

    init {
        boundDocument.addDocumentListener(documentListener, documentListenerDisposable)
        scheduleRefresh()
    }

    /**
     * 外部替换 Document 后重新绑定监听器并刷新提示。
     */
    fun handleEditorDocumentChanged() {
        bindDocument()
        scheduleRefresh()
    }

    fun setVisible(visible: Boolean) {
        if (this.visible == visible) {
            return
        }
        this.visible = visible
        if (visible) {
            scheduleRefresh()
        } else {
            ApplicationManager.getApplication().invokeLater {
                if (!disposed) {
                    clearInlays()
                }
            }
        }
    }

    private fun bindDocument() {
        val currentDocument = editor.document
        if (boundDocument == currentDocument) {
            return
        }
        // BaseEditor 替换 document 时旧监听器必须随 Disposable 一起释放，避免重复刷新。
        Disposer.dispose(documentListenerDisposable)
        documentListenerDisposable = Disposer.newDisposable("DebugTools JSON inlay document listener")
        boundDocument = currentDocument
        boundDocument.addDocumentListener(documentListener, documentListenerDisposable)
    }

    private fun scheduleRefresh() {
        if (refreshScheduled || disposed || !visible) {
            return
        }
        val document = editor.document
        val psiDocumentManager = PsiDocumentManager.getInstance(project)
        if (!psiDocumentManager.isCommitted(document)) {
            scheduleRefreshAfterCommit(document, psiDocumentManager)
            return
        }
        refreshScheduled = true
        ApplicationManager.getApplication().executeOnPooledThread {
            refreshScheduled = false
            if (!disposed && !project.isDisposed) {
                refresh()
            }
        }
    }

    /**
     * 等待当前 Document 提交后再读 PSI，避免用旧 PSI 偏移给新文本添加错位 inlay。
     */
    private fun scheduleRefreshAfterCommit(
        document: Document,
        psiDocumentManager: PsiDocumentManager,
    ) {
        if (commitRefreshScheduled) {
            return
        }
        commitRefreshScheduled = true
        psiDocumentManager.performForCommittedDocument(document) {
            commitRefreshScheduled = false
            if (!disposed && visible && !project.isDisposed && editor.document == document) {
                scheduleRefresh()
            }
        }
    }

    private fun refresh() {
        if (!visible) {
            return
        }
        val document = editor.document
        val psiDocumentManager = PsiDocumentManager.getInstance(project)
        if (!psiDocumentManager.isCommitted(document)) {
            scheduleRefreshAfterCommit(document, psiDocumentManager)
            return
        }
        val documentModificationStamp = document.modificationStamp
        val hints = DebugToolsReadAction.compute {
            val parameterList = methodPointer?.element?.takeIf { it.isValid }?.parameterList ?: return@compute emptyList()
            val psiFile = psiDocumentManager.getPsiFile(document) ?: return@compute emptyList()

            if (psiFile.name != MainJsonEditor.FILE_NAME) {
                return@compute emptyList()
            }

            PsiTreeUtil.collectElementsOfType(psiFile, JsonProperty::class.java)
                .asSequence()
                .mapNotNull { property -> property.toInlayHint(parameterList, document) }
                .toList()
        }
        ApplicationManager.getApplication().invokeLater {
            if (
                !disposed &&
                visible &&
                !project.isDisposed &&
                editor.document == document &&
                document.modificationStamp == documentModificationStamp
            ) {
                // 只在 document 实例和版本都未变化时应用结果，避免异步刷新覆盖后续编辑。
                clearInlays()
                hints.forEach { hint -> addInlay(hint) }
            }
        }
    }

    private fun JsonProperty.toInlayHint(
        parameterList: PsiParameterList,
        document: Document,
    ): JsonFieldInlayHint? {
        if (!parameterList.isValid) {
            return null
        }
        val target = resolveTargetElement(parameterList) ?: return null
        val hintText = when (target) {
            is PsiParameter -> buildInlayText(
                typeText = target.type.presentableText,
                docText = DebugToolsJsonDocUtil.parameterJavaDocSummary(target),
            )
            is PsiField -> buildInlayText(
                typeText = target.type.presentableText,
                docText = DebugToolsJsonDocUtil.javaDocSummary(target),
            )
            else -> return null
        }
        if (hintText.isBlank()) {
            return null
        }
        val propertyEndOffset = textRange.endOffset
        // PSI 可能仍对应旧提交文本，偏移越界时跳过本轮提示，等待后续刷新。
        if (propertyEndOffset !in 0..document.textLength) {
            return null
        }
        val lineNumber = document.getLineNumber(propertyEndOffset)
        val lineEndOffset = document.getLineEndOffset(lineNumber)
        return JsonFieldInlayHint(lineEndOffset, "  // $hintText")
    }

    private fun buildInlayText(typeText: String, docText: String?): String {
        val normalizedType = typeText.trim()
        val normalizedDoc = docText?.toInlayComment()
        return when {
            normalizedType.isBlank() -> normalizedDoc.orEmpty()
            normalizedDoc.isNullOrBlank() -> "[$normalizedType]"
            else -> "[$normalizedType] $normalizedDoc"
        }
    }

    private fun String.toInlayComment(): String {
        val singleLineText = lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return singleLineText.takeWithEllipsis(MAX_INLAY_COMMENT_LENGTH)
    }

    private fun String.takeWithEllipsis(maxLength: Int): String {
        if (length <= maxLength) {
            return this
        }
        return take(maxLength).trimEnd() + "..."
    }

    private fun JsonProperty.resolveTargetElement(parameterList: PsiParameterList): PsiElement? {
        val anchor = nameElement
        return when (val context = DebugToolsJsonCompletionContextResolver.resolve(anchor)) {
            is JsonCompletionContext.RootObjectKey -> {
                DebugToolsJsonPsiTypeResolver.resolveParameter(parameterList, name)
            }
            is JsonCompletionContext.ContentKey -> {
                if (!DebugToolsJsonCompletionContextResolver.isJsonEntity(context.topLevelProperty)) {
                    return null
                }
                DebugToolsJsonPsiTypeResolver.resolveNestedField(
                    parameterList,
                    context.topLevelProperty.name,
                    context.contentPath + name,
                )
            }
            is JsonCompletionContext.ParameterObjectKey,
            is JsonCompletionContext.ContentValue,
            is JsonCompletionContext.FileContentValue,
            JsonCompletionContext.TypeValue,
            null,
            -> null
        }
    }

    private fun addInlay(hint: JsonFieldInlayHint) {
        editor.inlayModel.addAfterLineEndElement(
            hint.offset,
            true,
            JsonFieldInlayRenderer(hint.text),
        )?.let(inlays::add)
    }

    private fun clearInlays() {
        inlays.forEach { it.dispose() }
        inlays.clear()
    }

    override fun dispose() {
        if (disposed) {
            return
        }
        disposed = true
        Disposer.dispose(documentListenerDisposable)
        clearInlays()
    }

    private data class JsonFieldInlayHint(
        val offset: Int,
        val text: String,
    )

    private class JsonFieldInlayRenderer(
        private val text: String,
    ) : EditorCustomElementRenderer {

        override fun calcWidthInPixels(inlay: Inlay<*>): Int {
            val editor = inlay.editor
            val font = editor.colorsScheme.getFont(EditorFontType.PLAIN)
            return DebugToolsInlayTextPainter.textWidth(
                text = text,
                style = font.style,
                fontPreferences = editor.colorsScheme.fontPreferences,
                fontRenderContext = FontInfo.getFontRenderContext(editor.contentComponent),
            )
        }

        override fun paint(
            inlay: Inlay<*>,
            g: Graphics,
            targetRegion: Rectangle,
            textAttributes: TextAttributes,
        ) {
            val editor = inlay.editor
            val font = editor.colorsScheme.getFont(EditorFontType.PLAIN)
            EditorUIUtil.setupAntialiasing(g)
            g.color = JBColor.GRAY
            DebugToolsInlayTextPainter.drawString(
                text = text,
                g = g,
                x = targetRegion.x,
                baselineY = targetRegion.y + editor.ascent,
                style = font.style,
                fontPreferences = editor.colorsScheme.fontPreferences,
                fontRenderContext = (g as? Graphics2D)?.fontRenderContext
                    ?: FontInfo.getFontRenderContext(editor.contentComponent),
            )
        }
    }

    private companion object {
        const val MAX_INLAY_COMMENT_LENGTH = 48
    }
}

/**
 * 使用 IntelliJ 补充字体绘制 inlay 文本，避免 Windows 上编辑器主字体缺少中文 glyph 时显示方框。
 */
internal object DebugToolsInlayTextPainter {

    fun textWidth(
        text: String,
        style: Int,
        fontPreferences: FontPreferences,
        fontRenderContext: FontRenderContext,
    ): Int {
        var width = 0
        var offset = 0
        while (offset < text.length) {
            val codePoint = text.codePointAt(offset)
            width += fontInfoForCodePoint(codePoint, style, fontPreferences, fontRenderContext).charWidth(codePoint)
            offset += Character.charCount(codePoint)
        }
        return width
    }

    fun drawString(
        text: String,
        g: Graphics,
        x: Int,
        baselineY: Int,
        style: Int,
        fontPreferences: FontPreferences,
        fontRenderContext: FontRenderContext,
    ) {
        var currentX = x
        var offset = 0
        while (offset < text.length) {
            val codePoint = text.codePointAt(offset)
            val fontInfo = fontInfoForCodePoint(codePoint, style, fontPreferences, fontRenderContext)
            g.font = fontInfo.font
            g.drawString(String(Character.toChars(codePoint)), currentX, baselineY)
            currentX += fontInfo.charWidth(codePoint)
            offset += Character.charCount(codePoint)
        }
    }

    fun fontInfoForCodePoint(
        codePoint: Int,
        style: Int,
        fontPreferences: FontPreferences,
        fontRenderContext: FontRenderContext,
    ): FontInfo {
        return ComplementaryFontsRegistry.getFontAbleToDisplay(
            codePoint,
            style,
            fontPreferences,
            fontRenderContext,
        )
    }
}
