package io.github.future0923.debug.tools.idea.listener.data.event

/**
 * @author future0923
 */
open class DeployFileDataEvent(
    var fileType: DeployFileType,
) : DataEvent() {

    enum class DeployFileType {
        Add,
        Delete,
        Clear,
        Reset,
    }

    companion object {

        fun ofAdd(): DeployFileDataEvent {
            return DeployFileDataEvent(DeployFileType.Add)
        }

        fun ofDelete(): DeployFileDataEvent {
            return DeployFileDataEvent(DeployFileType.Delete)
        }

        fun ofClear(): DeployFileDataEvent {
            return DeployFileDataEvent(DeployFileType.Clear)
        }

        fun ofReset(): DeployFileDataEvent {
            return DeployFileDataEvent(DeployFileType.Reset)
        }
    }
}
