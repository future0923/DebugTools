package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.vfs.VirtualFile

/**
 * 统一封装 action 中的文档保存，避免 EDT 上直接访问 FileDocumentManager 触发读访问断言。
 */
object DebugToolsDocumentUtil {

    fun saveDocumentSafely(file: VirtualFile) {
        DebugToolsPlatformCompat.runWriteIntentReadAction {
            FileDocumentManager.getInstance().getDocument(file)?.let { document ->
                FileDocumentManager.getInstance().saveDocument(document)
            }
        }
    }
}
