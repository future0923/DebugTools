package io.github.future0923.debug.tools.idea.ui.table.autocomplete

import io.github.future0923.debug.tools.idea.ui.table.definition.TableDefinition
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import io.github.future0923.debug.tools.idea.ui.table.panel.TablePanel
import java.util.EventObject

/**
 * @author future0923
 */
abstract class AutoCompletionTablePanel<T : KeyValue>(
    tableDefinition: TableDefinition<T>
) : TablePanel<T>(tableDefinition) {

    override fun onEditCellAt(row: Int, column: Int, event: EventObject?) = Unit
}
