package io.github.future0923.debug.tools.idea.listener.data.impl

import io.github.future0923.debug.tools.idea.listener.data.BaseDataListener
import io.github.future0923.debug.tools.idea.listener.data.event.DeployFileDataEvent
import io.github.future0923.debug.tools.idea.ui.dialog.HotDeployDialogWrapper

/**
 * @author future0923
 */
open class ResetListener(
    private val dialog: HotDeployDialogWrapper,
) : BaseDataListener<DeployFileDataEvent>() {

    override fun onEvent(event: DeployFileDataEvent) {
        if (DeployFileDataEvent.DeployFileType.Reset != event.fileType) {
            return
        }
        dialog.reset()
    }
}
