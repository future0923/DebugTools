package io.github.future0923.debug.tools.idea.camel

/**
 * @author future0923
 */
class ToggleCamelCaseAction : ConvertCaseAction(
    "action.convert.toggle",
    object : BaseEditorActionHandler() {
        override fun useCamelCase(): Boolean = true

        override fun useLowerSnakeCase(): Boolean = true

        override fun usePascalCase(): Boolean = true

        override fun useUpperSnakeCase(): Boolean = true

        override fun useKebabCase(): Boolean = true
    },
    setDescription = false,
)
