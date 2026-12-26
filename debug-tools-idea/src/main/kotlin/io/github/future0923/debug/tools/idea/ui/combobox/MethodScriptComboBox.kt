package io.github.future0923.debug.tools.idea.ui.combobox

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.*
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import io.github.future0923.debug.tools.idea.ui.dialog.JavaEditorDialogWrapper
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import java.io.File
import javax.swing.JComponent

/**
 * MethodAround 下拉框 + 工具栏
 *
 * 设计原则：
 * 1. 明确区分 null / "" / 具体值
 *    - null  : 没有恢复偏好
 *    - ""    : 明确选择空项
 *    - "xxx" : 明确选择具体项
 * 2. 用户触发选择变化，必须同步更新 preferredSelection
 * 3. 程序内部刷新 model / 恢复选中时，不允许反向污染 preferredSelection
 * 4. UI 行为和状态恢复逻辑解耦
 */
class MethodScriptComboBox constructor(
    private val project: Project,
    width: Int = -1,
) : ComboBox<String>(width), LocalizableUi {

    private val settingState: DebugToolsGlobalSettingState = DebugToolsGlobalSettingState.getInstance()

    /**
     * 恢复偏好：
     * - null 表示没有指定恢复目标
     * - "" 表示恢复到空项
     * - 其他字符串表示恢复到对应项
     */
    private var preferredSelection: String? = null

    /**
     * 标记当前是否为程序内部更新，避免 selectedItem 变更时污染 preferredSelection。
     */
    @Volatile
    private var programmaticUpdate: Boolean = false

    private val reloadAction = ReloadAction()
    private val detailAction = DetailAction()
    private val deleteAction = DeleteAction()
    private val addAction = AddAction()
    private val userSelectionListeners = mutableListOf<() -> Unit>()

    val toolbarComponent: JComponent = createToolbar()

    init {
        initSelectionListener()
        reloadAsync(notifyOnSuccess = false)
    }

    private fun initSelectionListener() {
        addActionListener {
            if (!programmaticUpdate) {
                preferredSelection = selectedItem as? String
                userSelectionListeners.forEach { it() }
            }
            refreshToolbar()
        }
    }

    /**
     * 只监听用户主动切换，程序恢复选中项时不会触发外部持久化。
     */
    fun addUserSelectionListener(listener: () -> Unit) {
        userSelectionListeners.add(listener)
    }

    private fun createToolbar(): JComponent {
        return ActionManager.getInstance()
            .createActionToolbar(
                "MethodAroundToolbar",
                DefaultActionGroup(
                    addAction,
                    detailAction,
                    deleteAction,
                    Separator.create(),
                    reloadAction
                ),
                true
            )
            .apply {
                targetComponent = this@MethodScriptComboBox
                component.border = JBUI.Borders.emptyLeft(4)
            }
            .component
    }

    /**
     * 异步从项目目录重新加载 method around 文件。
     */
    fun reloadAsync(notifyOnSuccess: Boolean = false) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val files = loadMethodAroundFiles()

            ApplicationManager.getApplication().invokeLater(
                {
                    if (project.isDisposed) {
                        return@invokeLater
                    }

                    replaceStateFromFiles(files)
                    refreshFromState()

                    if (notifyOnSuccess) {
                        DebugToolsNotifierUtil.notifyInfo(
                            project,
                            DebugToolsBundle.message("reload.successful")
                        )
                    }
                },
                ModalityState.any()
            )
        }
    }

    /**
     * 从当前项目 method around 目录中读取文件。
     */
    private fun loadMethodAroundFiles(): List<File> {
        val basePath = project.basePath.orEmpty()
        if (basePath.isBlank()) {
            return emptyList()
        }

        val methodAroundDir = basePath + IdeaPluginProjectConstants.METHOD_AROUND_DIR
        return FileUtil.loopFiles(methodAroundDir)
    }

    /**
     * 用磁盘文件全量替换 settingState 中的映射。
     */
    private fun replaceStateFromFiles(files: List<File>) {
        settingState.methodAroundMap.clear()
        files.forEach { file ->
            settingState.methodAroundMap[FileUtil.mainName(file)] = file.absolutePath
        }
    }

    /**
     * 从 settingState 刷新下拉框。
     *
     * 恢复顺序：
     * 1. preferredSelection（如果外部明确指定过，或用户最近明确选择过）
     * 2. 当前 selectedItem
     * 3. 默认空项
     */
    fun refreshFromState() {
        val targetSelection = preferredSelection ?: (selectedItem as? String)

        runProgrammaticUpdate {
            removeAllItems()
            addItem("")

            settingState.methodAroundMap.keys
                .sorted()
                .forEach(::addItem)

            restoreSelection(targetSelection)
        }

        refreshToolbar()
    }

    /**
     * 外部设置“希望选中的项”。
     *
     * 语义：
     * - null  : 清空恢复偏好，按当前逻辑自行决定
     * - ""    : 明确希望恢复到空项
     * - 其他值: 明确希望恢复到对应值
     */
    fun setPreferredSelection(identity: String?) {
        preferredSelection = identity

        runProgrammaticUpdate {
            restoreSelection(identity)
        }

        refreshToolbar()
    }

    /**
     * 恢复指定选中项。
     *
     * 规则：
     * - null -> 选空项
     * - ""   -> 选空项
     * - 命中具体项 -> 选中对应项
     * - 未命中 -> 选空项
     */
    private fun restoreSelection(identity: String?) {
        if (identity == null || identity == "") {
            selectedItem = ""
            return
        }

        for (i in 0 until itemCount) {
            if (StrUtil.equals(identity, getItemAt(i))) {
                selectedItem = identity
                return
            }
        }

        selectedItem = ""
    }

    /**
     * 删除当前选中的脚本。
     */
    fun deleteSelected() {
        val selected = selectedItem as? String
        if (selected.isNullOrBlank()) {
            return
        }

        val filePath = settingState.methodAroundMap.remove(selected)
        if (StrUtil.isNotBlank(filePath) && FileUtil.exist(filePath)) {
            FileUtil.del(filePath)
        }

        if (StrUtil.equals(selected, preferredSelection)) {
            preferredSelection = ""
        }

        refreshFromState()
    }

    /**
     * 打开当前选中项详情。
     */
    fun openSelectedDetail() {
        val selected = selectedItem as? String ?: ""
        JavaEditorDialogWrapper(project, this, selected).show()
    }

    /**
     * 打开新增对话框。
     */
    fun openAddDialog() {
        JavaEditorDialogWrapper(project, this, "").show()
    }

    /**
     * 是否存在有效选择（非空项）。
     */
    fun hasEffectiveSelection(): Boolean {
        return !(selectedItem as? String).isNullOrBlank()
    }

    /**
     * 当前是否明确选择了空项。
     */
    fun isBlankSelection(): Boolean {
        return (selectedItem as? String) == ""
    }

    /**
     * 获取当前选择值。
     * 返回 null 表示当前没有合法项；返回 "" 表示明确选中空项。
     */
    fun getCurrentSelection(): String? {
        return selectedItem as? String
    }

    /**
     * 刷新多语言文本。
     */
    override fun refreshBundle() {
        reloadAction.templatePresentation.text = DebugToolsBundle.message("action.reload")
        reloadAction.templatePresentation.description = DebugToolsBundle.message("action.reload")

        detailAction.templatePresentation.text = DebugToolsBundle.message("action.detail")
        detailAction.templatePresentation.description = DebugToolsBundle.message("action.detail")

        deleteAction.templatePresentation.text = DebugToolsBundle.message("action.delete")
        deleteAction.templatePresentation.description = DebugToolsBundle.message("action.delete")

        addAction.templatePresentation.text = DebugToolsBundle.message("action.add")
        addAction.templatePresentation.description = DebugToolsBundle.message("action.add")

        refreshToolbar()
        repaint()
    }

    private fun refreshToolbar() {
        toolbarComponent.revalidate()
        toolbarComponent.repaint()
    }

    private inline fun runProgrammaticUpdate(block: () -> Unit) {
        programmaticUpdate = true
        try {
            block()
        } finally {
            programmaticUpdate = false
        }
    }

    private inner class ReloadAction : AnAction(
        DebugToolsBundle.message("action.reload"),
        DebugToolsBundle.message("action.reload"),
        AllIcons.Actions.Refresh
    ) {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun actionPerformed(e: AnActionEvent) {
            reloadAsync(notifyOnSuccess = true)
        }
    }

    private inner class DetailAction : AnAction(
        DebugToolsBundle.message("action.detail"),
        DebugToolsBundle.message("action.detail"),
        AllIcons.Actions.Edit
    ) {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = hasEffectiveSelection()
        }

        override fun actionPerformed(e: AnActionEvent) {
            openSelectedDetail()
        }
    }

    private inner class DeleteAction : AnAction(
        DebugToolsBundle.message("action.delete"),
        DebugToolsBundle.message("action.delete"),
        AllIcons.General.Remove
    ) {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = hasEffectiveSelection()
        }

        override fun actionPerformed(e: AnActionEvent) {
            deleteSelected()
        }
    }

    private inner class AddAction : AnAction(
        DebugToolsBundle.message("action.add"),
        DebugToolsBundle.message("action.add"),
        AllIcons.General.Add
    ) {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun actionPerformed(e: AnActionEvent) {
            openAddDialog()
        }
    }
}
