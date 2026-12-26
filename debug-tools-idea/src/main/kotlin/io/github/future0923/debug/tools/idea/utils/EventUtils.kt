package io.github.future0923.debug.tools.idea.utils

import java.awt.event.MouseEvent
import javax.swing.SwingUtilities

/**
 * @author future0923
 */
object EventUtils {

    fun isMouseLeftDoubleClickEvent(event: MouseEvent): Boolean =
        SwingUtilities.isLeftMouseButton(event) && event.clickCount == 2
}