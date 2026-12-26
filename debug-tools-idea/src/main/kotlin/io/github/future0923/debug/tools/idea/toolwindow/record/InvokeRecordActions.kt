package io.github.future0923.debug.tools.idea.toolwindow.record

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.base.utils.DebugToolsDigestUtil
import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.protocal.packet.request.RunTargetMethodRequestPacket
import io.github.future0923.debug.tools.idea.action.ConnectionActionSelector
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.RunStatus
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.ui.button.AbstractButton
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import java.util.UUID
import javax.swing.JTree

internal class LocateInvokeRecordButton(
    action: (() -> Unit)? = null,
) : AbstractButton() {
    init {
        icon = AllIcons.General.Locate
        toolTipText = DebugToolsBundle.message("toolwindow.record.action.locate")
        action?.let {
            addActionListener { it() }
        }
    }
}

internal class RerunInvokeRecordButton(
    action: (() -> Unit)? = null,
) : AbstractButton() {
    init {
        icon = AllIcons.Actions.Restart
        toolTipText = DebugToolsBundle.message("toolwindow.record.action.rerun")
        action?.let {
            addActionListener { it() }
        }
    }
}

internal class FillInvokeRecordRequestButton(
    action: (() -> Unit)? = null,
) : AbstractButton() {
    init {
        icon = AllIcons.Actions.Edit
        toolTipText = DebugToolsBundle.message("toolwindow.record.action.fill.request")
        action?.let {
            addActionListener { it() }
        }
    }
}

internal class MoreInvokeRecordButton(
    private val actionGroup: MoreInvokeRecordActions = MoreInvokeRecordActions(
        ShowInvokeRecordResultMenuAction {},
        DeleteInvokeRecordMenuAction {},
    ),
) : AbstractButton() {
    init {
        icon = AllIcons.Actions.More
        toolTipText = DebugToolsBundle.message("action.more")
        actionGroup.templatePresentation.icon = AllIcons.Actions.More
        addActionListener {
            val popupMenu = ActionManager.getInstance().createActionPopupMenu(
                "DebugToolsInvokeRecordTableMorePopup",
                actionGroup
            )
            popupMenu.component.show(this, 0, height)
        }
    }
}

/**
 * 列表中低频操作收进更多菜单，保持操作列和 IntelliJ 列表工具按钮一样克制。
 */
internal class MoreInvokeRecordActions(
    vararg actions: AnAction,
) : DefaultActionGroup(
    DebugToolsBundle.message("action.more"),
    true,
) {
    val childActionsForTest: List<AnAction> = actions.toList()

    init {
        templatePresentation.description = DebugToolsBundle.message("action.more")
        templatePresentation.icon = AllIcons.Actions.More
        actions.forEach(::add)
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class ShowInvokeRecordResultMenuAction(
    private val onShowResult: () -> Unit,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.show.result"),
    DebugToolsBundle.message("toolwindow.record.action.show.result"),
    AllIcons.Actions.Preview,
) {
    override fun actionPerformed(e: AnActionEvent) = onShowResult()

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class DeleteInvokeRecordMenuAction(
    private val onDelete: () -> Unit,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.delete"),
    DebugToolsBundle.message("toolwindow.record.action.delete"),
    DebugToolsIcons.Action.Remove,
) {
    override fun actionPerformed(e: AnActionEvent) = onDelete()

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class ToggleInvokeRecordViewAction(
    private val onToggle: () -> Unit,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.toggle.tree"),
    DebugToolsBundle.message("toolwindow.record.action.toggle.tree"),
    DebugToolsIcons.Action.Convert,
) {
    override fun actionPerformed(e: AnActionEvent) = onToggle()

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class RefreshInvokeRecordAction(
    private val onRefresh: () -> Unit,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.refresh"),
    DebugToolsBundle.message("toolwindow.record.action.refresh"),
    AllIcons.Actions.Refresh,
) {
    override fun actionPerformed(e: AnActionEvent) = onRefresh()

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class ClearInvokeRecordAction : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.clear"),
    DebugToolsBundle.message("toolwindow.record.action.clear"),
    DebugToolsIcons.Action.Remove,
) {
    override fun actionPerformed(e: AnActionEvent) {
        val panel = INVOKE_RECORD_PANEL_DATA_KEY.getData(e.dataContext) ?: return
        panel.clearAllRecords()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class CloseInvokeRecordDetailAction(
    private val onClose: () -> Unit,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.close.detail"),
    DebugToolsBundle.message("toolwindow.record.action.close.detail"),
    AllIcons.Actions.Close,
) {
    override fun actionPerformed(e: AnActionEvent) = onClose()

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class LocateInvokeRecordSourceAction(
    private val project: Project,
    private val tree: JTree,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.locate"),
    DebugToolsBundle.message("toolwindow.record.action.locate"),
    AllIcons.General.Locate,
) {

    override fun actionPerformed(e: AnActionEvent) {
        locate(selectedRecord(tree))
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = selectedRecord(tree) != null
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    private fun locate(record: InvokeRecordDTO?) = record?.let { locateInvokeRecord(project, it) }
}

internal class RerunInvokeRecordAction(
    private val project: Project,
    private val tree: JTree,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.rerun"),
    DebugToolsBundle.message("toolwindow.record.action.rerun"),
    AllIcons.Actions.Restart,
) {

    override fun actionPerformed(e: AnActionEvent) {
        selectedRecord(tree)?.let { rerunInvokeRecord(project, it, e.dataContext) }
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = selectedRecord(tree) != null
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class FillInvokeRecordRequestAction(
    private val tree: JTree,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.fill.request"),
    DebugToolsBundle.message("toolwindow.record.action.fill.request"),
    AllIcons.Actions.Edit,
) {

    override fun actionPerformed(e: AnActionEvent) {
        val panel = tree.getClientProperty(INVOKE_RECORD_PANEL_PROPERTY) as? InvokeRecordPanel ?: return
        selectedRecord(tree)?.let { panel.fillRecordRequestInDetail(it) }
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = selectedRecord(tree) != null
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class ShowInvokeRecordResultAction(
    private val tree: JTree,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.show.result"),
    DebugToolsBundle.message("toolwindow.record.action.show.result"),
    AllIcons.Actions.Preview,
) {

    override fun actionPerformed(e: AnActionEvent) {
        val panel = tree.getClientProperty(INVOKE_RECORD_PANEL_PROPERTY) as? InvokeRecordPanel ?: return
        selectedRecord(tree)?.let(panel::showRecordResult)
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = selectedRecord(tree) != null
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal class DeleteInvokeRecordAction(
    private val project: Project,
    private val tree: JTree,
) : AnAction(
    DebugToolsBundle.message("toolwindow.record.action.delete"),
    DebugToolsBundle.message("toolwindow.record.action.delete"),
    DebugToolsIcons.Action.Remove,
) {

    override fun actionPerformed(e: AnActionEvent) {
        val panel = tree.getClientProperty(INVOKE_RECORD_PANEL_PROPERTY) as? InvokeRecordPanel ?: return
        panel.deleteRecords(selectedRecords(tree))
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = selectedRecords(tree).isNotEmpty()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

internal fun deleteInvokeRecords(project: Project, records: List<InvokeRecordDTO>, onDeleted: (() -> Unit)? = null) {
    if (records.isEmpty()) {
        return
    }
    val confirmed = Messages.showYesNoDialog(
        project,
        deleteConfirmMessage(records),
        DebugToolsBundle.message("toolwindow.record.delete.confirm.title"),
        DebugToolsBundle.message("toolwindow.record.delete.confirm.ok"),
        DebugToolsBundle.message("common.cancel"),
        Messages.getWarningIcon()
    ) == Messages.YES
    if (!confirmed) {
        return
    }
    val identities = records.map { it.identity }.toSet()
    val deletedCount = InvokeRecordStorageService.getInstance(project).deleteRecords { it.identity in identities }
    if (deletedCount > 0) {
        onDeleted?.invoke()
    }
}

internal fun locateInvokeRecord(project: Project, record: InvokeRecordDTO) {
    resolveRecordMethod(project, record) { methodDataContext ->
        val psiMethod = methodDataContext?.psiMethod
        if (psiMethod?.canNavigate() == true) {
            psiMethod.navigate(true)
        } else {
            DebugToolsNotifierUtil.notifyError(
                project,
                DebugToolsBundle.message("toolwindow.record.result.method.not.found")
            )
        }
    }
}

internal fun rerunInvokeRecord(project: Project, record: InvokeRecordDTO) {
    rerunInvokeRecord(project, record, null)
}

internal fun rerunInvokeRecord(project: Project, record: InvokeRecordDTO, dataContext: DataContext?) {
    when (val selection = resolveRerunConnection(ProjectState.getInstance(project), record)) {
        is RerunConnectionSelection.Direct -> rerunInvokeRecord(project, record, selection.connectionId)
        is RerunConnectionSelection.Ambiguous -> {
            if (dataContext == null) {
                DebugToolsActionUtil.showConnectionIdRequired(project)
                return
            }
            ConnectionActionSelector.showConnectionPopup(
                project,
                dataContext,
                selection.connections,
            ) { info ->
                rerunInvokeRecord(project, record, info.connectionId)
            }
        }
        RerunConnectionSelection.None -> DebugToolsActionUtil.showConnectionIdRequired(project)
    }
}

private fun rerunInvokeRecord(project: Project, record: InvokeRecordDTO, connectionId: String) {
    val runDTO = runCatching { record.parseRunDTO() }.getOrElse {
        LOG.warn("Parse invoke record RunDTO failed", it)
        return
    }
    applyRerunConnectionContext(ProjectState.getInstance(project), record, runDTO, connectionId)
    val requestIdentity = DebugToolsDigestUtil.md5(runDTO.toString())
    val recordIdentity = UUID.randomUUID().toString()
    runDTO.identity = requestIdentity
    val startTimeMillis = System.currentTimeMillis()
    val rerunRecord = record.copy(
        id = recordIdentity,
        identity = recordIdentity,
        status = RunStatus.RUNNING,
        durationMillis = null,
        startTimeMillis = startTimeMillis,
        endTimeMillis = null,
        resultJson = null,
        resultType = null,
        throwable = null,
    ).apply {
        formatRunDTO(runDTO)
    }
    val recordStorage = InvokeRecordStorageService.getInstance(project)
    recordStorage.registerRequestIdentity(requestIdentity, recordIdentity)
    SocketSendUtils.sendAsync(
        project,
        connectionId,
        RunTargetMethodRequestPacket(runDTO),
        Runnable {
            AppExecutorUtil.getAppExecutorService().execute {
                recordStorage.appendRunning(rerunRecord.apply { this.connectionId = connectionId })
            }
        }
    )
}

internal fun applyRerunConnectionContext(
    projectState: ProjectState,
    record: InvokeRecordDTO,
    runDTO: RunDTO,
    connectionId: String,
) {
    if (record.connectionId == connectionId) {
        return
    }
    // 旧 JVM 的 ClassLoader identity 不能跨 PID 复用，切换连接时必须改用目标连接当前默认值。
    runDTO.classLoader = projectState.getConnectionInfo(connectionId)?.defaultClassLoader
}

internal fun resolveRerunConnection(
    projectState: ProjectState,
    record: InvokeRecordDTO,
): RerunConnectionSelection {
    val recordConnectionId = record.connectionId.trim()
    if (recordConnectionId.isNotEmpty() && projectState.getConnectionInfo(recordConnectionId) != null) {
        return RerunConnectionSelection.Direct(recordConnectionId)
    }

    val applicationName = record.applicationName.trim()
    if (applicationName.isEmpty()) {
        return RerunConnectionSelection.None
    }
    val candidates = projectState.getConnectionInfos().filter { info ->
        DebugToolsAttachUtils.localApplicationNameMatches(info.applicationName, applicationName)
    }
    return when (candidates.size) {
        0 -> RerunConnectionSelection.None
        1 -> RerunConnectionSelection.Direct(candidates.single().connectionId)
        else -> RerunConnectionSelection.Ambiguous(candidates)
    }
}

internal sealed class RerunConnectionSelection {
    data class Direct(val connectionId: String) : RerunConnectionSelection()
    data class Ambiguous(val connections: List<ProjectState.ConnectionInfo>) : RerunConnectionSelection()
    data object None : RerunConnectionSelection()
}

private val LOG: Logger = Logger.getInstance("DebugToolsInvokeRecordPanel")

private fun deleteConfirmMessage(records: List<InvokeRecordDTO>): String {
    if (records.size == 1) {
        return DebugToolsBundle.message("toolwindow.record.delete.confirm.single")
    }
    return DebugToolsBundle.message("toolwindow.record.delete.confirm.multiple", records.size)
}
