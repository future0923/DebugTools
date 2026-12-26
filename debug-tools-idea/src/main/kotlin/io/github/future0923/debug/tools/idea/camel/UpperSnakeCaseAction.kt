package io.github.future0923.debug.tools.idea.camel

/**
 * SNAKE_CASE
 *
 * @author future0923
 */
class UpperSnakeCaseAction : ConvertCaseAction("action.convert.upper.snake.case", object : BaseEditorActionHandler() {
    override fun useUpperSnakeCase(): Boolean = true
})
