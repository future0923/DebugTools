package io.github.future0923.debug.tools.idea.listener.data.event

import io.github.future0923.debug.tools.idea.setting.GenParamType

/**
 * @author future0923
 */
open class ExampleDataEvent(
    var type: GenParamType,
) : DataEvent()
