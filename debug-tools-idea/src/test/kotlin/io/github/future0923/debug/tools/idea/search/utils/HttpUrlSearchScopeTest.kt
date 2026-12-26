package io.github.future0923.debug.tools.idea.search.utils

import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import java.io.File

/**
 * 校验 URL 结果范围与解析依赖元数据的范围互不影响。
 */
class HttpUrlSearchScopeTest : BasePlatformTestCase() {

    private var originalSearchLibrary = true

    override fun setUp() {
        super.setUp()
        originalSearchLibrary = DebugToolsGlobalSettingState.getInstance().searchLibrary
    }

    override fun tearDown() {
        try {
            DebugToolsGlobalSettingState.getInstance().searchLibrary = originalSearchLibrary
        } finally {
            super.tearDown()
        }
    }

    fun testResultScopeExcludesLibrariesWhenLibrarySearchIsDisabled() {
        DebugToolsGlobalSettingState.getInstance().searchLibrary = false
        val sourceFile = myFixture.addFileToProject("demo/Source.java", "package demo; class Source {}")

        val scope = HttpUrlSearchScope.resultScope(module)

        assertFalse(scope.isSearchInLibraries)
        assertTrue(scope.contains(sourceFile.virtualFile))
    }

    fun testResultScopeIncludesLibrariesWhenLibrarySearchIsEnabled() {
        DebugToolsGlobalSettingState.getInstance().searchLibrary = true
        val sourceFile = myFixture.addFileToProject("demo/Source.java", "package demo; class Source {}")

        val scope = HttpUrlSearchScope.resultScope(module)

        assertTrue(scope.isSearchInLibraries)
        assertTrue(scope.contains(sourceFile.virtualFile))
    }

    fun testMetadataScopeAlwaysIncludesDependenciesAndLibraries() {
        val sourceFile = myFixture.addFileToProject("demo/Source.java", "package demo; class Source {}")

        listOf(false, true).forEach { searchLibrary ->
            DebugToolsGlobalSettingState.getInstance().searchLibrary = searchLibrary
            val scope = HttpUrlSearchScope.metadataScope(module)

            assertTrue(scope.isSearchInLibraries)
            assertTrue(scope.contains(sourceFile.virtualFile))
        }
    }

}

/** 使用真实多模块项目校验元数据范围包含模块依赖。 */
class HttpUrlSearchScopeDependencyTest : HeavyPlatformTestCase() {

    private var originalSearchLibrary = true

    override fun setUp() {
        super.setUp()
        originalSearchLibrary = DebugToolsGlobalSettingState.getInstance().searchLibrary
    }

    override fun tearDown() {
        try {
            DebugToolsGlobalSettingState.getInstance().searchLibrary = originalSearchLibrary
        } finally {
            super.tearDown()
        }
    }

    fun testMetadataScopeIncludesModuleDependencyWhenResultScopeDoesNot() {
        DebugToolsGlobalSettingState.getInstance().searchLibrary = false
        val mainRoot = createTestProjectStructure()
        val mainFile = createFile(mainRoot.path, "Main.txt")
        mainRoot.refresh(false, true)

        val dependencyModule = createModule("metadataDependency")
        val dependencyRoot = createTestProjectStructure(project, dependencyModule, null, true)
        val dependencyFile = createFile(dependencyRoot.path, "Dependency.txt")
        dependencyRoot.refresh(false, true)
        ModuleRootModificationUtil.addDependency(module, dependencyModule)

        assertTrue(HttpUrlSearchScope.resultScope(module).contains(mainFile))
        assertFalse(HttpUrlSearchScope.resultScope(module).contains(dependencyFile))
        assertTrue(HttpUrlSearchScope.metadataScope(module).contains(dependencyFile))
    }

    private fun createFile(rootPath: String, name: String) = File(rootPath, name).run {
        writeText(name)
        checkNotNull(com.intellij.openapi.vfs.LocalFileSystem.getInstance().refreshAndFindFileByIoFile(this))
    }
}
