package io.github.future0923.debug.tools.idea.action

import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * 校验文件复制到 target 时保持源码根下的资源相对路径。
 */
class CopyFileToTargetActionTest : BasePlatformTestCase() {

    fun testBuildTargetPathKeepsPathRelativeToSourceRoot() {
        val targetPath = CopyFileToTargetAction.buildTargetPath(
            sourceFilePath = "/project/src/main/resources/mapper/UserMapper.xml",
            sourceRootPath = "/project/src/main/resources",
            outputDirectoryPath = "/project/build/classes/java/main",
        )

        assertEquals("/project/build/classes/java/main/mapper/UserMapper.xml", targetPath)
    }
}
