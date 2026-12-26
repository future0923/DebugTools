package io.github.future0923.debug.tools.idea.ui.dialog

import junit.framework.TestCase
import java.nio.file.Files
import java.nio.file.Paths

/**
 * 校验热部署变更树的数据模型，避免 UI 重排后部署文件选择状态丢失。
 */
class HotDeployChangeTreeModelTest : TestCase() {

    fun testSelectedFilesFollowCheckedFileNodes() {
        val model = HotDeployChangeTreeModel("/project") { count -> if (count == 1) "1 file" else "$count files" }

        model.replaceFiles(
            listOf(
                HotDeployChangeTreeModel.FileEntry(
                    fullPath = "/project/module-a/src/main/java/demo/Foo.java",
                    relativePath = "module-a/src/main/java/demo/Foo.java",
                    status = HotDeployChangeTreeModel.FileStatus.MODIFIED,
                ),
                HotDeployChangeTreeModel.FileEntry(
                    fullPath = "/project/module-a/src/main/java/demo/Bar.java",
                    relativePath = "module-a/src/main/java/demo/Bar.java",
                    status = HotDeployChangeTreeModel.FileStatus.ADDED,
                ),
            )
        )

        model.setFileSelected("/project/module-a/src/main/java/demo/Foo.java", false)

        assertEquals(
            listOf("/project/module-a/src/main/java/demo/Bar.java"),
            model.selectedFiles()
        )
    }

    fun testFilesAreGroupedByModuleAndDirectoryLikeCommitChanges() {
        val model = HotDeployChangeTreeModel("/project") { count -> if (count == 1) "1 file" else "$count files" }

        model.replaceFiles(
            listOf(
                HotDeployChangeTreeModel.FileEntry(
                    fullPath = "/project/module-a/src/main/java/demo/Foo.java",
                    relativePath = "module-a/src/main/java/demo/Foo.java",
                    moduleName = "module-a",
                    modulePath = "module-a",
                    moduleRelativePath = "src/main/java/demo/Foo.java",
                    status = HotDeployChangeTreeModel.FileStatus.MODIFIED,
                )
            )
        )

        val module = model.groups().single()
        val directory = module.children.single()
        val file = directory.files.single()

        assertEquals("module-a", module.name)
        assertEquals("module-a", module.locationText)
        assertEquals("src/main/java/demo", directory.name)
        assertEquals("Foo.java", file.name)
        assertEquals("1 file", module.countText)
    }

    fun testFallbackGroupingKeepsModuleSegmentOutOfDirectoryPath() {
        val model = HotDeployChangeTreeModel("/project") { count -> if (count == 1) "1 file" else "$count files" }

        model.replaceFiles(
            listOf(
                HotDeployChangeTreeModel.FileEntry(
                    fullPath = "/project/module-a/src/main/java/demo/Foo.java",
                    relativePath = "module-a/src/main/java/demo/Foo.java",
                    status = HotDeployChangeTreeModel.FileStatus.MODIFIED,
                )
            )
        )

        val module = model.groups().single()
        val directory = module.children.single()

        assertEquals("module-a", module.name)
        assertEquals("module-a", module.locationText)
        assertEquals("src/main/java/demo", directory.name)
    }

    fun testDialogOptionsPanelKeepsOriginalControlsVisible() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/dialog/HotDeployDialogWrapper.kt")
        )

        assertTrue(source.contains("createOptionBlock(DebugToolsBundle.message(\"dialog.compiler.type\"), compilerPanel)"))
        assertTrue(source.contains("createOptionBlock(DebugToolsBundle.message(\"dialog.select.type\"), optPanel)"))
        assertTrue(source.contains("layout = BoxLayout(this, BoxLayout.Y_AXIS)"))
        assertTrue(source.contains("vcsPanel.add(vcs)"))
        assertFalse(source.contains("preferredSize = Dimension(280, 1)"))
    }

    fun testHotDeployToolbarUsesIdeaActionToolbarWithExpandAndCollapse() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/tool/HotDeployToolBar.kt")
        )
        val englishBundle = Files.readString(Paths.get("src/main/resources/messages/DebugToolsBundle_en.properties"))
        val chineseBundle = Files.readString(Paths.get("src/main/resources/messages/DebugToolsBundle_zh.properties"))

        assertTrue(source.contains("createActionToolbar(\"DebugToolsHotDeployToolbar\""))
        assertTrue(source.contains("minimumButtonSize = JBUI.size(24, 24)"))
        assertTrue(source.contains("hot.deploy.toolbar.expand.all"))
        assertTrue(source.contains("hot.deploy.toolbar.collapse.all"))
        assertFalse(source.contains("preferredSize = JBDimension(50, 30)"))
        assertTrue(englishBundle.contains("hot.deploy.toolbar.expand.all=Expand All"))
        assertTrue(englishBundle.contains("hot.deploy.toolbar.collapse.all=Collapse All"))
        assertTrue(chineseBundle.contains("hot.deploy.toolbar.expand.all=\\u5168\\u90E8\\u5C55\\u5F00"))
        assertTrue(chineseBundle.contains("hot.deploy.toolbar.collapse.all=\\u5168\\u90E8\\u6298\\u53E0"))
    }

    fun testDialogDefaultsVcsAndSkipsDiffWithoutVcsChange() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/dialog/HotDeployDialogWrapper.kt")
        )

        assertTrue(source.contains("fileChangedBean.isCheckVCS = true"))
        assertTrue(source.contains("checkVCS = true"))
        assertTrue(source.contains("if (!checkVCS)"))
        assertTrue(source.contains("val change = changeByPath[entry.fullPath] ?: return"))
    }

    fun testDialogOpensDiffDialogAndOnlyCheckboxAreaTogglesSelection() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/dialog/HotDeployDialogWrapper.kt")
        )

        assertTrue(source.contains("DiffDialogHints.MODAL"))
        assertFalse(source.contains("DiffDialogHints.DEFAULT"))
        assertFalse(source.contains("DiffDialogHints.FRAME"))
        assertTrue(source.contains("if (isCheckBoxClick(event))"))
        assertTrue(source.contains("private fun isCheckBoxClick(event: MouseEvent): Boolean"))
        assertFalse(source.contains("createRequestPanel(project"))
        assertFalse(source.contains("JBSplitter(false"))
    }

    fun testChangeTreeRendererKeepsIdeaCommitTreeDensity() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/dialog/HotDeployDialogWrapper.kt")
        )

        assertTrue(source.contains("rowHeight = JBUI.scale(24)"))
        assertTrue(source.contains("private val statusLabel = JLabel()"))
        assertTrue(source.contains("add(statusLabel)"))
        assertTrue(source.contains("add(textLabel)"))
        assertTrue(source.indexOf("add(statusLabel)") < source.indexOf("add(textLabel)"))
        assertTrue(source.contains("textLabel.foreground = UIUtil.getTreeForeground()"))
        assertFalse(source.contains("textLabel.foreground = JBColor.BLUE"))
    }

    fun testChangeTreeFileStatusUsesIdeaVcsColorsAndClassIcon() {
        val source = Files.readString(
            Paths.get("src/main/kotlin/io/github/future0923/debug/tools/idea/ui/dialog/HotDeployDialogWrapper.kt")
        )

        assertTrue(source.contains("iconLabel.icon = AllIcons.Nodes.Class"))
        assertTrue(source.contains("FileStatus.ADDED.color"))
        assertTrue(source.contains("FileStatus.DELETED.color"))
        assertTrue(source.contains("FileStatus.MODIFIED.color"))
        assertTrue(source.contains("textLabel.foreground = fileStatusColor(fileNode.entry.status)"))
        assertFalse(source.contains("AllIcons.FileTypes.Java"))
        assertFalse(source.contains("JBColor(0xA05A00"))
    }
}
