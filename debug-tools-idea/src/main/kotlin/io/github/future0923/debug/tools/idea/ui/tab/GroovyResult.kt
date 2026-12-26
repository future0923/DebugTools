package io.github.future0923.debug.tools.idea.ui.tab

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.enums.PrintResultType
import io.github.future0923.debug.tools.common.enums.ResultClassType

/**
 * @author future0923
 */
class GroovyResult(
    project: Project,
    printResult: String?,
    connectionId: String?,
    offsetPath: String?,
    resultClassType: ResultClassType,
    onResultViewed: ((PrintResultType, String) -> Unit)? = null,
) : ResultTabbedPane(project, printResult, connectionId, offsetPath, null, resultClassType, onResultViewed) {

    override fun debugTab(): Boolean = true
}
