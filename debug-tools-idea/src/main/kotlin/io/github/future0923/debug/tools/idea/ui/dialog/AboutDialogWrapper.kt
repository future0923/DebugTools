package io.github.future0923.debug.tools.idea.ui.dialog

import com.intellij.ide.plugins.IdeaPluginDescriptor
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsPluginCompat
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Desktop
import java.awt.Dimension
import java.awt.Font
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.event.ActionEvent
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Properties
import java.util.regex.Matcher
import java.util.regex.Pattern
import javax.swing.Action
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.event.HyperlinkEvent
import javax.swing.text.DefaultCaret

/**
 * About dialog for DebugTools plugin
 *
 * @author caoayu
 */
class AboutDialogWrapper(project: Project?) : DialogWrapper(project, true) {

    private val pluginDesc: IdeaPluginDescriptor? =
        DebugToolsPluginCompat.pluginDescriptor(ProjectConstants.PLUGIN_ID)
    private val appInfo: ApplicationInfo = ApplicationInfo.getInstance()
    private val buildProps = Properties()

    private var issueUrl: String? = null
    private var buildDateCache: String? = null
    private var ideVersionCache: String? = null
    private var ideNameCache: String? = null
    private var buildNumberCache: String? = null

    init {
        try {
            AboutDialogWrapper::class.java.getResourceAsStream(BUILD_INFO_PROPERTIES)?.use {
                buildProps.load(it)
            }
        } catch (_: IOException) {
            // 静默处理，buildProps保持空
        }

        title = DebugToolsBundle.message("about.dialog.title")
        isResizable = false
        init()
    }

    override fun init() {
        super.init()
        setSize(550, 400)
    }

    override fun createCenterPanel(): JComponent {
        val mainPanel = JPanel(BorderLayout(0, 10))
        mainPanel.border = JBUI.Borders.empty(5, 25)
        mainPanel.background = JBColor.WHITE

        val headerPanel = JPanel(BorderLayout(20, 0))
        headerPanel.border = JBUI.Borders.emptyBottom(5)
        headerPanel.background = JBColor.WHITE

        val iconLabel = JLabel(DebugToolsIcons.DebugToolsMax)
        iconLabel.preferredSize = Dimension(64, 64)
        iconLabel.border = JBUI.Borders.emptyTop(6)
        headerPanel.add(iconLabel, BorderLayout.WEST)

        val titlePanel = JPanel()
        titlePanel.layout = BoxLayout(titlePanel, BoxLayout.Y_AXIS)
        titlePanel.background = JBColor.WHITE
        titlePanel.border = JBUI.Borders.emptyTop(8)

        val nameLabel = JLabel(DebugToolsBundle.message("plugin.name"))
        nameLabel.font = nameLabel.font.deriveFont(Font.BOLD, 24f)
        nameLabel.foreground = JBColor.BLACK
        nameLabel.alignmentX = Component.LEFT_ALIGNMENT
        titlePanel.add(nameLabel)

        titlePanel.add(Box.createVerticalStrut(4))

        val versionLabel = JLabel(DebugToolsBundle.message("about.version.label", getVersionInfo()))
        versionLabel.font = versionLabel.font.deriveFont(Font.PLAIN, 14f)
        versionLabel.foreground = JBColor.GRAY
        versionLabel.alignmentX = Component.LEFT_ALIGNMENT
        titlePanel.add(versionLabel)

        headerPanel.add(titlePanel, BorderLayout.CENTER)
        mainPanel.add(headerPanel, BorderLayout.NORTH)

        val htmlPane = JEditorPane()
        htmlPane.contentType = "text/html"
        htmlPane.isEditable = false
        htmlPane.isOpaque = false
        htmlPane.border = JBUI.Borders.empty(10, 20)
        htmlPane.caret = object : DefaultCaret() {
            override fun isVisible(): Boolean = false

            override fun getBlinkRate(): Int = 0
        }

        try {
            htmlPane.text = loadAboutHtml()
        } catch (_: IOException) {
            htmlPane.text = DebugToolsBundle.message("about.html.load.failed")
        }

        htmlPane.addHyperlinkListener { event ->
            if (event.eventType == HyperlinkEvent.EventType.ACTIVATED) {
                val url = event.url?.toString() ?: return@addHyperlinkListener
                try {
                    Desktop.getDesktop().browse(URI.create(url))
                } catch (_: IOException) {
                    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
                    clipboard.setContents(StringSelection(url), null)
                }
            }
        }

        mainPanel.add(htmlPane, BorderLayout.CENTER)
        return mainPanel
    }

    private fun getVersionInfo(): String {
        return pluginDesc?.version ?: ProjectConstants.VERSION
    }

    private fun getInstallDate(): String {
        val pluginPath = pluginDesc?.pluginPath ?: return unknownText()
        return try {
            val actualPath = determineActualPath(pluginPath)
            val attrs = Files.readAttributes(actualPath, BasicFileAttributes::class.java)
            // 使用最后修改时间，因为创建时间在跨平台上不可靠，且更能反映插件的实际安装/更新时间
            val lastModifiedTime = attrs.lastModifiedTime()
            formatDateTime(lastModifiedTime)
        } catch (_: IOException) {
            unknownText()
        }
    }

    /**
     * 确定要读取时间的实际路径
     * 对于 .jar 文件，直接使用文件路径
     * 对于解压目录，尝试使用 plugin.xml 作为参考，否则使用目录本身
     */
    private fun determineActualPath(pluginPath: Path): Path {
        val pathStr = pluginPath.toString()
        if (pathStr.endsWith(".jar") || pathStr.endsWith(".zip")) {
            return pluginPath
        }

        val pluginXml = pluginPath.resolve("plugin.xml")
        if (Files.exists(pluginXml)) {
            return pluginXml
        }

        return pluginPath
    }

    /**
     * 格式化文件时间为字符串
     */
    private fun formatDateTime(fileTime: FileTime): String {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault())
            .format(fileTime.toInstant())
    }

    private fun getRuntimeInfo(): String {
        return System.getProperty("java.version") + " " + System.getProperty("os.arch")
    }

    private fun getVmInfo(): String {
        return System.getProperty("java.vm.name") + " by " + System.getProperty("java.vm.vendor")
    }

    private fun getOsInfo(): String {
        return System.getProperty("os.name") + " " + System.getProperty("os.version")
    }

    private fun getBuildNumber(): String {
        if (buildNumberCache == null) {
            buildNumberCache = appInfo.build.asString()
        }
        return buildNumberCache ?: unknownText()
    }

    private fun getIdeName(): String {
        if (ideNameCache == null) {
            ideNameCache = appInfo.versionName
        }
        return ideNameCache ?: unknownText()
    }

    private fun getIdeVersion(): String {
        if (ideVersionCache == null) {
            // IDE版本应该是IntelliJ IDEA的版本信息，而不是操作系统信息
            ideVersionCache = appInfo.fullVersion
        }
        return ideVersionCache ?: unknownText()
    }

    private fun getIssueUrl(): String {
        if (issueUrl == null) {
            val issueBody = StringBuilder()
            issueBody.append("## Environment Information\n\n")
            issueBody.append("**DebugTools Plugin:** ").append(getVersionInfo()).append("\n")
            issueBody.append("**IDE:** ").append(getIdeName()).append("\n")
            issueBody.append("**IDE Version:** ").append(getIdeVersion()).append("\n")
            issueBody.append("**OS:** ").append(getOsInfo()).append("\n")
            issueBody.append("---\n\n")
            issueBody.append("**Please describe the problem in detail below:**\n\n")

            val encodedBody = URLEncoder.encode(issueBody.toString(), StandardCharsets.UTF_8)
            issueUrl = "https://github.com/future0923/debug-tools/issues/new?body=$encodedBody"
        }
        return issueUrl.orEmpty()
    }

    private fun getBuildDate(): String {
        if (buildDateCache == null) {
            buildDateCache = buildProps.getProperty("build.date", unknownText())
        }
        return buildDateCache ?: unknownText()
    }

    private fun loadAboutHtml(): String {
        val inputStream = javaClass.getResourceAsStream(ABOUT_HTML_PATH)
            ?: throw IOException("About HTML file not found")
        var html = inputStream.use { String(it.readAllBytes(), StandardCharsets.UTF_8) }

        html = html.replace($$"${version}", getVersionInfo())
            .replace($$"${githubUrl}", GITHUB_URL)
            .replace($$"${docsUrl}", DOCS_URL)
            .replace($$"${marketplaceUrl}", MARKETPLACE_URL)
            .replace($$"${issueUrl}", getIssueUrl())
            .replace($$"${installDate}", getInstallDate())
            .replace($$"${runtimeVersion}", getRuntimeInfo())
            .replace($$"${vmInfo}", getVmInfo())
            .replace($$"${osInfo}", getOsInfo())
            .replace($$"${ideName}", getIdeName())
            .replace($$"${ideVersion}", getIdeVersion())
            .replace($$"${buildNumber}", getBuildNumber())
            .replace($$"${buildDate}", getBuildDate())

        val pattern = Pattern.compile("\\$\\{([a-zA-Z0-9_.-]+)}")
        val matcher = pattern.matcher(html)

        val sb = StringBuilder()
        while (matcher.find()) {
            val key = matcher.group(1)
            val replacement = try {
                DebugToolsBundle.message(key)
            } catch (_: Exception) {
                $$"${$$key}"
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement))
        }
        matcher.appendTail(sb)
        return sb.toString()
    }

    override fun createActions(): Array<Action> {
        return arrayOf(CancelActionWrapper())
    }

    /**
     * Custom Cancel action with modern styling
     */
    private inner class CancelActionWrapper : DialogWrapperAction(
        DebugToolsBundle.message("action.close")
    ) {
        init {
            putValue(MNEMONIC_KEY, 'C'.code)
        }

        override fun doAction(e: ActionEvent) {
            close(CLOSE_EXIT_CODE)
        }
    }

    private fun unknownText(): String {
        return DebugToolsBundle.message("about.unknown")
    }

    companion object {
        private const val GITHUB_URL = "https://github.com/future0923/debug-tools"
        private const val DOCS_URL = "https://debug-tools.cc"
        private const val ABOUT_HTML_PATH = "/template/about-content.html"
        private const val BUILD_INFO_PROPERTIES = "/build-info.properties"
        private const val MARKETPLACE_URL = "https://plugins.jetbrains.com/plugin/24463-debugtools/reviews"
    }
}
