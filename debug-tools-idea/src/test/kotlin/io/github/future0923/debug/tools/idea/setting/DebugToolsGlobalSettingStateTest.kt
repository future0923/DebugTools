package io.github.future0923.debug.tools.idea.setting

import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * 校验 Method Around 默认脚本按连接维度保存，避免同项目多应用互相覆盖。
 */
class DebugToolsGlobalSettingStateTest : BasePlatformTestCase() {

    fun testMethodInvokeTabLayoutDefaultsToSingleRow() {
        val state = DebugToolsGlobalSettingState()

        assertEquals(MethodInvokeTabLayout.SINGLE_ROW, state.methodInvokeTabLayout)
    }

    fun testMethodInvokeOpenModeDefaultsToToolWindow() {
        val state = DebugToolsGlobalSettingState()

        assertEquals(MethodInvokeOpenMode.TOOL_WINDOW, state.methodInvokeOpenMode)
    }

    fun testMethodInvokeOpenModeLoadsPersistedDialogPreference() {
        val persistedState = DebugToolsGlobalSettingState().apply {
            methodInvokeOpenMode = MethodInvokeOpenMode.DIALOG
        }
        val state = DebugToolsGlobalSettingState()

        state.loadState(persistedState)

        assertEquals(MethodInvokeOpenMode.DIALOG, state.methodInvokeOpenMode)
    }

    fun testSqlSaveSettingsKeepHistoricalDefaults() {
        val state = DebugToolsGlobalSettingState()

        assertFalse(state.autoSaveSql)
    }

    fun testBlockCommentsSettingsKeepHistoricalDefaults() {
        val state = DebugToolsGlobalSettingState()

        assertTrue(state.compressSqlPreserveBlockComments)
    }

    fun testSearchLibraryDefaultsToEnabled() {
        val state = DebugToolsGlobalSettingState()

        assertTrue(state.searchLibrary)
    }

    fun testLoadingDisabledSearchLibraryKeepsItDisabled() {
        val persistedState = DebugToolsGlobalSettingState().apply {
            searchLibrary = false
        }
        val state = DebugToolsGlobalSettingState()

        state.loadState(persistedState)

        assertFalse(state.searchLibrary)
    }

    fun testInvokeRecordDeduplicateSettingsDefaultToKeepingTimeline() {
        val state = DebugToolsGlobalSettingState()

        assertTrue(state.invokeRecordEnabled)
        assertEquals(InvokeRecordDefaultView.TREE, state.invokeRecordDefaultView)
        assertFalse(state.invokeRecordDeduplicateSameMethod)
        assertFalse(state.invokeRecordDeduplicateSameParameter)
    }

    fun testDefaultMethodAroundIsStoredByConnectionId() {
        val state = DebugToolsGlobalSettingState.getInstance()
        state.defaultMethodAroundNameByConnection.clear()

        state.setDefaultMethodAroundName("app-a", "authAround")
        state.setDefaultMethodAroundName("app-b", "tenantAround")

        assertEquals("authAround", state.getDefaultMethodAroundName("app-a"))
        assertEquals("tenantAround", state.getDefaultMethodAroundName("app-b"))
        assertNull(state.getDefaultMethodAroundName("missing"))
    }

    fun testBlankDefaultMethodAroundRemovesConnectionEntry() {
        val state = DebugToolsGlobalSettingState.getInstance()
        state.defaultMethodAroundNameByConnection.clear()
        state.setDefaultMethodAroundName("app-a", "authAround")

        state.setDefaultMethodAroundName("app-a", "")

        assertNull(state.getDefaultMethodAroundName("app-a"))
    }
}
