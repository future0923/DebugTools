package io.github.future0923.debug.tools.idea.ui.tab

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.enums.PrintResultType
import io.github.future0923.debug.tools.common.enums.ResultClassType

/**
 * @author future0923
 */
class RunResult(
    project: Project,
    printResult: String?,
    connectionId: String?,
    offsetPath: String?,
    traceOffsetPath: String?,
    resultClassType: ResultClassType,
    onResultViewed: ((PrintResultType, String) -> Unit)? = null,
) : ResultTabbedPane(project, printResult, connectionId, offsetPath, traceOffsetPath, resultClassType, onResultViewed) {

    override fun jsonTab(): Boolean = true

    override fun debugTab(): Boolean = true

    override fun traceTab(): Boolean = true
}
