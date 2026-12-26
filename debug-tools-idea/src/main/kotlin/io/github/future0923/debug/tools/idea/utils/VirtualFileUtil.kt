package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile

/**
 * VirtualFile 查找辅助方法。
 */
object VirtualFileUtil {

    fun getVirtualFileByPath(path: String?): VirtualFile? =
        path?.let { LocalFileSystem.getInstance().findFileByPath(it) }
}
