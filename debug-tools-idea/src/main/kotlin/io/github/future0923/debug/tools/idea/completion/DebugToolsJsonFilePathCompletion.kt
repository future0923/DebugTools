package io.github.future0923.debug.tools.idea.completion

import com.intellij.codeInsight.completion.InsertHandler
import com.intellij.codeInsight.completion.InsertionContext
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.icons.AllIcons
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDocumentManager
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.editor.DebugToolsJsonFileContentChooser
import io.github.future0923.debug.tools.idea.utils.VirtualFileUtil

/**
 * 为 file/content 字符串提供“选择文件路径”补全项。
 */
internal object DebugToolsJsonFilePathCompletion {

    /**
     * 测试可替换文件选择器，避免单元测试弹系统窗口。
     */
    internal var filePathProviderForTest: (() -> String?)? = null

    fun lookupString(): String {
        return DebugToolsBundle.message("json.completion.choose.file.path")
    }

    fun lookupElement(): LookupElement {
        return LookupElementBuilder.create(lookupString())
            .withLookupString("file")
            .withLookupString("path")
            .withLookupString("choose file")
            .withIcon(AllIcons.Nodes.Folder)
            .withInsertHandler(FilePathInsertHandler)
    }

    private object FilePathInsertHandler : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            val project = context.project
            val document = context.document
            val editor = context.editor
            val insertionStart = context.startOffset
            val insertionEnd = context.tailOffset

            // lookup 文本只是动作入口，不能留在 JSON 字符串里。
            if (insertionEnd > insertionStart) {
                document.deleteString(insertionStart, insertionEnd)
            }
            editor.caretModel.moveToOffset(insertionStart)
            editor.selectionModel.removeSelection()

            // completion 插入处理器运行在 write action 中，文件选择器必须延后到 write action 之外打开。
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) {
                    return@invokeLater
                }
                val selectedPath = chooseFilePath(project) ?: return@invokeLater
                val psiDocumentManager = PsiDocumentManager.getInstance(project)
                psiDocumentManager.commitDocument(document)
                val contentValue = DebugToolsJsonFileContentChooser.findFileContentValue(
                    project,
                    document,
                    insertionStart,
                ) ?: DebugToolsJsonFileContentChooser.findPropertyStringValue(
                    project,
                    document,
                    insertionStart,
                ) ?: return@invokeLater
                val valueText = DebugToolsJsonFileContentChooser.jsonStringValue(selectedPath)

                WriteCommandAction.runWriteCommandAction(
                    project,
                    DebugToolsBundle.message("json.completion.choose.file.path"),
                    null,
                    {
                        document.replaceString(contentValue.valueRange.startOffset, contentValue.valueRange.endOffset, valueText)
                        editor.caretModel.moveToOffset(contentValue.valueRange.startOffset + valueText.length - 1)
                        psiDocumentManager.commitDocument(document)
                        editor.selectionModel.removeSelection()
                    },
                )
            }
        }
    }

    private fun chooseFilePath(project: Project): String? {
        filePathProviderForTest?.let { return it() }
        val descriptor = FileChooserDescriptor(true, false, false, false, false, false)
        val initialDirectory = VirtualFileUtil.getVirtualFileByPath(project.basePath)
        return FileChooser.chooseFile(descriptor, project, initialDirectory)?.path
    }
}
