package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.ui.main.ClassDataContext
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext

/**
 * 校验方法调用 Session 在 Host 迁移和真正关闭时的生命周期边界。
 */
class MethodInvokeSessionServiceTest : BasePlatformTestCase() {

    fun testSessionCreatesAndKeepsSinglePanelAcrossHostChanges() {
        val service = MethodInvokeSessionService.getInstance(project)
        val initialSessionCount = service.activeSessionCountForTest()
        val session = service.createSession(createMethodDataContext(), MethodInvokeHostType.DIALOG)
        val panel = session.panel

        session.hostType = MethodInvokeHostType.TOOL_WINDOW
        session.hostType = MethodInvokeHostType.DIALOG

        assertSame(panel, session.panel)
        assertFalse(Disposer.isDisposed(panel))
        assertEquals(initialSessionCount + 1, service.activeSessionCountForTest())
        service.closeSession(session)
        assertEquals(initialSessionCount, service.activeSessionCountForTest())
    }

    fun testClosingSessionDisposesPanelExactlyOnceAndRemovesSession() {
        val service = MethodInvokeSessionService.getInstance(project)
        val initialSessionCount = service.activeSessionCountForTest()
        val session = service.createSession(createMethodDataContext(), MethodInvokeHostType.TOOL_WINDOW)

        service.closeSession(session)
        service.closeSession(session)

        assertTrue(session.disposed)
        assertTrue(Disposer.isDisposed(session.panel))
        assertEquals(initialSessionCount, service.activeSessionCountForTest())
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
