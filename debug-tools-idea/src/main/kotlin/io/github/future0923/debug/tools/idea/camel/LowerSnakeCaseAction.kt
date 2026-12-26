package io.github.future0923.debug.tools.idea.camel

/**
 * snake_case
 *
 * @author future0923
 */
class LowerSnakeCaseAction : ConvertCaseAction("action.convert.lower.snake.case", object : BaseEditorActionHandler() {
    override fun useLowerSnakeCase(): Boolean = true
})
