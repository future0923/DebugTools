package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.action.TraceMethodGroup
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle

/**
 * Utility class for language-related operations.
 */
object LanguageUtils {

    fun refreshUI(project: Project) {
        refreshActionGroups()
    }

    private fun refreshActionGroups() {
        val actionManager = ActionManager.getInstance()

        val traceMethodAction = actionManager.getAction("DebugToolsTool.TraceMethod")
        if (traceMethodAction is TraceMethodGroup) {
            traceMethodAction.templatePresentation.text = DebugToolsBundle.message("action.trace.method.group")
        }

        actionManager.getAction("DebugToolsTool.QuickDebug")?.templatePresentation?.text =
            DebugToolsBundle.message("action.quick.debug.text")

        actionManager.getAction("DebugToolsTool.ExecuteLast")?.templatePresentation?.text =
            DebugToolsBundle.message("action.execute.last.text")

        actionManager.getAction("DebugToolsTool.ExecuteLastWithDefaultClassLoader")?.templatePresentation?.text =
            DebugToolsBundle.message("action.execute.last.with.default.classloader.text")

        actionManager.getAction("DebugTools.HttpUrl")?.let { httpUrlSearchAction ->
            httpUrlSearchAction.templatePresentation.text = DebugToolsBundle.message("action.search.http.url.text")
            httpUrlSearchAction.templatePresentation.description =
                DebugToolsBundle.message("action.search.http.url.description")
        }

        actionManager.getAction("DebugToolsTool.ToggleCamelCase")?.templatePresentation?.text =
            DebugToolsBundle.message("action.convert.toggle")

        actionManager.getAction("DebugToolsTool.CamelCase")?.let { camelCaseAction ->
            camelCaseAction.templatePresentation.text = DebugToolsBundle.message("action.convert.camel.case")
            camelCaseAction.templatePresentation.description = DebugToolsBundle.message("action.convert.camel.case")
        }

        actionManager.getAction("DebugToolsTool.ToggleCamelCaseAction")?.templatePresentation?.text =
            DebugToolsBundle.message("action.convert.toggle")

        actionManager.getAction("DebugToolsTool.LowerSnakeCase")?.let { lowerSnakeCaseAction ->
            lowerSnakeCaseAction.templatePresentation.text = DebugToolsBundle.message("action.convert.lower.snake.case")
            lowerSnakeCaseAction.templatePresentation.description =
                DebugToolsBundle.message("action.convert.lower.snake.case")
        }

        actionManager.getAction("DebugToolsTool.PascalCase")?.let { pascalCaseAction ->
            pascalCaseAction.templatePresentation.text = DebugToolsBundle.message("action.convert.pascal.case")
            pascalCaseAction.templatePresentation.description = DebugToolsBundle.message("action.convert.pascal.case")
        }

        actionManager.getAction("DebugToolsTool.UpperSnakeCase")?.let { upperSnakeCaseAction ->
            upperSnakeCaseAction.templatePresentation.text = DebugToolsBundle.message("action.convert.upper.snake.case")
            upperSnakeCaseAction.templatePresentation.description =
                DebugToolsBundle.message("action.convert.upper.snake.case")
        }

        actionManager.getAction("DebugToolsTool.KebabCase")?.let { kebabCaseAction ->
            kebabCaseAction.templatePresentation.text = DebugToolsBundle.message("action.convert.kebab.case")
            kebabCaseAction.templatePresentation.description = DebugToolsBundle.message("action.convert.kebab.case")
        }
    }
}
