package io.github.future0923.debug.tools.idea.listener.data.impl

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.listener.data.BaseDataListener
import io.github.future0923.debug.tools.idea.listener.data.event.DeployFileDataEvent
import io.github.future0923.debug.tools.idea.ui.dialog.HotDeployDialogWrapper
import io.github.future0923.debug.tools.idea.utils.VirtualFileUtil

/**
 * @author future0923
 */
open class AddListener(
    private val project: Project?,
    private val dialog: HotDeployDialogWrapper,
) : BaseDataListener<DeployFileDataEvent>() {

    override fun onEvent(event: DeployFileDataEvent) {
        if (DeployFileDataEvent.DeployFileType.Add != event.fileType) {
            return
        }
        ApplicationManager.getApplication().invokeLater {
            val descriptor = FileChooserDescriptor(true, false, false, false, false, true)
            val basePath = project?.basePath
            val initialDirectory = VirtualFileUtil.getVirtualFileByPath(basePath)
            val chosenFiles = FileChooser.chooseFiles(descriptor, project, initialDirectory)
            for (file in chosenFiles) {
                if ("java" != file.extension) {
                    continue
                }
                dialog.addDeployFile(file.path)
            }
        }
    }
}
