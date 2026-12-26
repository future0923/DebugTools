package io.github.future0923.debug.tools.idea.toolwindow.action

import com.intellij.ide.actions.GotoActionBase
import com.intellij.ide.util.gotoByName.ChooseByNameItemProvider
import com.intellij.ide.util.gotoByName.ChooseByNameModel
import com.intellij.ide.util.gotoByName.ChooseByNamePopup
import com.intellij.ide.util.gotoByName.DefaultChooseByNameItemProvider
import com.intellij.navigation.ChooseByNameContributor
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.search.HttpUrlChooseByNamePopup
import io.github.future0923.debug.tools.idea.search.HttpUrlContributor
import io.github.future0923.debug.tools.idea.search.HttpUrlFilteringGotoByModel
import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 搜索http请求
 *
 * @author future0923
 */
class HttpUrlSearchGotoAction : GotoActionBase() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.search.http.url.text")
        templatePresentation.description = DebugToolsBundle.message("action.search.http.url.description")
        templatePresentation.icon = DebugToolsIcons.ToolWindow.Search
    }

    override fun gotoActionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val contributors: Array<ChooseByNameContributor> = arrayOf(HttpUrlContributor())
        val model = HttpUrlFilteringGotoByModel(project, contributors)
        val callback = object : GotoActionCallback<HttpMethod>() {
            override fun elementChosen(popup: ChooseByNamePopup, element: Any) {
                if (element is HttpUrlItem && element.canNavigate()) {
                    element.navigate(true)
                }
            }
        }
        showNavigationPopup(
            e,
            model,
            callback,
            DebugToolsBundle.message("action.search.http.url.matching.pattern"),
            useSelectionFromEditor = true,
            allowMultipleSelection = false,
            itemProvider = DefaultChooseByNameItemProvider(getPsiContext(e)),
        )
    }

    override fun <T> showNavigationPopup(
        e: AnActionEvent,
        model: ChooseByNameModel,
        callback: GotoActionCallback<T>,
        findUsagesTitle: String?,
        useSelectionFromEditor: Boolean,
        allowMultipleSelection: Boolean,
        itemProvider: ChooseByNameItemProvider,
    ) {
        val project = e.getData(CommonDataKeys.PROJECT) ?: return
        val mayRequestOpenInCurrentWindow =
            model.willOpenEditor() && FileEditorManagerEx.getInstanceEx(project).hasSplitOrUndockedWindows()
        val start = getInitialText(useSelectionFromEditor, e)
        showNavigationPopup(
            callback,
            findUsagesTitle,
            HttpUrlChooseByNamePopup.createPopup(
                project,
                model,
                itemProvider,
                start.first,
                mayRequestOpenInCurrentWindow,
                start.second,
            ),
            allowMultipleSelection,
        )
    }
}