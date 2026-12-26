package io.github.future0923.debug.tools.idea.ui.dialog

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.hutool.sql.SqlFormatter

/**
 * SQL 内容展示对话框。
 */
class SqlDialogWrapper(
    project: Project?,
    sql: String,
) : ShowDialogWrapper(
    project,
    "Sql Detail",
    SqlFormatter.format(sql),
    "sql",
)
