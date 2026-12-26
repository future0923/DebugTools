package io.github.future0923.debug.tools.idea.ui.main

import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import com.intellij.ui.JBSplitter
import com.intellij.ui.components.JBPanel
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.common.enums.PrintResultType
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.ui.tab.ExceptionTabbedPane
import io.github.future0923.debug.tools.idea.ui.tab.RunResult
import java.awt.BorderLayout
import javax.swing.JComponent
import javax.swing.JTextArea

class ResponsePanel(
    private val project: Project,
    private val packet: RunTargetMethodResponsePacket,
    private val connectionId: String? = null
) : JBPanel<ResponsePanel>(BorderLayout()) {

    init {
        border = JBUI.Borders.empty()

        val splitter = JBSplitter(true, 0.28f).apply {
            firstComponent = createHeaderPanel()
            secondComponent = createResultPanel(project, packet, connectionId)
        }

        add(splitter, BorderLayout.CENTER)
    }

    /**
     * 顶部信息区（更像 IDEA）
     */
    private fun createHeaderPanel(): JComponent {
        val statusColor = if (packet.isSuccess)
            JBColor(0x2E7D32, 0x6AAB73)
        else
            JBColor(0xC75450, 0xF2A7A7)

        val statusText = if (packet.isSuccess) "SUCCESS" else "FAILED"

        val paramArea = JTextArea().apply {
            text = packet.methodParameterTypes.joinToString("\n")
            isEditable = false
            border = JBUI.Borders.empty(4)
        }

        return panel {
            group {
                row {
                    label("● $statusText")
                        .applyToComponent {
                            foreground = statusColor
                        }
                }

                row("Application") {
                    textField()
                        .applyToComponent {
                            text = packet.applicationName
                            isEditable = false
                        }
                        .resizableColumn()
                        .align(AlignX.FILL)
                }

                packet.classLoaderIdentity?.let {
                    row("ClassLoader") {
                        textField()
                            .applyToComponent {
                                text = it
                                isEditable = false
                            }
                            .resizableColumn()
                            .align(AlignX.FILL)
                    }
                }

                row("Class") {
                    textField()
                        .applyToComponent {
                            text = packet.className
                            isEditable = false
                        }
                        .resizableColumn()
                        .align(AlignX.FILL)
                }

                row("Method") {
                    textField()
                        .applyToComponent {
                            text = packet.methodName
                            isEditable = false
                        }
                        .resizableColumn()
                        .align(AlignX.FILL)
                }

                row("Parameters") {
                    scrollCell(paramArea)
                        .resizableColumn()
                        .align(AlignX.FILL)
                }
            }
        }.apply {
            border = JBUI.Borders.empty(8)
        }
    }

    companion object {

        /**
         * 创建运行结果区，供弹窗和新版方法调用页复用同一套结果 Tab。
         */
        fun createResultPanel(
            project: Project,
            packet: RunTargetMethodResponsePacket,
            connectionId: String? = null,
            onResultViewed: ((PrintResultType, String) -> Unit)? = null,
        ): JComponent {
            val result = if (packet.isSuccess) {
                RunResult(
                    project,
                    packet.printResult,
                    resolveConnectionId(project, packet, connectionId),
                    packet.offsetPath,
                    packet.traceOffsetPath,
                    packet.resultClassType,
                    onResultViewed,
                )
            } else {
                ExceptionTabbedPane(
                    project,
                    packet.throwable,
                    resolveConnectionId(project, packet, connectionId),
                    packet.offsetPath
                )
            }
            return object : JBPanel<JBPanel<*>>(BorderLayout()), Disposable {
                private var disposed = false

                override fun dispose() {
                    if (disposed) {
                        return
                    }
                    disposed = true
                    (result as? Disposable)?.let { disposable ->
                        Disposer.dispose(disposable)
                    }
                }
            }.apply {
                name = METHOD_RESPONSE_RESULT_PANEL_NAME
                border = JBUI.Borders.empty()
                add(result, BorderLayout.CENTER)
            }
        }

        const val METHOD_RESPONSE_RESULT_PANEL_NAME = "method-response-result-panel"

        /**
         * 页内结果优先使用发起请求时记录的连接，旧弹窗兜底按应用名反查连接。
         */
        private fun resolveConnectionId(
            project: Project,
            packet: RunTargetMethodResponsePacket,
            connectionId: String?
        ): String? {
            if (!connectionId.isNullOrBlank()) {
                return connectionId
            }
            val applicationName = packet.applicationName?.takeIf { it.isNotBlank() } ?: return null
            return ProjectState.getInstance(project)
                .getConnectionInfoByApplicationName(applicationName)
                ?.connectionId
                ?: applicationName
        }
    }
}
