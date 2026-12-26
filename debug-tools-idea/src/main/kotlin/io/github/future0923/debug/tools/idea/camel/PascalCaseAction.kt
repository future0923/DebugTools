package io.github.future0923.debug.tools.idea.camel

/**
 * CamelCase
 *
 * @author future0923
 */
class PascalCaseAction : ConvertCaseAction("action.convert.pascal.case", object : BaseEditorActionHandler() {
    override fun usePascalCase(): Boolean = true
})
