package io.github.future0923.debug.tools.idea.ui.main

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.components.JBCheckBox
import com.intellij.psi.PsiJavaFile
import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.protocal.packet.request.RunTargetMethodRequestPacket
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.model.ParamCache
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokePanel
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTablePanel
import io.netty.buffer.Unpooled
import java.awt.BorderLayout
import java.awt.Container

/** 校验仅在请求工具栏展示开关，并覆盖默认值、表单回填、缓存和协议往返。 */
class WebContextRequestPanelTest : BasePlatformTestCase() {

    fun testRequestCheckboxUsesToolbarCenterWithoutExtraHints() {
        val panel = requestPanel()
        try {
            val header = panel.headerTablePanel
            val toolbar = (header.layout as BorderLayout).getLayoutComponent(BorderLayout.NORTH) as Container
            val center = (toolbar.layout as BorderLayout).getLayoutComponent(BorderLayout.CENTER) as Container
            val checkBox = center.components.single() as JBCheckBox
            assertEquals("debug-tools-initialize-web-context", checkBox.name)
            assertFalse(checkBox.isSelected)
            assertNull(checkBox.toolTipText)
            assertFalse(panel.getFormData().initializeWebContext)
            checkBox.doClick()
            assertTrue(panel.getFormData().initializeWebContext)
        } finally {
            panel.dispose()
        }
    }

    fun testHeaderSettingsDoNotShowRequestInitializationOption() {
        val header = HeaderTablePanel(project)
        val toolbar = (header.layout as BorderLayout).getLayoutComponent(BorderLayout.NORTH) as Container
        val center = (toolbar.layout as BorderLayout).getLayoutComponent(BorderLayout.CENTER) as Container
        assertEquals(0, center.componentCount)
    }

    fun testRestoringFormDataCanEnableAndClearTheFlag() {
        val panel = requestPanel()
        try {
            val initial = panel.getFormData()
            panel.restoreFormData(initial.copy(initializeWebContext = true))
            assertTrue(panel.getFormData().initializeWebContext)
            panel.restoreFormData(initial)
            assertFalse(panel.getFormData().initializeWebContext)
        } finally {
            panel.dispose()
        }
    }

    fun testMethodCachePersistsFlagAndOldCacheDefaultsToDisabled() {
        val cache = ParamCache(initializeWebContext = true)
        val restored = DebugToolsJsonUtils.toBean(DebugToolsJsonUtils.toJsonStr(cache), ParamCache::class.java)
        assertTrue(restored.initializeWebContext)
        assertFalse(DebugToolsJsonUtils.toBean("{}", ParamCache::class.java).initializeWebContext)
    }

    fun testSavedMethodAndHistoryRestorePreserveTheCheckbox() {
        val file = myFixture.configureByText(
            "WebContextFixture.java", "package demo; public class WebContextFixture { public void run() {} }"
        ) as PsiJavaFile
        val psiClass = file.classes.single()
        val method = psiClass.findMethodsByName("run", false).single()
        val setting = DebugToolsGlobalSettingState.getInstance()
        val cacheKey = DebugToolsActionUtil.genCacheKey(psiClass, method)
        setting.putMethodParamCache(cacheKey, ParamCache(paramContent = "{}"))
        fun context() = MethodDataContext(ClassDataContext(psiClass), method)
        val panel = MethodInvokePanel(project, context())
        try {
            val checkBox = findCheckbox(panel)!!
            assertFalse(checkBox.isSelected)
            checkBox.doClick()
            panel.saveCurrentRequest()
            assertTrue(setting.getMethodParamCache(cacheKey).initializeWebContext)
            val reopened = MethodInvokePanel(project, context())
            try {
                assertTrue(findCheckbox(reopened)!!.isSelected)
            } finally {
                reopened.dispose()
            }
            val record = InvokeRecordDTO(parameterJson = "{}").apply {
                formatRunDTO(RunDTO().apply { isInitializeWebContext = true })
            }
            panel.restoreFromRecord(record)
            assertTrue(checkBox.isSelected)
            // 旧记录没有这个字段，回填时必须清除上一条记录的启用状态。
            record.runDTOJson = "{}"
            panel.restoreFromRecord(record)
            assertFalse(checkBox.isSelected)
        } finally {
            panel.dispose()
            setting.methodParamCache.remove(cacheKey)
        }
    }

    fun testProtocolPreservesExplicitFlagAndOldRequestsKeepHeaderRule() {
        val bytes = Unpooled.buffer()
        try {
            RunTargetMethodRequestPacket(RunDTO().apply { isInitializeWebContext = true }).binarySerialize(bytes)
            val received = RunTargetMethodRequestPacket().apply { binaryDeserialization(bytes) }.runDTO
            assertTrue(received.isInitializeWebContext)
            assertTrue(received.shouldInitializeWebContext())
            val oldRequest = DebugToolsJsonUtils.toBean("{}", RunDTO::class.java)
            assertFalse(oldRequest.shouldInitializeWebContext())
            oldRequest.headers = mapOf("satoken" to "token")
            assertTrue(oldRequest.shouldInitializeWebContext())
        } finally {
            bytes.release()
        }
    }

    private fun requestPanel() = object : QuickDebugRequestPanel(project, "{}") {
        override fun initFormData() = Unit
    }

    private fun findCheckbox(container: Container): JBCheckBox? {
        for (component in container.components) {
            if (component is JBCheckBox && component.name == "debug-tools-initialize-web-context") return component
            if (component is Container) findCheckbox(component)?.let { return it }
        }
        return null
    }
}
