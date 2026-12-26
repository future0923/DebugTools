package io.github.future0923.debug.tools.idea.extensions

import com.intellij.openapi.application.PathManager
import com.intellij.openapi.fileEditor.impl.NonProjectFileWritingAccessExtension
import com.intellij.openapi.util.io.FileUtilRt
import com.intellij.openapi.vfs.VirtualFile
import io.github.future0923.debug.tools.base.utils.DebugToolsStringUtils
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants

/**
 * @author future0923
 */
class MakePluginFilesAlwaysEditable : NonProjectFileWritingAccessExtension {

    override fun isWritable(file: VirtualFile): Boolean {
        val parent = FileUtilRt.toSystemIndependentName(file.parent.path)
        if (DebugToolsStringUtils.isBlank(parent)) {
            return false
        }

        val scratchPath = FileUtilRt.toSystemIndependentName(PathManager.getScratchPath()) +
                IdeaPluginProjectConstants.SCRATCH_PATH
        return parent == scratchPath
    }
}
