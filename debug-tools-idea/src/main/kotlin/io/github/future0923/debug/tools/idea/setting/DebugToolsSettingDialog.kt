package io.github.future0923.debug.tools.idea.setting

import com.intellij.ide.actions.ShowSettingsUtilImpl
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.observable.properties.GraphProperty
import com.intellij.openapi.observable.properties.PropertyGraph
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.ConfigurableGroup
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogPanel
import com.intellij.openapi.ui.TextBrowseFolderListener
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.dsl.builder.*
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import com.intellij.ui.layout.selectedValueMatches
import io.github.future0923.debug.tools.base.enums.PrintSqlType
import io.github.future0923.debug.tools.base.logging.Logger
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.combobox.IgnoreStaticFieldComboBox
import io.github.future0923.debug.tools.idea.ui.dialog.IgnoreSqlConfDialogWrapper
import io.github.future0923.debug.tools.idea.ui.main.TraceMethodPanel
import io.github.future0923.debug.tools.idea.utils.LanguageUtils

/**
 * DebugTools 专属设置窗口，按功能组创建多个 Configurable，存储仍共用全局设置状态。
 */
object DebugToolsSettingDialog {

    fun createConfigurables(project: Project?): Array<DebugToolsSettingPageConfigurable> = arrayOf(
        DebugToolsBasicSettingConfigurable(project),
        DebugToolsHotswapSettingConfigurable(project),
        DebugToolsMethodCallSettingConfigurable(),
        DebugToolsSqlSettingConfigurable(project),
    )

    fun createGroup(configurables: Array<out Configurable>): ConfigurableGroup {
        return DebugToolsConfigurableGroup(configurables)
    }

    fun show(project: Project?, selectedPage: DebugToolsSettingPage = DebugToolsSettingPage.BASIC) {
        val configurables = createConfigurables(project)
        val selectedConfigurable = configurables.firstOrNull { it.page == selectedPage } ?: configurables.first()
        ApplicationManager.getApplication().invokeLater {
            // 为兼容 sinceBuild 覆盖的旧 IDE 版本，继续使用稳定存在的设置弹窗入口。
            @Suppress("DEPRECATION")
            val dialog = ShowSettingsUtilImpl.getDialog(project, listOf(createGroup(configurables)), selectedConfigurable)
            dialog.show()
        }
    }

    class DebugToolsConfigurableGroup(
        private val configurables: Array<out Configurable>,
    ) : ConfigurableGroup {
        override fun getDisplayName(): String = "DebugTools"

        override fun getConfigurables(): Array<Configurable> = configurables.map { it }.toTypedArray()
    }
}

enum class DebugToolsSettingPage(
    val titleKey: String,
) {
    BASIC("setting.basic"),
    HOTSWAP("setting.hotswap"),
    CALL("setting.call"),
    SQL("setting.sql"),
    OTHER("setting.other"),
}

/**
 * 设置子页基类，确保每个页面都能被测试识别并共享同一个全局状态实例。
 */
abstract class DebugToolsSettingPageConfigurable(
    val page: DebugToolsSettingPage,
) : BoundConfigurable(DebugToolsBundle.message(page.titleKey)) {

    protected val globalState: DebugToolsGlobalSettingState = DebugToolsGlobalSettingState.getInstance()
}

private const val COLUMNS_LARGE = 45

open class DebugToolsBasicSettingConfigurable(
    project: Project?,
) : DebugToolsSettingPageConfigurable(DebugToolsSettingPage.BASIC) {

    private lateinit var languageComboBox: ComboBox<LanguageSetting>

    private val agentPathField = TextFieldWithBrowseButton().apply {
        textField.columns = COLUMNS_LARGE
        val descriptor = FileChooserDescriptorFactory.createSingleFileDescriptor("jar").withTitle(
            DebugToolsBundle.message("setting.agent.path.chooser.title")
        )
        addBrowseFolderListener(TextBrowseFolderListener(descriptor, project))
    }

    override fun createPanel(): DialogPanel = panel {
        row(DebugToolsBundle.message("setting.language")) {
            val languageCell = comboBox(
                LanguageSetting.entries,
                textListCellRenderer { it?.displayName }
            ).bindItem(
                { globalState.language },
                { }
            )
            languageComboBox = languageCell.component
        }
        row(DebugToolsBundle.message("setting.log.level")) {
            comboBox(
                Logger.Level.entries,
                textListCellRenderer {
                    it?.name
                        ?.lowercase()
                        ?.replaceFirstChar { c -> c.uppercase() }
                }
            ).bindItem(
                { globalState.logLevel },
                { globalState.logLevel = requireNotNull(it) }
            ).comment(DebugToolsBundle.message("setting.log.level.comment"))
        }
        row(DebugToolsBundle.message("setting.agent.path")) {
            cell(agentPathField)
                .resizableColumn()
                .align(AlignX.FILL)
                .comment(DebugToolsBundle.message("setting.agent.path.comment"))
        }
        group(DebugToolsBundle.message("setting.search.http.url")) {
            row {
                checkBox(DebugToolsBundle.message("setting.search.feign"))
                    .bindSelected(globalState::searchFeignClients)
                    .comment(DebugToolsBundle.message("setting.search.feign.comment"))
            }
            row {
                checkBox(DebugToolsBundle.message("setting.search.library"))
                    .bindSelected(globalState::searchLibrary)
                    .comment(DebugToolsBundle.message("setting.search.library.comment"))
            }
            row {
                checkBox(DebugToolsBundle.message("setting.search.replace.number"))
                    .bindSelected(globalState::searchReplaceNumber)
                    .comment(DebugToolsBundle.message("setting.search.replace.number.comment"))
            }
            row(DebugToolsBundle.message("setting.remove.context.path")) {
                textArea()
                    .rows(3)
                    .columns(COLUMNS_LARGE)
                    .bindText(globalState::removeContextPath)
                    .comment(DebugToolsBundle.message("setting.remove.context.path.comment"))
            }
        }

        onReset {
            languageComboBox.item = globalState.language
            agentPathField.text = globalState.agentPath.orEmpty()
        }
        onApply {
            // 这里只保存用户选择的 agent 路径，版本变更时仍由 loadAgentPath 负责回退到内置 agent。
            val selectedLanguage = languageComboBox.item ?: LanguageSetting.IDE
            val languageChanged = selectedLanguage != globalState.language
            globalState.language = selectedLanguage
            globalState.agentPath = agentPathField.text.takeIf { it.isNotBlank() }
            DebugToolsSettingApplyNotifier.afterGlobalSettingsApplied(languageChanged = languageChanged)
        }
        onIsModified {
            languageComboBox.item != globalState.language ||
                    agentPathField.text != globalState.agentPath.orEmpty()
        }
    }
}

class DebugToolsHotswapSettingConfigurable(
    project: Project?,
) : DebugToolsSettingPageConfigurable(DebugToolsSettingPage.HOTSWAP) {

    private val pluginOptions: Map<String, List<String>> = mapOf(
        "Base" to listOf("JdkPlugin", "Class", "Proxy", "HotSwapper", "WatchResources"),
        "Third Party" to listOf("Spring", "Feign", "MyBatis", "Solon", "Forest", "Freemarker", "Thymeleaf"),
        "Other" to listOf("IntelliJIdea", "HibernateValidator", "EasyExcel", "Gson", "FastJson", "HuTool"),
    )
    private val disablePluginsSetting = DisablePluginsSettingComponent(
        state = globalState,
        pluginOptionsProvider = { pluginOptions }
    )
    private val ignoreStaticFieldSetting: IgnoreStaticFieldComboBox? =
        project?.takeUnless { it.isDisposed }?.let { IgnoreStaticFieldComboBox(it, 260) }

    override fun createPanel(): DialogPanel = panel {
        row {
            checkBox(DebugToolsBundle.message("setting.auto.hotswap"))
                .bindSelected(globalState::autoHotswap)
                .comment(DebugToolsBundle.message("setting.auto.hotswap.comment"))
        }
        row(DebugToolsBundle.message("setting.disable.plugin")) {
            cell(disablePluginsSetting.component)
                .align(AlignX.LEFT)
                .resizableColumn()
        }
        row("") {}.comment(DebugToolsBundle.message("setting.disable.plugin.comment"))
        row(DebugToolsBundle.message("setting.ignore.static.field")) {
            ignoreStaticFieldSetting?.let {
                cell(it.component).resizableColumn()
            }
        }
        row("") {}.comment(DebugToolsBundle.message("setting.ignore.static.field.comment"))

        onReset {
            disablePluginsSetting.reset()
            ignoreStaticFieldSetting?.reset()
        }
        onApply {
            disablePluginsSetting.apply()
            ignoreStaticFieldSetting?.apply()
            DebugToolsSettingApplyNotifier.afterGlobalSettingsApplied()
        }
        onIsModified {
            disablePluginsSetting.isModified() || (ignoreStaticFieldSetting?.isModified() ?: false)
        }
    }
}

class DebugToolsMethodCallSettingConfigurable : DebugToolsSettingPageConfigurable(DebugToolsSettingPage.CALL) {

    private val traceMethodSetting = TraceMethodPanel(traceMethodTextKey = "setting.trace.method.enable")
    private val propertyGraph = PropertyGraph()
    private val methodInvokeOpenModeProperty: GraphProperty<MethodInvokeOpenMode> =
        propertyGraph.property(globalState.methodInvokeOpenMode)
    private val methodInvokeTabLayoutProperty: GraphProperty<MethodInvokeTabLayout> =
        propertyGraph.property(globalState.methodInvokeTabLayout)

    override fun createPanel(): DialogPanel = panel {
        row {
            checkBox(DebugToolsBundle.message("setting.enable.line.marker"))
                .bindSelected(globalState::lineMarkerVisible)
                .comment(DebugToolsBundle.message("setting.enable.line.marker.comment"))
        }
        row {
            checkBox(DebugToolsBundle.message("setting.enable.auto.attach"))
                .bindSelected(globalState::autoAttach)
                .comment(DebugToolsBundle.message("setting.enable.auto.attach.comment"))
        }
        row {
            checkBox(DebugToolsBundle.message("setting.show.parameter.comments"))
                .bindSelected(globalState::parameterCommentInlayVisible)
                .comment(DebugToolsBundle.message("setting.show.parameter.comments.comment"))
        }
        row(DebugToolsBundle.message("setting.gen.json.type")) {
            comboBox(
                GenParamType.entries,
                textListCellRenderer { DebugToolsBundle.message(it?.bundleKey ?: "") }
            ).bindItem(
                getter = { globalState.defaultGenParamType },
                setter = { globalState.defaultGenParamType = it ?: GenParamType.SIMPLE }
            ).comment(DebugToolsBundle.message("setting.gen.json.type.comment"))
        }
        lateinit var methodInvokeOpenModeCell: Cell<ComboBox<MethodInvokeOpenMode>>
        row(DebugToolsBundle.message("setting.method.invoke.open.mode")) {
            methodInvokeOpenModeCell = comboBox(
                MethodInvokeOpenMode.entries,
                textListCellRenderer { DebugToolsBundle.message(it?.bundleKey ?: "") }
            ).bindItem(
                getter = { methodInvokeOpenModeProperty.get() },
                setter = { methodInvokeOpenModeProperty.set(it ?: MethodInvokeOpenMode.TOOL_WINDOW) }
            ).comment(DebugToolsBundle.message("setting.method.invoke.open.mode.comment"))
        }
        row(DebugToolsBundle.message("setting.method.invoke.tab.layout")) {
            comboBox(
                MethodInvokeTabLayout.entries,
                textListCellRenderer { DebugToolsBundle.message(it?.bundleKey ?: "") }
            ).bindItem(
                getter = { methodInvokeTabLayoutProperty.get() },
                setter = { methodInvokeTabLayoutProperty.set(it ?: MethodInvokeTabLayout.SINGLE_ROW) }
            ).comment(DebugToolsBundle.message("setting.method.invoke.tab.layout.comment"))
        }.enabledIf(
            methodInvokeOpenModeCell.component.selectedValueMatches { it == MethodInvokeOpenMode.TOOL_WINDOW }
        )
        group(DebugToolsBundle.message("setting.invoke.record")) {
            row {
                checkBox(DebugToolsBundle.message("setting.invoke.record.enabled"))
                    .bindSelected(globalState::invokeRecordEnabled)
                    .comment(DebugToolsBundle.message("setting.invoke.record.enabled.comment"))
            }
            row {
                checkBox(DebugToolsBundle.message("setting.invoke.record.deduplicate.same.method"))
                    .bindSelected(globalState::invokeRecordDeduplicateSameMethod)
                    .comment(DebugToolsBundle.message("setting.invoke.record.deduplicate.same.method.comment"))
            }
            row {
                checkBox(DebugToolsBundle.message("setting.invoke.record.deduplicate.same.parameter"))
                    .bindSelected(globalState::invokeRecordDeduplicateSameParameter)
                    .comment(DebugToolsBundle.message("setting.invoke.record.deduplicate.same.parameter.comment"))
            }
            row(DebugToolsBundle.message("setting.invoke.record.default.view")) {
                comboBox(
                    InvokeRecordDefaultView.entries,
                    textListCellRenderer { DebugToolsBundle.message(it?.bundleKey ?: "") }
                ).bindItem(
                    getter = { globalState.invokeRecordDefaultView },
                    setter = { globalState.invokeRecordDefaultView = it ?: InvokeRecordDefaultView.TREE }
                ).comment(DebugToolsBundle.message("setting.invoke.record.default.view.comment"))
            }
        }
        group(DebugToolsBundle.message("setting.trace.method")) {
            row {
                cell(traceMethodSetting.component)
                    .resizableColumn()
            }
        }

        onReset {
            traceMethodSetting.reset()
            methodInvokeOpenModeProperty.set(globalState.methodInvokeOpenMode)
            methodInvokeTabLayoutProperty.set(globalState.methodInvokeTabLayout)
        }
        onApply {
            traceMethodSetting.apply()
            val tabLayoutChanged = methodInvokeTabLayoutProperty.get() != globalState.methodInvokeTabLayout
            globalState.methodInvokeOpenMode = methodInvokeOpenModeProperty.get()
            globalState.methodInvokeTabLayout = methodInvokeTabLayoutProperty.get()
            DebugToolsSettingApplyNotifier.afterGlobalSettingsApplied(tabLayoutChanged)
        }
        onIsModified {
            traceMethodSetting.isModified() ||
                    methodInvokeOpenModeProperty.get() != globalState.methodInvokeOpenMode ||
                    methodInvokeTabLayoutProperty.get() != globalState.methodInvokeTabLayout
        }
    }
}

class DebugToolsSqlSettingConfigurable(
    private val project: Project?,
) : DebugToolsSettingPageConfigurable(DebugToolsSettingPage.SQL) {

    private val propertyGraph = PropertyGraph()
    private val printSqlProperty: GraphProperty<PrintSqlType> = propertyGraph.property(globalState.printSql)

    override fun createPanel(): DialogPanel = panel {
        lateinit var printSqlCell: Cell<ComboBox<PrintSqlType>>
        row(DebugToolsBundle.message("setting.print.type")) {
            printSqlCell = comboBox(
                listOf(PrintSqlType.PRETTY, PrintSqlType.COMPRESS, PrintSqlType.NO),
                textListCellRenderer { DebugToolsBundle.message(it?.bundleKey ?: "") }
            ).bindItem(
                getter = { printSqlProperty.get() },
                setter = { if (it != null) printSqlProperty.set(it) }
            ).comment(DebugToolsBundle.message("setting.print.type.comment"))
        }

        indent {
            row("") {
                checkBox(DebugToolsBundle.message("setting.print.preserve.block.comments"))
                    .bindSelected(globalState::compressSqlPreserveBlockComments)
                    .comment(DebugToolsBundle.message("setting.print.preserve.block.comment"))
            }
            row("") {
                button(DebugToolsBundle.message("setting.filter.config")) {
                    project?.takeUnless { it.isDisposed }?.let { IgnoreSqlConfDialogWrapper(it).show() }
                }
                    .enabled(project != null && !project.isDisposed)
                    .comment(DebugToolsBundle.message("setting.filter.config.comment"))
            }
            row("") {
                checkBox(DebugToolsBundle.message("setting.save.file"))
                    .bindSelected(globalState::autoSaveSql)
                    .comment(DebugToolsBundle.message("setting.save.file.comment"))
            }
        }.enabledIf(printSqlCell.component.selectedValueMatches { it != PrintSqlType.NO })

        onReset {
            printSqlProperty.set(globalState.printSql)
        }
        onApply {
            globalState.printSql = printSqlProperty.get()
            DebugToolsSettingApplyNotifier.afterGlobalSettingsApplied()
        }
        onIsModified {
            printSqlProperty.get() != globalState.printSql
        }
    }
}

/**
 * 汇总设置应用后的跨项目副作用，避免每个设置子页散落刷新逻辑。
 */
private object DebugToolsSettingApplyNotifier {

    fun afterGlobalSettingsApplied(
        tabLayoutChanged: Boolean = false,
        languageChanged: Boolean = false,
    ) {
        if (tabLayoutChanged) {
            ApplicationManager.getApplication().messageBus
                .syncPublisher(MethodInvokeTabLayoutListener.TOPIC)
                .tabLayoutChanged(DebugToolsGlobalSettingState.getInstance().methodInvokeTabLayout)
        }
        if (languageChanged) {
            ApplicationManager.getApplication().messageBus
                .syncPublisher(DebugToolsLanguageListener.TOPIC)
                .languageChanged()
        }
        ProjectManager.getInstance().openProjects.forEach { project ->
            LanguageUtils.refreshUI(project)
            DebugToolsGlobalSettingState.getInstance().restartCodeAnalyzer(project, "change global setting")
        }
    }
}
