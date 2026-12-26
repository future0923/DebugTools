package io.github.future0923.debug.tools.idea.camel

/**
 * camelCase
 *
 * @author future0923
 */
class CamelCaseAction : ConvertCaseAction("action.convert.camel.case", object : BaseEditorActionHandler() {
    override fun useCamelCase(): Boolean = true
})
