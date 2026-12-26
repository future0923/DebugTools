package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.setting.MethodInvokeTabLayout
import io.github.future0923.debug.tools.idea.setting.MethodInvokeTabLayoutListener
import io.github.future0923.debug.tools.idea.ui.main.ClassDataContext
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext

/**
 * 校验方法调用工作台能响应设置页保存后的布局变更。
 */
class MethodInvokeMainPanelTest : BasePlatformTestCase() {

    fun testAppliesTabLayoutChangePublishedFromSettings() {
        val panel = MethodInvokeMainPanel(project)
        try {
            ApplicationManager.getApplication().messageBus
                .syncPublisher(MethodInvokeTabLayoutListener.TOPIC)
                .tabLayoutChanged(MethodInvokeTabLayout.MULTI_ROW)

            assertEquals(MethodInvokeTabLayout.MULTI_ROW, currentTabLayout(panel))
        } finally {
            panel.dispose()
        }
    }

    fun testOrdinaryOpenReusesSameMethodSession() {
        val panel = MethodInvokeMainPanel(project)
        try {
            val context = createMethodDataContext()

            val first = panel.openOrSelect(context)
            val second = panel.openOrSelect(context)

            assertSame(first, second)
            assertEquals(1, tabTitles(panel).size)
        } finally {
            panel.dispose()
        }
    }

    fun testDockingSameMethodKeepsIndependentSessionsAndStableTitles() {
        val panel = MethodInvokeMainPanel(project)
        val service = MethodInvokeSessionService.getInstance(project)
        try {
            val context = createMethodDataContext()
            val first = service.createSession(context, MethodInvokeHostType.DIALOG)
            val second = service.createSession(context, MethodInvokeHostType.DIALOG)
            val third = service.createSession(context, MethodInvokeHostType.DIALOG)

            panel.dockSession(first)
            panel.dockSession(second)
            panel.dockSession(third)

            assertNotSame(first.panel, second.panel)
            assertEquals(listOf("SessionDemo#hello", "SessionDemo#hello (2)", "SessionDemo#hello (3)"), tabTitles(panel))

            panel.closeTab(second.sessionId)

            assertEquals(listOf("SessionDemo#hello", "SessionDemo#hello (3)"), tabTitles(panel))
            assertTrue(Disposer.isDisposed(second.panel))
            assertFalse(Disposer.isDisposed(first.panel))
            assertFalse(Disposer.isDisposed(third.panel))
        } finally {
            panel.dispose()
        }
    }

    fun testReleaseAndRestoreMovesSamePanelWithoutDisposal() {
        val panel = MethodInvokeMainPanel(project)
        val service = MethodInvokeSessionService.getInstance(project)
        try {
            val session = service.createSession(createMethodDataContext(), MethodInvokeHostType.TOOL_WINDOW)
            panel.dockSession(session)

            val released = panel.releaseSession(session.sessionId)

            assertNotNull(released)
            assertSame(session, released!!.session)
            assertFalse(Disposer.isDisposed(session.panel))
            assertTrue(tabTitles(panel).isEmpty())

            panel.restoreSession(released)

            assertSame(session.panel, panel.openOrSelect(session.methodDataContext))
            assertEquals(listOf(released.displayTitle), tabTitles(panel))
        } finally {
            panel.dispose()
        }
    }

    private fun currentTabLayout(panel: MethodInvokeMainPanel): MethodInvokeTabLayout {
        val field = MethodInvokeMainPanel::class.java.getDeclaredField("currentTabLayout").apply {
            isAccessible = true
        }
        return field.get(panel) as MethodInvokeTabLayout
    }

    private fun tabTitles(panel: MethodInvokeMainPanel): List<String> {
        val field = MethodInvokeMainPanel::class.java.getDeclaredField("tabs").apply {
            isAccessible = true
        }
        val tabs = field.get(panel) as com.intellij.ui.tabs.impl.JBEditorTabs
        return tabs.tabs.map { it.text }
    }

    private fun createMethodDataContext(): MethodDataContext {
        val file = myFixture.configureByText(
            "SessionDemo.java",
            """
                package demo;

                class SessionDemo {
                    String hello(String name) {
                        return name;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val psiClass = file.classes.single()
        return MethodDataContext(ClassDataContext(psiClass), psiClass.methods.single())
    }
}
