package io.github.future0923.debug.tools.idea.extensions

import com.intellij.ide.scratch.RootType
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.util.io.FileUtilRt
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants

/**
 * @author future0923
 */
class ScratchDebugToolsRootType : RootType(
    IdeaPluginProjectConstants.ROOT_TYPE_ID,
    IdeaPluginProjectConstants.ROOT_TYPE_DISPLAY_NAME
) {

    init {
        System.setProperty(
            PathManager.PROPERTY_SCRATCH_PATH + StrUtil.SLASH + IdeaPluginProjectConstants.ROOT_TYPE_ID,
            FileUtilRt.toSystemIndependentName(PathManager.getScratchPath()) +
                    IdeaPluginProjectConstants.SCRATCH_PATH
        )
    }
}
