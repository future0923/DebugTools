package io.github.future0923.debug.tools.idea.setting

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.util.xmlb.XmlSerializerUtil
import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.base.enums.PrintSqlType
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.base.logging.Logger
import io.github.future0923.debug.tools.base.utils.DebugToolsFileUtils
import io.github.future0923.debug.tools.base.utils.DebugToolsLibUtils
import io.github.future0923.debug.tools.base.utils.HotswapIgnoreStaticFieldUtils
import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.action.QuickDebugAction
import io.github.future0923.debug.tools.idea.constant.IdeaPluginProjectConstants
import io.github.future0923.debug.tools.idea.model.InvokeMethodRecordDTO
import io.github.future0923.debug.tools.idea.model.ParamCache
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import kotlinx.io.IOException
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

@Service(Service.Level.APP)
@State(name = "DebugToolsGlobalSettingState", storages = [Storage("DebugToolsGlobalSettingState.xml")])
class DebugToolsGlobalSettingState : PersistentStateComponent<DebugToolsGlobalSettingState> {

    /**
     * agent包版本
     */
    var agentVersion: String? = null

    /**
     * agent包路径
     */
    var agentPath: String? = null

    /**
     * 默认参数生成模式
     */
    var defaultGenParamType: GenParamType = GenParamType.ALL

    /**
     * 是否打印SQL
     */
    var printSql: PrintSqlType = PrintSqlType.NO

    /**
     * 方法上quick debug的可见性
     */
    var lineMarkerVisible: Boolean = true

    /**
     * 快速调试参数注释默认可见性
     */
    var parameterCommentInlayVisible: Boolean = true

    /**
     * 插件日志级别
     */
    var logLevel: Logger.Level = Logger.Level.INFO

    /**
     * 匹配URL时移除ContextPath信息
     */
    var removeContextPath: String = ""

    /**
     * 是否自动附着当前项目启动的应用
     */
    var autoAttach: Boolean = false

    /**
     * 是否监听 class 文件变化并自动热重载。
     */
    var autoHotswap: Boolean = false

    /**
     * 是否保存 SQL 日志。
     */
    var autoSaveSql: Boolean = false

    /**
     * 压缩打印 SQL 时，是否保留 块注释
     */
    var compressSqlPreserveBlockComments: Boolean = true

    /**
     * 追踪方法信息
     */
    var traceMethodDTO: TraceMethodDTO? = null

    /**
     * 搜索Feign接口请求
     */
    var searchFeignClients: Boolean = true

    /**
     * 搜索类型
     */
    var searchLibrary: Boolean = true

    /**
     * 搜索替换数字为{}
     */
    var searchReplaceNumber: Boolean = true

    /**
     * 从代码方法入口打开调用页面时使用的承载方式。
     */
    var methodInvokeOpenMode: MethodInvokeOpenMode = MethodInvokeOpenMode.TOOL_WINDOW

    /**
     * 方法调用工作台页签默认展示方式。
     */
    var methodInvokeTabLayout: MethodInvokeTabLayout = MethodInvokeTabLayout.SINGLE_ROW

    /**
     * 调用历史是否按同一方法去重。
     */
    var invokeRecordEnabled: Boolean = true

    /**
     * 调用历史默认展示方式。
     */
    var invokeRecordDefaultView: InvokeRecordDefaultView = InvokeRecordDefaultView.TREE

    /**
     * 调用历史是否按同一方法去重。
     */
    var invokeRecordDeduplicateSameMethod: Boolean = false

    /**
     * 调用历史是否按同一方法和参数去重。
     */
    var invokeRecordDeduplicateSameParameter: Boolean = false

    /**
     * 禁用的hotswap插件
     */
    var disablePlugins: MutableSet<String> = linkedSetOf()

    /**
     * 调用方法参数缓存
     */
    var methodParamCache: MutableMap<String, String> = ConcurrentHashMap()

    /**
     * 全局请求头信息
     */
    var globalHeader: MutableMap<String, String> = ConcurrentHashMap()

    /**
     * 远程连接历史，跨项目共享。
     */
    var remoteHosts: MutableMap<String, String> = LinkedHashMap()

    /**
     * 方法Around信息
     * key名字，value路径
     */
    var methodAroundMap: MutableMap<String, String> = LinkedHashMap()

    /**
     * 各应用连接默认选中的 Method Around 脚本名。
     */
    var defaultMethodAroundNameByConnection: MutableMap<String, String> = ConcurrentHashMap()

    var invokeMethodRecordMap: LinkedHashMap<String, InvokeMethodRecordDTO> = LinkedHashMap()

    /**
     * 选中的热重载时忽略哪些静态配置名称
     */
    var ignoreStaticFieldConfName: String? = null

    /**
     * 选中的热重载忽略哪些静态配置信息
     *
     * key:类名
     * value:字段规则
     */
    var ignoreStaticFieldRuleMap: MutableMap<String, Set<String>> = HashMap()

    /**
     * 热重载忽略静态字段
     *
     * key:配置名
     * value:配置文件路径
     */
    var ignoreStaticFieldPathMap: MutableMap<String, String> = LinkedHashMap()

    /**
     * 忽略sql配置文件路径
     */
    var ignoreSqlConfigPath: String? = null

    /**
     * 插件语言设置
     */
    var language: LanguageSetting = LanguageSetting.IDE

    override fun getState(): DebugToolsGlobalSettingState = this

    override fun loadState(state: DebugToolsGlobalSettingState) {
        XmlSerializerUtil.copyBean(state, this)
    }

    @Synchronized
    fun loadAgentPath(): String = loadAgentPath(null)

    @Synchronized
    fun loadAgentPath(project: Project?): String {
        val currentAgentPath = agentPath
        val needReload = ProjectConstants.DEBUG ||
                ProjectConstants.VERSION != agentVersion ||
                StrUtil.isBlank(currentAgentPath) ||
                currentAgentPath == null ||
                !File(currentAgentPath).exists()

        if (needReload) {
            val inputStream: InputStream? =
                QuickDebugAction::class.java.getResourceAsStream(
                    IdeaPluginProjectConstants.AGENT_JAR_PATH
                )

            if (inputStream == null) {
                DebugToolsNotifierUtil.notifyError(project, "读取代理Jar失败")
                return ""
            }

            try {
                agentPath = DebugToolsFileUtils.getTmpLibFile(
                    inputStream,
                    IdeaPluginProjectConstants.AGENT_TMP_PREFIX + ProjectConstants.VERSION,
                    ".jar"
                ).absolutePath
            } catch (ex: IOException) {
                log.error("读取代理Jar失败", ex)
                DebugToolsNotifierUtil.notifyError(project, "读取代理Jar失败")
                return ""
            }

            agentVersion = ProjectConstants.VERSION
        }

        return agentPath.orEmpty()
    }

    fun clearAgentCache() {
        try {
            FileUtil.clean(DebugToolsLibUtils.getDebugToolsLibDir())
            val homeDir = System.getProperty("user.home")
            val cacheProperties = File("$homeDir/${ProjectConstants.NAME}/${ProjectConstants.CONFIG_FILE}")
            if (cacheProperties.exists()) {
                cacheProperties.delete()
            }
        } catch (_: Exception) {
        }
        agentPath = null
    }

    fun clearMethodParamCache() {
        methodParamCache.clear()
    }

    fun putMethodParamCache(key: String, value: ParamCache) {
        methodParamCache[key] = DebugToolsJsonUtils.toJsonStr(value)
    }

    fun getMethodParamCache(key: String): ParamCache {
        val value = methodParamCache[key]
        if (StrUtil.isBlank(value)) {
            return ParamCache.NULL
        }
        return try {
            val obj = DebugToolsJsonUtils.toBean(value, ParamCache::class.java)
            if (obj.formatContent() != null) obj else ParamCache.NULL
        } catch (_: Exception) {
            ParamCache.NULL
        }
    }

    fun putGlobalHeader(key: String, value: String) {
        if (StrUtil.isNotBlank(key)) {
            globalHeader[key] = value
        }
    }

    fun clearGlobalHeaderCache() {
        globalHeader.clear()
    }

    fun clearAllCache() {
        clearAgentCache()
        clearMethodParamCache()
        clearGlobalHeaderCache()
    }

    fun getDefaultMethodAroundName(connectionId: String?): String? {
        if (StrUtil.isBlank(connectionId)) {
            return null
        }
        return defaultMethodAroundNameByConnection[connectionId]
    }

    fun setDefaultMethodAroundName(connectionId: String?, methodAroundName: String?) {
        if (StrUtil.isBlank(connectionId)) {
            return
        }
        val targetConnectionId = connectionId.orEmpty()
        if (StrUtil.isBlank(methodAroundName)) {
            defaultMethodAroundNameByConnection.remove(targetConnectionId)
            return
        }
        defaultMethodAroundNameByConnection[targetConnectionId] = methodAroundName.orEmpty()
    }

    fun reloadIgnoreStaticFieldByPath(project: Project) {
        ignoreStaticFieldRuleMap =
            HotswapIgnoreStaticFieldUtils.getContentRuleMap(
                ignoreStaticFieldPathMap[ignoreStaticFieldConfName]
            )

        if (project.isDisposed) {
            return
        }
        restartCodeAnalyzer(project, "ignore static filed change")
    }

    fun restartCodeAnalyzer(project: Project, reason: Any) {
        ApplicationManager.getApplication().invokeLater {
            val psiManager = PsiManager.getInstance(project)

            for (vf: VirtualFile in FileEditorManager.getInstance(project).openFiles) {
                val psiFile: PsiFile? = psiManager.findFile(vf)
                if (psiFile != null && psiFile.isValid) {
                    DebugToolsPlatformCompat.restartCodeAnalyzer(project)
                    return@invokeLater
                }
            }
        }
    }

    companion object {
        private val log = Logger.getLogger(DebugToolsGlobalSettingState::class.java)

        fun getInstance(): DebugToolsGlobalSettingState =
            ApplicationManager.getApplication().getService(DebugToolsGlobalSettingState::class.java)
    }
}
