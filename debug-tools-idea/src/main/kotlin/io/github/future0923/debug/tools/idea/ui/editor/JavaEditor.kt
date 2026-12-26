package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.ide.highlighter.HighlighterFactory
import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiParameterList
import com.intellij.ui.EditorTextField
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import org.jetbrains.jps.incremental.GlobalContextKey

/**
 * 用于 Method Around 等场景的 Java 代码编辑器。
 */
class JavaEditor(
    project: Project,
) : EditorTextField("", project, fileType) {

    init {
        document = createDocument("")
        addSettingsProvider { editor ->
            editor.setHorizontalScrollbarVisible(true)
            editor.setVerticalScrollbarVisible(true)
        }
    }

    override fun createEditor(): EditorEx {
        val editor = super.createEditor()
        editor.setHighlighter(HighlighterFactory.createHighlighter(project, JavaFileType.INSTANCE))
        editor.setEmbeddedIntoDialogWrapper(true)
        editor.setOneLineMode(false)
        return editor
    }

    protected fun createDocument(initText: String): Document {
        return DebugToolsReadAction.compute {
            // 创建临时 Java PSI 文件以获得语法高亮和基础编辑能力。
            val psiFile = PsiFileFactory.getInstance(project)
                .createFileFromText(FILE_NAME, fileType, initText, System.currentTimeMillis(), true, false)
            requireNotNull(PsiDocumentManager.getInstance(project).getDocument(psiFile)) {
                "Cannot create document for file: $FILE_NAME"
            }
        }
    }

    companion object {
        const val FILE_NAME = "DebugToolsJavaFile.java"
        val DEBUG_POWER_EDIT_CONTENT: GlobalContextKey<PsiParameterList> =
            GlobalContextKey.create("DebugToolsJavaFile")
        private val fileType: FileType = JavaFileType.INSTANCE
    }
}
