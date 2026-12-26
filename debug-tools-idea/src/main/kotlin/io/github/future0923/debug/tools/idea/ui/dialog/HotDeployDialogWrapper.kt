package io.github.future0923.debug.tools.idea.ui.dialog

import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffDialogHints
import com.intellij.diff.DiffManager
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.icons.AllIcons
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.compiler.CompilerManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vcs.FileStatus
import com.intellij.openapi.vcs.VcsException
import com.intellij.openapi.vcs.changes.Change
import com.intellij.openapi.vcs.changes.ChangeListManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileVisitor
import com.intellij.ui.JBColor
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.panels.HorizontalLayout
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.future0923.debug.tools.base.hutool.core.collection.CollUtil
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.common.protocal.packet.request.LocalCompilerHotDeployRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.request.RemoteCompilerHotDeployRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.request.ResourceHotDeployRequestPacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.listener.data.MulticasterEventPublisher
import io.github.future0923.debug.tools.idea.listener.data.impl.AddListener
import io.github.future0923.debug.tools.idea.listener.data.impl.ClearListener
import io.github.future0923.debug.tools.idea.listener.data.impl.DeleteListener
import io.github.future0923.debug.tools.idea.listener.data.impl.ResetListener
import io.github.future0923.debug.tools.idea.toolwindow.DebugToolsToolWindowService
import io.github.future0923.debug.tools.idea.ui.tool.HotDeployToolBar
import io.github.future0923.debug.tools.idea.utils.DebugToolsIdeaClassUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import io.github.future0923.debug.tools.idea.utils.FileChangedService
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.IOException
import java.util.regex.Pattern
import javax.swing.*
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreeCellRenderer

/**
 * @author future0923
 */
class HotDeployDialogWrapper(
    private val project: Project,
    private val connectionId: String,
) : DialogWrapper(project, true, IdeModalityType.MODELESS) {

    val hotUndoShowList: DefaultListModel<String> = DefaultListModel()
    private val fullPathJavaFiles: MutableList<String> = ArrayList()
    private val fullPathResourceFiles: MutableList<String> = ArrayList()
    private val changeTreeModel = HotDeployChangeTreeModel(project.basePath) { count ->
        DebugToolsBundle.message("dialog.hot.deploy.file.count", count)
    }
    private val changeNodeByPath: MutableMap<String, DefaultMutableTreeNode> = HashMap()
    private val changeByPath: MutableMap<String, Change> = HashMap()
    private lateinit var changeTree: Tree
    private lateinit var swingTreeModel: DefaultTreeModel
    private lateinit var deploySummaryLabel: JBLabel
    private var local = true
    private var isJava = true
    private var checkVCS = false

    val hotUndoList: MutableList<String>
        get() = if (isResource) fullPathResourceFiles else fullPathJavaFiles

    val isResource: Boolean
        get() {
            val fileChangedBean = FileChangedService.getInstance(project)
            return fileChangedBean.isSelectResource
        }

    init {
        init()
        title = DebugToolsBundle.message("dialog.title.change.files")
        pack()
    }

    override fun createCenterPanel(): JComponent? {
        val compilerPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
        }
        val compilerButtonGroup = ButtonGroup()
        val localRadio = JRadioButton(DebugToolsBundle.message("dialog.option.local.intellij"))
        localRadio.isSelected = true
        localRadio.addItemListener { local = true }
        val remoteRadio = JRadioButton(DebugToolsBundle.message("dialog.option.remote.attach"))
        remoteRadio.addItemListener { local = false }
        compilerButtonGroup.add(localRadio)
        compilerButtonGroup.add(remoteRadio)
        compilerPanel.add(localRadio)
        compilerPanel.add(remoteRadio)

        val javaRadio = JRadioButton(DebugToolsBundle.message("dialog.option.java"))
        javaRadio.addActionListener {
            if (javaRadio.isSelected) {
                isJava = true
                val fileChangedBean = FileChangedService.getInstance(project)
                fileChangedBean.isSelectResource = false
                fillInJavaFiles()
            }
        }
        val resourceRadio = JRadioButton(DebugToolsBundle.message("dialog.option.resource"))
        resourceRadio.addActionListener {
            if (resourceRadio.isSelected) {
                isJava = false
                val fileChangedBean = FileChangedService.getInstance(project)
                fileChangedBean.isSelectResource = true
                fillInResourceFiles()
            }
        }

        val optPanel = JPanel(FlowLayout(FlowLayout.LEFT, 5, 5))
        val group = ButtonGroup()
        group.add(javaRadio)
        group.add(resourceRadio)
        optPanel.add(javaRadio)
        optPanel.add(resourceRadio)

        val fileChangedBean = FileChangedService.getInstance(project)
        fileChangedBean.isCheckVCS = true
        checkVCS = true
        val vcs = JCheckBox(DebugToolsBundle.message("dialog.option.vcs"))
        vcs.isSelected = true
        vcs.addActionListener {
            checkVCS = vcs.isSelected
            fileChangedBean.isCheckVCS = checkVCS
            fullPathResourceFiles.clear()
            fullPathJavaFiles.clear()
            refreshChangeMap()
            if (isResource) {
                fillInResourceFiles()
            } else {
                fillInJavaFiles()
            }
        }
        val vcsPanel = JPanel(FlowLayout(FlowLayout.LEFT, 5, 5))
        vcsPanel.add(vcs)
        changeTree = createChangeTree()
        val scrollPane = ScrollPaneFactory.createScrollPane(changeTree, true)
        scrollPane.minimumSize = Dimension(760, 420)

        refreshChangeMap()
        if (fileChangedBean.isSelectResource) {
            resourceRadio.isSelected = true
            fillInResourceFiles()
        } else {
            javaRadio.isSelected = true
            fillInJavaFiles()
        }

        val publisher = MulticasterEventPublisher()
        val mainToolBar = HotDeployToolBar(publisher, ::expandAllChangeTree, ::collapseAllChangeTree)
        publisher.addListener(AddListener(project, this))
        publisher.addListener(DeleteListener(this))
        publisher.addListener(ClearListener(this))
        publisher.addListener(ResetListener(this))

        deploySummaryLabel = JBLabel(DebugToolsBundle.message("dialog.hot.deploy.summary", 0))
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.empty(8, 12, 0, 12)
            preferredSize = Dimension(980, 560)
            add(JPanel(BorderLayout()).apply {
                add(mainToolBar, BorderLayout.NORTH)
                add(scrollPane, BorderLayout.CENTER)
                add(deploySummaryLabel, BorderLayout.SOUTH)
            }, BorderLayout.CENTER)
            add(createOptionsPanel(compilerPanel, optPanel, vcsPanel), BorderLayout.EAST)
        }
    }

    /**
     * 顶部选项保持轻量，主体文件区采用 Commit Changes 风格的变更树。
     */
    private fun createOptionsPanel(compilerPanel: JPanel, optPanel: JPanel, vcsPanel: JPanel): JComponent {
        return JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = JBUI.Borders.empty(8, 14, 10, 0)
            add(createOptionBlock(DebugToolsBundle.message("dialog.compiler.type"), compilerPanel))
            add(Box.createVerticalStrut(JBUI.scale(18)))
            add(createOptionBlock(DebugToolsBundle.message("dialog.select.type"), optPanel))
            vcsPanel.apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
            }
            add(vcsPanel)
            add(Box.createVerticalGlue())
        }
    }

    private fun createOptionBlock(title: String, optionsPanel: JPanel): JComponent {
        optionsPanel.apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
        }
        return JPanel(BorderLayout()).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            add(JBLabel(title), BorderLayout.NORTH)
            add(optionsPanel, BorderLayout.CENTER)
            maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
        }
    }

    private fun createChangeTree(): Tree {
        val root = DefaultMutableTreeNode(DebugToolsBundle.message("dialog.title.change.files"))
        swingTreeModel = DefaultTreeModel(root)
        return Tree(swingTreeModel).apply {
            isRootVisible = false
            showsRootHandles = true
            rowHeight = JBUI.scale(24)
            cellRenderer = HotDeployChangeTreeRenderer()
            emptyText.text = DebugToolsBundle.message("dialog.hot.deploy.empty.tree")
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) {
                    val path = getPathForLocation(event.x, event.y) ?: return
                    val node = path.lastPathComponent as? DefaultMutableTreeNode ?: return
                    if (isCheckBoxClick(event)) {
                        toggleNodeSelection(node)
                        return
                    }
                    if (event.clickCount == 2) {
                        val fileNode = node.userObject as? ChangeFileNode ?: return
                        showFileDiff(fileNode.entry)
                        return
                    }
                }
            })
        }
    }

    private fun isCheckBoxClick(event: MouseEvent): Boolean {
        val row = changeTree.getRowForLocation(event.x, event.y)
        if (row < 0) {
            return false
        }
        val bounds = changeTree.getRowBounds(row) ?: return false
        val checkBoxRight = bounds.x + JBUI.scale(28)
        return event.x in bounds.x..checkBoxRight
    }

    private fun rebuildChangeTree() {
        changeNodeByPath.clear()
        val root = DefaultMutableTreeNode(DebugToolsBundle.message("dialog.title.change.files"))
        changeTreeModel.groups().forEach { module ->
            val moduleNode = DefaultMutableTreeNode(ChangeGroupNode(module.name, module.countText, module.locationText))
            module.children.forEach { directory ->
                val directoryNode = DefaultMutableTreeNode(
                    ChangeGroupNode(
                        directory.name,
                        directory.countText { count ->
                            DebugToolsBundle.message("dialog.hot.deploy.file.count", count)
                        },
                        null,
                    )
                )
                directory.files.forEach { file ->
                    val fileNode = DefaultMutableTreeNode(ChangeFileNode(file))
                    directoryNode.add(fileNode)
                    changeNodeByPath[file.fullPath] = fileNode
                }
                moduleNode.add(directoryNode)
            }
            root.add(moduleNode)
        }
        swingTreeModel.setRoot(root)
        expandAllChangeTree()
        syncLegacyLists()
    }

    private fun expandAllChangeTree() {
        var row = 0
        while (row < changeTree.rowCount) {
            changeTree.expandRow(row)
            row++
        }
    }

    private fun collapseAllChangeTree() {
        for (row in changeTree.rowCount - 1 downTo 0) {
            changeTree.collapseRow(row)
        }
    }

    private fun toggleNodeSelection(node: DefaultMutableTreeNode) {
        val checked = !isNodeSelected(node)
        setNodeSelection(node, checked)
        syncParentSelection(node.parent as? DefaultMutableTreeNode)
        swingTreeModel.nodeChanged(node)
        syncLegacyLists()
    }

    private fun setNodeSelection(node: DefaultMutableTreeNode, selected: Boolean) {
        val userObject = node.userObject
        if (userObject is ChangeFileNode) {
            changeTreeModel.setFileSelected(userObject.entry.fullPath, selected)
        }
        for (index in 0 until node.childCount) {
            setNodeSelection(node.getChildAt(index) as DefaultMutableTreeNode, selected)
        }
        swingTreeModel.nodeChanged(node)
    }

    private fun syncParentSelection(node: DefaultMutableTreeNode?) {
        if (node == null) {
            return
        }
        swingTreeModel.nodeChanged(node)
        syncParentSelection(node.parent as? DefaultMutableTreeNode)
    }

    private fun isNodeSelected(node: DefaultMutableTreeNode): Boolean {
        val userObject = node.userObject
        if (userObject is ChangeFileNode) {
            return changeTreeModel.selectedFiles().contains(userObject.entry.fullPath)
        }
        if (node.childCount == 0) {
            return false
        }
        return (0 until node.childCount).any { index ->
            isNodeSelected(node.getChildAt(index) as DefaultMutableTreeNode)
        }
    }

    private fun syncLegacyLists() {
        hotUndoShowList.clear()
        hotUndoList.clear()
        changeTreeModel.selectedFiles().forEach { fullPath ->
            hotUndoList.add(fullPath)
            hotUndoShowList.addElement(changeTreeModel.toRelativePath(fullPath))
        }
        if (::deploySummaryLabel.isInitialized) {
            deploySummaryLabel.text = DebugToolsBundle.message("dialog.hot.deploy.summary", hotUndoList.size)
            deploySummaryLabel.border = JBUI.Borders.empty(6, 4)
        }
    }

    fun addDeployFile(fullPath: String) {
        if (changeTreeModel.contains(fullPath)) {
            return
        }
        val relativePath = changeTreeModel.toRelativePath(fullPath)
        changeTreeModel.addFile(
            HotDeployChangeTreeModel.FileEntry(
                fullPath = fullPath,
                relativePath = relativePath,
                status = HotDeployChangeTreeModel.FileStatus.MODIFIED,
            )
        )
        rebuildChangeTree()
    }

    fun removeSelectedDeployFile() {
        val selectedPath = changeTree.selectionPath
        val selectedNode = selectedPath?.lastPathComponent as? DefaultMutableTreeNode ?: return
        val fileNode = selectedNode.userObject as? ChangeFileNode ?: return
        changeTreeModel.removeFile(fileNode.entry.fullPath)
        rebuildChangeTree()
    }

    fun clearDeployFiles() {
        changeTreeModel.clear()
        hotUndoList.clear()
        hotUndoShowList.clear()
        rebuildChangeTree()
    }

    private fun showFileDiff(entry: HotDeployChangeTreeModel.FileEntry) {
        if (!checkVCS) {
            return
        }
        val virtualFile = LocalFileSystem.getInstance().findFileByPath(entry.fullPath) ?: return
        val change = changeByPath[entry.fullPath] ?: return
        ReadAction.nonBlocking<Pair<String, String>> {
            val currentText = VfsUtilCore.loadText(virtualFile)
            val beforeText = runCatching {
                change.beforeRevision?.content ?: ""
            }.getOrNull() ?: ""
            beforeText to currentText
        }
            .finishOnUiThread(ModalityState.defaultModalityState()) { texts ->
                val contentFactory = DiffContentFactory.getInstance()
                val beforeContent = contentFactory.create(project, texts.first, virtualFile)
                val afterContent = contentFactory.create(project, texts.second, virtualFile)
                val request = SimpleDiffRequest(
                    DebugToolsBundle.message("dialog.hot.deploy.diff.title", virtualFile.name),
                    beforeContent,
                    afterContent,
                    DebugToolsBundle.message("dialog.hot.deploy.diff.before"),
                    DebugToolsBundle.message("dialog.hot.deploy.diff.current")
                )
                DiffManager.getInstance().showDiff(project, request, DiffDialogHints.MODAL)
            }
            .submit(AppExecutorUtil.getAppExecutorService())
            .onError { throwable ->
                if (throwable is VcsException) {
                    DebugToolsNotifierUtil.notifyError(project, throwable.message)
                }
            }
    }

    override fun doOKAction() {
        val projectDefaultClassLoader = ProjectState.getInstance(project).getDefaultClassLoader(connectionId)
        if (projectDefaultClassLoader == null) {
            Messages.showErrorDialog(
                DebugToolsBundle.message("error.select.default.classloader"),
                DebugToolsBundle.message("dialog.title.execution.failed")
            )
            return
        }
        val virtualFiles = hotUndoList.map { LocalFileSystem.getInstance().findFileByPath(it) }
        if (CollUtil.isEmpty(virtualFiles)) {
            Messages.showErrorDialog(
                DebugToolsBundle.message("dialog.empty.content.error"),
                DebugToolsBundle.message("dialog.title.execution.failed")
            )
            return
        }
        if (isJava) {
            if (!checkVCS) {
                FileChangedService.getInstance(project).clearModifiedJavaFile()
            }
            if (local) {
                localCompiler(virtualFiles)
            } else {
                remoteCompiler(virtualFiles)
            }
        } else {
            if (!checkVCS) {
                FileChangedService.getInstance(project).clearModifiedResourceFile()
            }
            val hotSwapRequestPacket = ResourceHotDeployRequestPacket()
            hotSwapRequestPacket.connectionId = connectionId
            hotSwapRequestPacket.identity = projectDefaultClassLoader.identity
            for (virtualFile in virtualFiles) {
                if (virtualFile == null) {
                    continue
                }
                val sourceRootForFile = ProjectFileIndex.getInstance(project).getSourceRootForFile(virtualFile)
                if (sourceRootForFile != null) {
                    val filePath = VfsUtilCore.getRelativePath(virtualFile, sourceRootForFile, '/')
                    try {
                        val bytes = virtualFile.contentsToByteArray()
                        hotSwapRequestPacket.add(filePath, bytes)
                    } catch (_: IOException) {
                    }
                }
            }
            SocketSendUtils.sendAsync(project, connectionId, hotSwapRequestPacket)
        }
        super.doOKAction()
    }

    private fun remoteCompiler(virtualFiles: List<VirtualFile?>) {
        ReadAction.nonBlocking<Unit> {
            val packet = RemoteCompilerHotDeployRequestPacket()
            packet.connectionId = connectionId
            packet.identity = ProjectState.getInstance(project).getDefaultClassLoader(connectionId)?.identity
            for (virtualFile in virtualFiles) {
                if (virtualFile == null) {
                    continue
                }
                val content = VfsUtilCore.loadText(virtualFile)
                val packageName = DebugToolsIdeaClassUtil.getPackageName(content) ?: return@nonBlocking
                val packetAllName = packageName + "." + virtualFile.name.replace(".java", "")
                packet.add(packetAllName, content)
            }
            SocketSendUtils.sendAsync(project, connectionId, packet)
        }
            .submit(AppExecutorUtil.getAppExecutorService())
            .onError { throwable ->
                if (throwable is NullPointerException) {
                    DebugToolsNotifierUtil.notifyError(project, DebugToolsBundle.message("error.run.attach.first"))
                    DebugToolsToolWindowService.getInstance(project).show()
                    return@onError
                }
                Messages.showErrorDialog("Socket send error " + throwable.message, "Send Error")
                DebugToolsToolWindowService.getInstance(project).show()
            }
    }

    private fun localCompiler(virtualFiles: List<VirtualFile?>) {
        val compilerManager = CompilerManager.getInstance(project)
        val scope = compilerManager.createFilesCompileScope(virtualFiles.filterNotNull().toTypedArray())
        // 启动 IntelliJ 编译会保存文档；新线程模型下该入口需要 write-intent/write 访问。
        ApplicationManager.getApplication().runWriteAction {
            compilerManager.compile(scope) { _, errors, warnings, compileContext ->
                if (errors > 0) {
                    log.error("Compilation failed with errors: $errors, warnings: $warnings")
                    return@compile
                }
                ReadAction.nonBlocking<Pair<MutableSet<VirtualFile>, MutableMap<VirtualFile, MutableList<String>>>> {
                    val allOutputs: MutableSet<VirtualFile> = HashSet()
                    val outputDirToBaseNames: MutableMap<VirtualFile, MutableList<String>> = HashMap()
                    virtualFiles.filterNotNull().forEach { selectedFile ->
                        val outputDirectory = compileContext.getModuleOutputDirectory(compileContext.getModuleByFile(selectedFile))
                        if (outputDirectory == null) {
                            log.error(DebugToolsBundle.message("dialog.error.output.directory"))
                            return@forEach
                        }
                        allOutputs.add(outputDirectory)
                        val sourceFilePath = selectedFile.path
                        val document = FileDocumentManager.getInstance().getDocument(selectedFile) ?: return@forEach
                        val packageName = DebugToolsIdeaClassUtil.getPackageName(document.text)
                        if (packageName == null) {
                            log.error(DebugToolsBundle.message("dialog.error.parse.package"))
                            return@forEach
                        }
                        val className = sourceFilePath.substring(sourceFilePath.lastIndexOf(StrUtil.SLASH) + 1)
                            .replace(".java", "")
                        val sourceFileBaseName = packageName.replace(".", StrUtil.SLASH) + StrUtil.SLASH + className
                        outputDirToBaseNames.computeIfAbsent(outputDirectory) { ArrayList() }.add(sourceFileBaseName)
                    }
                    allOutputs to outputDirToBaseNames
                }
                    .finishOnUiThread(ModalityState.defaultModalityState()) { result ->
                        val allOutputs = result.first
                        val outputDirToBaseNames = result.second
                        val allOutputClasses: MutableList<ClassFilePath> = ArrayList()
                        for (outputDirectory in allOutputs) {
                            if (!outputDirectory.isValid) {
                                continue
                            }
                            outputDirectory.refresh(false, true)
                            val baseNames = outputDirToBaseNames[outputDirectory] ?: continue
                            for (sourceFileBaseName in baseNames) {
                                val outputClasses = collectClassFiles(outputDirectory, sourceFileBaseName)
                                allOutputClasses.addAll(outputClasses)
                            }
                        }
                        if (CollUtil.isEmpty(allOutputClasses)) {
                            DebugToolsNotifierUtil.notifyError(
                                project,
                                DebugToolsBundle.message("dialog.error.local.compiler.error")
                            )
                            return@finishOnUiThread
                        }
                        val hotSwapRequestPacket = LocalCompilerHotDeployRequestPacket()
                        hotSwapRequestPacket.connectionId = connectionId
                        hotSwapRequestPacket.identity = ProjectState.getInstance(project)
                            .getDefaultClassLoader(connectionId)
                            ?.identity
                        for (allOutputClass in allOutputClasses) {
                            hotSwapRequestPacket.add(allOutputClass.className, allOutputClass.payload)
                        }
                        SocketSendUtils.sendAsync(project, connectionId, hotSwapRequestPacket)
                    }
                    .submit(AppExecutorUtil.getAppExecutorService())
                    .onError { throwable ->
                        if (throwable is NullPointerException) {
                            DebugToolsNotifierUtil.notifyError(
                                project,
                                DebugToolsBundle.message("error.run.attach.first")
                            )
                            DebugToolsToolWindowService.getInstance(project).show()
                            return@onError
                        }
                        Messages.showErrorDialog(
                            "Socket send error " + throwable.message,
                            "Send Error"
                        )
                        DebugToolsToolWindowService.getInstance(project).show()
                    }
            }
        }
    }

    fun fillInJavaFiles() {
        fullPathResourceFiles.clear()
        fullPathJavaFiles.clear()
        val fileChangedBean = FileChangedService.getInstance(project)
        fileChangedBean.modifiedJavaFiles.onSuccess { files ->
            ApplicationManager.getApplication().invokeLater {
                fullPathJavaFiles.addAll(files)
                changeTreeModel.replaceFiles(files.map { createFileEntry(it) })
                rebuildChangeTree()
            }
        }
    }

    fun fillInResourceFiles() {
        fullPathJavaFiles.clear()
        fullPathResourceFiles.clear()
        val fileChangedBean = FileChangedService.getInstance(project)
        fileChangedBean.modifiedResourceFiles.onSuccess { files ->
            ApplicationManager.getApplication().invokeLater {
                fullPathResourceFiles.addAll(files)
                changeTreeModel.replaceFiles(files.map { createFileEntry(it) })
                rebuildChangeTree()
            }
        }
    }

    private fun createFileEntry(fullPath: String): HotDeployChangeTreeModel.FileEntry {
        val moduleContext = resolveModuleContext(fullPath)
        return HotDeployChangeTreeModel.FileEntry(
            fullPath = fullPath,
            relativePath = changeTreeModel.toRelativePath(fullPath),
            moduleName = moduleContext?.moduleName,
            modulePath = moduleContext?.modulePath,
            moduleRelativePath = moduleContext?.moduleRelativePath ?: changeTreeModel.toRelativePath(fullPath),
            status = resolveFileStatus(fullPath),
        )
    }

    private fun resolveModuleContext(fullPath: String): ModuleFileContext? {
        val virtualFile = LocalFileSystem.getInstance().findFileByPath(fullPath) ?: return null
        val fileIndex = ProjectFileIndex.getInstance(project)
        val module = fileIndex.getModuleForFile(virtualFile, false) ?: return null
        val contentRoot = fileIndex.getContentRootForFile(virtualFile, false) ?: return null
        return ModuleFileContext(
            moduleName = module.name,
            modulePath = changeTreeModel.toRelativePath(contentRoot.path),
            moduleRelativePath = VfsUtilCore.getRelativePath(virtualFile, contentRoot, StrUtil.C_SLASH)
                ?: changeTreeModel.toRelativePath(fullPath),
        )
    }

    private fun refreshChangeMap() {
        changeByPath.clear()
        if (!checkVCS) {
            return
        }
        ChangeListManager.getInstance(project).allChanges.forEach { change ->
            val virtualFile = change.virtualFile ?: return@forEach
            changeByPath[virtualFile.path] = change
        }
    }

    private fun resolveFileStatus(fullPath: String): HotDeployChangeTreeModel.FileStatus {
        val change = changeByPath[fullPath]
        return when {
            change?.fileStatus == FileStatus.ADDED -> HotDeployChangeTreeModel.FileStatus.ADDED
            change?.fileStatus == FileStatus.DELETED -> HotDeployChangeTreeModel.FileStatus.DELETED
            else -> HotDeployChangeTreeModel.FileStatus.MODIFIED
        }
    }

    fun reset() {
        val instance = FileChangedService.getInstance(project)
        instance.isSelectResource = !isJava
        instance.isCheckVCS = checkVCS
        if (isJava) {
            fullPathJavaFiles.clear()
            fillInJavaFiles()
        } else {
            fullPathResourceFiles.clear()
            fillInResourceFiles()
        }
    }

    data class ClassFilePath(
        var className: String = "",
        var fullPath: String = "",
        var payload: ByteArray = ByteArray(0),
    )

    data class ResourceFilePath(
        var filePath: String = "",
        var payload: ByteArray = ByteArray(0),
    )

    private data class ChangeGroupNode(
        val name: String,
        val countText: String,
        val locationText: String?,
    )

    private data class ChangeFileNode(
        val entry: HotDeployChangeTreeModel.FileEntry,
    )

    private data class ModuleFileContext(
        val moduleName: String,
        val modulePath: String,
        val moduleRelativePath: String,
    )

    private inner class HotDeployChangeTreeRenderer : JPanel(BorderLayout()), TreeCellRenderer {
        private val checkBox = JCheckBox()
        private val iconLabel = JLabel()
        private val textLabel = JLabel()
        private val countLabel = JLabel()
        private val statusLabel = JLabel()
        private val locationLabel = JLabel()

        init {
            isOpaque = true
            border = JBUI.Borders.empty(0, 2)
            checkBox.isOpaque = false
            add(checkBox, BorderLayout.WEST)
            add(JPanel(HorizontalLayout(JBUI.scale(4))).apply {
                isOpaque = false
                add(iconLabel)
                add(statusLabel)
                add(textLabel)
                add(countLabel)
                add(locationLabel)
            }, BorderLayout.CENTER)
            statusLabel.font = UIUtil.getTreeFont().deriveFont(java.awt.Font.ITALIC)
        }

        override fun getTreeCellRendererComponent(
            tree: JTree,
            value: Any?,
            selected: Boolean,
            expanded: Boolean,
            leaf: Boolean,
            row: Int,
            hasFocus: Boolean
        ): java.awt.Component {
            val node = value as? DefaultMutableTreeNode
            val userObject = node?.userObject
            background = if (selected) UIUtil.getTreeSelectionBackground(true) else tree.background
            checkBox.isSelected = node != null && isNodeSelected(node)
            countLabel.foreground = JBColor.GRAY
            locationLabel.foreground = JBColor.GRAY
            locationLabel.text = ""
            statusLabel.isVisible = false
            statusLabel.text = ""
            when (userObject) {
                is ChangeGroupNode -> renderGroup(userObject)
                is ChangeFileNode -> renderFile(userObject)
                else -> renderGroup(ChangeGroupNode(userObject?.toString() ?: "", "", null))
            }
            return this
        }

        private fun renderGroup(group: ChangeGroupNode) {
            iconLabel.icon = AllIcons.Nodes.Folder
            textLabel.text = group.name
            textLabel.foreground = UIUtil.getTreeForeground()
            countLabel.text = "  ${group.countText}"
            locationLabel.text = group.locationText?.let { "  $it" }.orEmpty()
        }

        private fun renderFile(fileNode: ChangeFileNode) {
            iconLabel.icon = AllIcons.Nodes.Class
            textLabel.text = fileNode.entry.name
            countLabel.text = ""
            statusLabel.isVisible = true
            val statusText = when (fileNode.entry.status) {
                HotDeployChangeTreeModel.FileStatus.ADDED -> "A"
                HotDeployChangeTreeModel.FileStatus.DELETED -> "D"
                HotDeployChangeTreeModel.FileStatus.MODIFIED -> "M"
            }
            val color = fileStatusColor(fileNode.entry.status)
            statusLabel.text = statusText
            statusLabel.foreground = color
            textLabel.foreground = fileStatusColor(fileNode.entry.status)
        }

        private fun fileStatusColor(status: HotDeployChangeTreeModel.FileStatus): java.awt.Color {
            return when (status) {
                HotDeployChangeTreeModel.FileStatus.ADDED -> FileStatus.ADDED.color
                HotDeployChangeTreeModel.FileStatus.DELETED -> FileStatus.DELETED.color
                HotDeployChangeTreeModel.FileStatus.MODIFIED -> FileStatus.MODIFIED.color
            } ?: UIUtil.getTreeForeground()
        }
    }

    companion object {
        private val log = Logger.getInstance(HotDeployDialogWrapper::class.java)

        fun isMatchPathClass(fullPath: String, classnamePath: String): Boolean {
            val pattern = Pattern.compile(classnamePath + "(\\$\\w+)?\\.class")
            val matcher = pattern.matcher(fullPath)
            return matcher.find()
        }

        private fun collectClassFiles(directory: VirtualFile, sourceFileBaseName: String): List<ClassFilePath> {
            val outPutClasses: MutableList<ClassFilePath> = ArrayList()
            VfsUtilCore.visitChildrenRecursively(directory, object : VirtualFileVisitor<Any?>() {
                override fun visitFile(file: VirtualFile): Boolean {
                    if (file.path.endsWith(".class") && isMatchPathClass(file.path, sourceFileBaseName)) {
                        val classFilePath = ClassFilePath()
                        classFilePath.fullPath = file.path
                        classFilePath.payload = FileUtil.readBytes(classFilePath.fullPath)
                        classFilePath.className = file.path
                            .substring(
                                file.path.lastIndexOf(sourceFileBaseName),
                                file.path.length - ".class".length
                            )
                            .replace(StrUtil.SLASH, ".")
                        outPutClasses.add(classFilePath)
                    }
                    return true
                }
            })
            return outPutClasses
        }
    }
}
