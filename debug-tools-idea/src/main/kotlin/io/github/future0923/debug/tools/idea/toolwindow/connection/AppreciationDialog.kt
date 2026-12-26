package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBTabbedPane
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Graphics2D
import java.awt.Image
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.swing.Action
import javax.swing.ImageIcon
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.SwingConstants
import kotlin.math.roundToInt

/**
 * 展示作者赞赏二维码，二维码作为插件资源内置以避免依赖网络。
 */
class AppreciationDialog(project: Project?) : DialogWrapper(project, true) {

    init {
        title = DebugToolsBundle.message("toolwindow.connection.appreciation.title")
        isResizable = false
        init()
    }

    override fun createCenterPanel(): JComponent {
        val root = JBPanel<JBPanel<*>>(BorderLayout(0, 14)).apply {
            border = JBUI.Borders.empty(8, 12)
        }
        root.add(
            JBLabel(DebugToolsBundle.message("toolwindow.connection.appreciation.message")).apply {
                horizontalAlignment = SwingConstants.LEFT
            },
            BorderLayout.NORTH,
        )
        root.add(
            JBTabbedPane().apply {
                name = PAYMENT_TABS_NAME
                addTab(
                    DebugToolsBundle.message("toolwindow.connection.appreciation.wechat"),
                    createQrImageLabel(WECHAT_RESOURCE),
                )
                addTab(
                    DebugToolsBundle.message("toolwindow.connection.appreciation.alipay"),
                    createQrImageLabel(ALIPAY_RESOURCE),
                )
            },
            BorderLayout.CENTER,
        )
        return root
    }

    override fun createActions(): Array<Action> = arrayOf(cancelAction)

    private fun createQrImageLabel(resourcePath: String): JComponent {
        val image = loadScaledImage(resourcePath)
        val imageSize = Dimension(image.getWidth(null), image.getHeight(null))
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            border = JBUI.Borders.empty(12)
            background = JBColor.PanelBackground
            // 放大二维码图片并按图片本身收紧 tab 内容区，减少弹窗里的大片留白。
            preferredSize = JBUI.size(
                imageSize.width + PAYMENT_PANEL_PADDING * 2,
                imageSize.height + PAYMENT_PANEL_PADDING * 2,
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
        val resource = requireNotNull(AppreciationDialog::class.java.getResource(resourcePath)) {
            "Missing appreciation image resource: $resourcePath"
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
        const val PAYMENT_TABS_NAME = "appreciation-payment-tabs"
        private const val PAYMENT_PANEL_PADDING = 12
        private const val MAX_IMAGE_WIDTH = 420
        private const val MAX_IMAGE_HEIGHT = 420
        private const val WECHAT_RESOURCE = "/icon/reward/wechat.jpg"
        private const val ALIPAY_RESOURCE = "/icon/reward/alipay.jpg"
    }
}

private fun Graphics2D.configureSmoothScaling() {
    setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
    setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
}
