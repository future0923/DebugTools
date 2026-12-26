package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.ide.BrowserUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Font
import java.awt.GridBagLayout
import java.awt.Graphics2D
import java.awt.Image
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.swing.Action
import javax.swing.ImageIcon
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.SwingConstants
import kotlin.math.roundToInt

/**
 * 展示微信群入群文档入口和 QQ 群二维码。
 */
class JoinGroupDialog(project: Project?) : DialogWrapper(project, true) {

    private lateinit var openDocumentButton: JButton

    init {
        title = DebugToolsBundle.message("toolwindow.connection.join.group.title")
        isResizable = false
        init()
        rootPane?.defaultButton = openDocumentButton
    }

    override fun createCenterPanel(): JComponent {
        val root = JBPanel<JBPanel<*>>(BorderLayout(0, 14)).apply {
            border = JBUI.Borders.empty(8, 12)
        }
        root.add(
            JBLabel(DebugToolsBundle.message("toolwindow.connection.join.group.message")).apply {
                horizontalAlignment = SwingConstants.LEFT
            },
            BorderLayout.NORTH,
        )
        root.add(
            JBTabbedPane().apply {
                name = GROUP_TABS_NAME
                addTab(
                    DebugToolsBundle.message("toolwindow.connection.join.group.wechat"),
                    createWechatPanel(),
                )
                addTab(
                    DebugToolsBundle.message("toolwindow.connection.join.group.qq"),
                    createQrImageLabel(QQ_GROUP_RESOURCE),
                )
                // 仅在微信群页将文档入口设为默认按钮，避免在 QQ 群页按回车打开隐藏操作。
                addChangeListener {
                    this@JoinGroupDialog.rootPane?.defaultButton = openDocumentButton.takeIf { selectedIndex == 0 }
                }
            },
            BorderLayout.CENTER,
        )
        return root
    }

    override fun createActions(): Array<Action> = arrayOf(cancelAction)

    /**
     * 通过在线文档提供最新微信群二维码，避免插件内置二维码过期。
     */
    private fun createWechatPanel(): JComponent {
        val content = panel {
            row {
                label(DebugToolsBundle.message("toolwindow.connection.join.group.wechat.title"))
                    .align(AlignX.CENTER)
                    .applyToComponent { font = font.deriveFont(Font.BOLD) }
            }
            row {
                label(DebugToolsBundle.message("toolwindow.connection.join.group.wechat.description"))
                    .align(AlignX.CENTER)
                    .applyToComponent { foreground = JBColor.GRAY }
            }
            row {
                openDocumentButton = button(DebugToolsBundle.message("toolwindow.connection.join.group.wechat.open")) {
                    BrowserUtil.browse(WECHAT_GROUP_URL)
                }.align(AlignX.CENTER).component
            }
            row {
                label(DebugToolsBundle.message("toolwindow.connection.join.group.wechat.browser.hint"))
                    .align(AlignX.CENTER)
                    .applyToComponent {
                        foreground = JBColor.GRAY
                        font = JBUI.Fonts.smallFont()
                    }
            }
        }
        return JBPanel<JBPanel<*>>(GridBagLayout()).apply {
            border = JBUI.Borders.empty(QR_PANEL_PADDING)
            preferredSize = JBUI.size(MAX_IMAGE_WIDTH + QR_PANEL_PADDING * 2, MAX_IMAGE_HEIGHT + QR_PANEL_PADDING * 2)
            add(content)
        }
    }

    private fun createQrImageLabel(resourcePath: String): JComponent {
        val image = loadScaledImage(resourcePath)
        val imageSize = Dimension(image.getWidth(null), image.getHeight(null))
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            border = JBUI.Borders.empty(12)
            background = JBColor.PanelBackground
            // 二维码按最大展示尺寸缩放，避免不同来源图片撑大弹窗。
            preferredSize = JBUI.size(
                imageSize.width + QR_PANEL_PADDING * 2,
                imageSize.height + QR_PANEL_PADDING * 2,
            )
            add(
                JLabel(ImageIcon(image)).apply {
                    preferredSize = imageSize
                    horizontalAlignment = SwingConstants.CENTER
                    verticalAlignment = SwingConstants.CENTER
                },
                BorderLayout.CENTER,
            )
        }
    }

    private fun loadScaledImage(resourcePath: String): Image {
        val resource = requireNotNull(JoinGroupDialog::class.java.getResource(resourcePath)) {
            "Missing join group image resource: $resourcePath"
        }
        val imageIcon = ImageIcon(resource)
        val width = imageIcon.iconWidth
        val height = imageIcon.iconHeight
        val scale = minOf(MAX_IMAGE_WIDTH.toDouble() / width, MAX_IMAGE_HEIGHT.toDouble() / height, 1.0)
        val scaledWidth = (width * scale).roundToInt()
        val scaledHeight = (height * scale).roundToInt()
        val scaledImage = BufferedImage(scaledWidth, scaledHeight, BufferedImage.TYPE_INT_RGB)
        val graphics = scaledImage.createGraphics()
        try {
            graphics.configureSmoothScaling()
            graphics.drawImage(imageIcon.image, 0, 0, scaledWidth, scaledHeight, null)
        } finally {
            graphics.dispose()
        }
        return scaledImage
    }

    companion object {
        const val GROUP_TABS_NAME = "join-group-tabs"
        private const val QR_PANEL_PADDING = 12
        private const val MAX_IMAGE_WIDTH = 420
        private const val MAX_IMAGE_HEIGHT = 420
        private const val WECHAT_GROUP_URL = "https://docs.qq.com/doc/DRkdCWXdBT1hyandw"
        private const val QQ_GROUP_RESOURCE = "/icon/group/qq_group.png"
    }
}

private fun Graphics2D.configureSmoothScaling() {
    setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
    setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
}
