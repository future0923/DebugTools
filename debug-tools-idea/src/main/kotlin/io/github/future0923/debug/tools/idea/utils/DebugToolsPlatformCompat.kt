package io.github.future0923.debug.tools.idea.utils

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.ComponentManager
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.options.ConfigurableWithId
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import com.intellij.openapi.util.ThrowableComputable
import com.intellij.psi.util.PsiModificationTracker

/**
 * IntelliJ Platform 兼容性封装。
 *
 * 本插件需要同时支持 `sinceBuild` 指定的较旧 IDE 版本和本地编译使用的新 IDE 版本。
 * 某些平台 API 在新版本中才出现，如果业务代码直接调用这些 API，即使编译通过，也可能在旧 IDE
 * 运行时因为找不到方法或类而导致插件加载失败。
 *
 * 因此，所有版本敏感的平台调用都集中放在这里：
 *
 * - 业务代码只依赖本类提供的稳定方法。
 * - 新平台 API 通过反射探测后再调用，避免直接链接。
 * - 旧平台缺少新 API 时，在这里统一回退到兼容实现。
 *
 * 新增 IntelliJ Platform API 前，优先判断它是否可能低于 `sinceBuild` 不可用；
 * 如果有兼容性风险，应在本类中增加封装，而不是在业务代码中直接调用。
 */
object DebugToolsPlatformCompat {

    private const val PLUGIN_MANAGER_CONFIGURABLE_ID = "preferences.pluginManager"

    /**
     * 获取组件或项目上的 service。
     *
     * Kotlin 的 `project.service<T>()` 扩展在不同平台版本上的可用性和链接方式更敏感；
     * 使用 `ComponentManager.getService(Class)` 可以覆盖更老的 IntelliJ Platform 运行时。
     */
    fun <T : Any> service(componentManager: ComponentManager, serviceClass: Class<T>): T {
        return componentManager.getService(serviceClass)
    }

    /**
     * 重新启动当前项目的代码分析。
     *
     * 业务代码通过该方法调用 `DaemonCodeAnalyzer`，后续如果平台 API 发生迁移或签名变化，
     * 只需要在这里调整兼容逻辑。
     */
    fun restartCodeAnalyzer(project: Project) {
        val analyzer = DaemonCodeAnalyzer.getInstance(project)
        restartCodeAnalyzer(analyzer) { restartLegacyCodeAnalyzer(analyzer) }
    }

    /** 新版接受原因对象；反射调用避免让旧 IDE 链接到尚不存在的重载。 */
    internal fun restartCodeAnalyzer(analyzer: Any, legacyRestart: () -> Unit) {
        val restartWithReason = runCatching {
            analyzer.javaClass.getMethod("restart", Any::class.java)
        }.getOrNull()
        if (restartWithReason != null) {
            restartWithReason.invoke(analyzer, "DebugTools PSI refresh")
        } else {
            legacyRestart()
        }
    }

    /** 2023.3 没有带原因重载，只对确有必要的旧版回退抑制弃用警告。 */
    @Suppress("DEPRECATION")
    private fun restartLegacyCodeAnalyzer(analyzer: DaemonCodeAnalyzer) {
        analyzer.restart()
    }

    /**
     * 创建兼容最低支持版本的单文件选择器描述器。
     */
    fun singleFileChooserDescriptor(): FileChooserDescriptor {
        return FileChooserDescriptor(true, false, false, false, false, false)
    }

    /**
     * 打开 IDE 插件管理页。
     *
     * 插件设置页在中文环境中展示为“插件”，直接按 `Plugins` 展示名查找不稳定。
     * 使用公开的 predicate 重载按固定 configurable ID 定位页面，避免依赖展示名和平台内部 API。
     */
    fun openIdePluginManager(project: Project) {
        ShowSettingsUtil.getInstance().showSettingsDialog(
            project,
            { configurable ->
                configurable is ConfigurableWithId && configurable.id == PLUGIN_MANAGER_CONFIGURABLE_ID
            },
            {},
        )
    }

    /**
     * 执行阻塞 read action。
     *
     * 用于读取 PSI、索引、项目模型等需要读锁保护的数据。这里保留传统
     * `Application.runReadAction` 调用，避免业务代码直接使用较新平台才提供的
     * `ReadAction.runBlocking` 等 API。
     */
    fun runReadAction(action: () -> Unit) {
        ApplicationManager.getApplication().runReadAction(Runnable { action() })
    }

    /**
     * 获取 Java PSI 结构修改计数。
     *
     * 新版平台已将 `getJavaStructureModificationTracker()` 标记为待移除，因此通过反射调用；
     * 运行时不存在该接口时退回通用 PSI 修改计数，保证索引仍会在代码变化后失效。
     */
    fun javaStructureModificationCount(psiModificationTracker: PsiModificationTracker): Long {
        val javaStructureTracker = runCatching {
            psiModificationTracker.javaClass.methods
                .firstOrNull { method ->
                    method.name == "getJavaStructureModificationTracker" && method.parameterCount == 0
                }
                ?.invoke(psiModificationTracker) as? ModificationTracker
        }.getOrNull()
        return javaStructureTracker?.modificationCount ?: psiModificationTracker.modificationCount
    }

    /**
     * 在写意图读上下文中执行 UI/editor 模型交互。
     *
     * 新版 IntelliJ Platform 对 EDT 上的 editor 访问检查更严格：即使代码运行在
     * AWT Event Dispatch Thread，也不代表天然拥有 read access。诸如移动 caret、
     * 滚动 editor、读取 editor model 状态等操作，可能会触发平台线程断言，要求当前代码
     * 处于 read action 或 write-intent read action 中。
     *
     * `Application.runWriteIntentReadAction(ThrowableComputable)` 是新平台提供的更贴近 UI
     * 写线程语义的 API，但较旧 IDE 可能不存在该方法。为了避免直接链接新 API，本方法通过
     * 反射探测：
     *
     * - 如果运行时存在 `runWriteIntentReadAction`，优先使用它。
     * - 如果运行时不存在，回退到普通 `runReadAction`，保证旧 IDE 仍可加载插件。
     *
     * 适用场景：EDT 上需要和 editor/model 做轻量交互，但不修改 document/PSI 的代码。
     * 真正修改 document 或 PSI 时，仍应使用对应的 write action / command API。
     */
    fun runWriteIntentReadAction(action: () -> Unit) {
        val application = ApplicationManager.getApplication()
        val runWriteIntentReadAction = runCatching {
            application.javaClass.methods.firstOrNull { method ->
                method.name == "runWriteIntentReadAction" &&
                    method.parameterTypes.contentEquals(arrayOf(ThrowableComputable::class.java))
            }
        }.getOrNull()
        if (runWriteIntentReadAction != null) {
            runWriteIntentReadAction.invoke(application, ThrowableComputable<Unit?, RuntimeException> {
                action()
                null
            })
            return
        }
        application.runReadAction(Runnable { action() })
    }

    /**
     * 刷新 ActionToolbar 的 action 状态。
     *
     * 新平台提供异步刷新 `updateActionsAsync`，旧平台只有同步刷新
     * `updateActionsImmediately`。这里优先反射调用新方法，旧平台自动回退，
     * 避免业务代码直接依赖新平台方法。
     */
    fun updateActions(toolbar: ActionToolbar) {
        val updateActionsAsync = runCatching {
            toolbar.javaClass.getMethod("updateActionsAsync")
        }.getOrNull()
        if (updateActionsAsync != null) {
            updateActionsAsync.invoke(toolbar)
            return
        }
        updateLegacyActions(toolbar)
    }

    /** 旧 IDE 未提供异步入口，保留稳定的同步方法作为兼容回退。 */
    @Suppress("DEPRECATION")
    private fun updateLegacyActions(toolbar: ActionToolbar) {
        toolbar.updateActionsImmediately()
    }
}
