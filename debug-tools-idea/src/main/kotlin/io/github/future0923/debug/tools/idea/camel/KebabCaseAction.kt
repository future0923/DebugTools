package io.github.future0923.debug.tools.idea.camel

/**
 * kebab-case
 *
 * @author future0923
 */
class KebabCaseAction : ConvertCaseAction("action.convert.kebab.case", object : BaseEditorActionHandler() {
    override fun useKebabCase(): Boolean = true
})
