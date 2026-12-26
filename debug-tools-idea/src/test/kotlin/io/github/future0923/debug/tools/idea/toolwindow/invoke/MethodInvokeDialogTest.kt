package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.ui.main.ClassDataContext
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import java.awt.Dimension

/**
 * 校验独立弹窗完整承载方法调用面板并负责其生命周期。
 */
class MethodInvokeDialogTest : BasePlatformTestCase() {

    fun testDialogOwnsFullMethodInvokePanel() {
        val session = sessionService().createSession(createMethodDataContext(), MethodInvokeHostType.DIALOG)
        val dialog = MethodInvokeDialog(project, session)
        val panel = session.panel
        try {
            val centerPanel = dialogHostPanel(dialog)
            assertEquals(Dimension(1100, 800), centerPanel.preferredSize)
            assertEquals(Dimension(760, 560), centerPanel.minimumSize)
            assertFalse(Disposer.isDisposed(panel))
        } finally {
            Disposer.dispose(dialog.disposable)
        }

        assertTrue(Disposer.isDisposed(panel))
    }

    fun testEachDialogCreatesIndependentPanel() {
        val context = createMethodDataContext()
        val firstSession = sessionService().createSession(context, MethodInvokeHostType.DIALOG)
        val secondSession = sessionService().createSession(context, MethodInvokeHostType.DIALOG)
        val firstDialog = MethodInvokeDialog(project, firstSession)
        val secondDialog = MethodInvokeDialog(project, secondSession)
        try {
            assertNotSame(firstSession.panel, secondSession.panel)
        } finally {
            Disposer.dispose(firstDialog.disposable)
            Disposer.dispose(secondDialog.disposable)
        }
    }

    fun testClosingDialogAfterTransferKeepsSessionPanelAlive() {
        val session = sessionService().createSession(createMethodDataContext(), MethodInvokeHostType.DIALOG)
        val dialog = MethodInvokeDialog(project, session)

        dialog.closeAfterTransfer()

        assertFalse(Disposer.isDisposed(session.panel))
        sessionService().closeSession(session)
    }

    private fun sessionService(): MethodInvokeSessionService =
        MethodInvokeSessionService.getInstance(project)

    private fun dialogHostPanel(dialog: MethodInvokeDialog): javax.swing.JComponent {
        val field = MethodInvokeDialog::class.java.getDeclaredField("hostPanel").apply {
            isAccessible = true
        }
        return field.get(dialog) as javax.swing.JComponent
    }

    private fun createMethodDataContext(): MethodDataContext {
        val file = myFixture.configureByText(
            "DialogDemo.java",
            """
                package demo;

                class DialogDemo {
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
