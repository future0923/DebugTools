package io.github.future0923.debug.tools.idea.listener.data.event

import io.github.future0923.debug.tools.idea.ui.convert.ConvertType

/**
 * @author future0923
 */
open class ConvertDataEvent(
    var convertType: ConvertType,
) : DataEvent()
