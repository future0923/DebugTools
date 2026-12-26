package io.github.future0923.debug.tools.idea.ui.button

import java.awt.Dimension
import javax.swing.BorderFactory
import javax.swing.JButton

/**
 * @author future0923
 */
abstract class AbstractButton : JButton() {
    init {
        preferredSize = Dimension(22, 22)
        isContentAreaFilled = false
        border = BorderFactory.createEmptyBorder()
    }
}
