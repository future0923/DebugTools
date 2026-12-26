package io.github.future0923.debug.tools.idea.patcher

import com.intellij.execution.CantRunException
import com.intellij.execution.Executor
import com.intellij.execution.configurations.JavaParameters
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.RunProfile
import com.intellij.execution.runners.JavaProgramPatcher
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.config.AgentArgs
import io.github.future0923.debug.tools.base.enums.PrintSqlType
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.util.BooleanUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.base.utils.DebugToolsExecUtils
import io.github.future0923.debug.tools.base.utils.DebugToolsFileUtils
import io.github.future0923.debug.tools.idea.runner.HotswapDebugExecutor
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DcevmUtils
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import io.github.future0923.debug.tools.idea.utils.IgnoreSqlConfUtils
import io.github.future0923.debug.tools.idea.utils.IgnoreStaticFieldConfUtils
import io.github.future0923.debug.tools.idea.wsl.DebugToolsWslTarget
import io.github.future0923.debug.tools.idea.wsl.WslAutoAttachService
import io.github.future0923.debug.tools.idea.wsl.WslStartupProtocol
import java.security.MessageDigest

/**
 * 在 IDEA 启动 Java 进程前注入 DebugTools agent 参数。
 */
class DebugToolsJavaProgramPatcher : JavaProgramPatcher() {

    /**
     * IntelliJ 回调入口；跳过 Maven/Gradle 自身进程，只处理普通 Java 运行配置。
     */
    override fun patchJavaParameters(
        executor: Executor,
        configuration: RunProfile,
        javaParameters: JavaParameters
    ) {
        if (isMavenAndGrade(configuration, javaParameters)) {
            return
        }
        val project = (configuration as? RunConfiguration)?.project ?: return
        val executorId = DebugToolsJavaProgramPatcherContext.currentExecutorId(executor.id)
        applyForConfiguration(executorId, configuration, javaParameters, project)
    }

    private fun isMavenAndGrade(configuration: RunProfile, javaParameters: JavaParameters): Boolean {
        val configurationClassName = configuration.javaClass.name
        return configurationClassName == "org.jetbrains.idea.maven.execution.MavenRunConfiguration" ||
                configurationClassName == "org.jetbrains.plugins.gradle.service.execution.GradleRunConfiguration" ||
                javaParameters.mainClass == "org.codehaus.classworlds.Launcher" ||
                javaParameters.mainClass == "org.codehaus.plexus.classworlds.launcher.Launcher"
    }

    /** 先按功能决定是否注入 agent，普通运行不读取 JDK 或解压 agent。 */
    internal fun applyForConfiguration(
        executorId: String,
        configuration: RunProfile,
        javaParameters: JavaParameters,
        project: Project,
        settingState: DebugToolsGlobalSettingState = DebugToolsGlobalSettingState.getInstance(),
    ) {
        val startupAgentRequired = requiresStartupAgent(executorId, settingState)
        if (!startupAgentRequired && !settingState.autoAttach) return
        val wslTarget = DebugToolsWslTarget.detect(javaParameters)
        // 本机继续沿用动态 attach；WSL 必须在启动时由 Linux JVM 自己加载 agent。
        if (!startupAgentRequired && wslTarget == null) return
        log.debug("Applying DebugTools agent to configuration ${configuration.name}")

        val hotswap = HotswapDebugExecutor.EXECUTOR_ID == executorId
        val agentArgs = AgentArgs().apply {
            server = false.toString()
        }
        // 只有热重载依赖目标 JDK 能力，SQL 和普通附加不触发强制版本检查。
        if (hotswap || settingState.autoHotswap) {
            if (!applyHotswapConfig(
                    project = project,
                    settingState = settingState,
                    javaParameters = javaParameters,
                    agentArgs = agentArgs,
                )) return
        }

        val agentPath = settingState.loadAgentPath(project)
        if (agentPath.isBlank()) return
        agentArgs.printSql = settingState.printSql.type
        if (PrintSqlType.isPrint(settingState.printSql.type)) {
            // 兼容旧项目内配置，同时把实际配置文件路径传给 agent。
            IgnoreSqlConfUtils.importLegacyConfigIfMissing(project)
            val ignoreSqlConfigPath = IgnoreSqlConfUtils.getConfigFilePath()
            if (StrUtil.isNotBlank(ignoreSqlConfigPath) && FileUtil.exist(ignoreSqlConfigPath)) {
                settingState.ignoreSqlConfigPath = ignoreSqlConfigPath
                agentArgs.ignoreSqlConfigPath = ignoreSqlConfigPath
            }
        }

        agentArgs.logLevel = settingState.logLevel
        agentArgs.traceSql = isTraceSqlEnabled(settingState).toString()
        agentArgs.autoAttach = settingState.autoAttach.toString()
        applySqlHistoryContext(agentArgs, project, configuration)
        applySqlSaveConfig(agentArgs, settingState)
        applyBlockCommentsConfig(agentArgs, settingState)

        var targetAgentPath = agentPath
        if (wslTarget != null) {
            agentArgs.applicationName = mainClassName(configuration) ?: javaParameters.mainClass ?: configuration.name
            try {
                val (session, linuxAgentPath) = WslAutoAttachService.getInstance(project)
                    .prepare(wslTarget, agentPath, agentArgs, settingState.autoAttach)
                targetAgentPath = linuxAgentPath
                javaParameters.vmParametersList.add("-D${WslStartupProtocol.STARTUP_PROPERTY}=${session.files.startupId}")
            } catch (error: Exception) {
                log.warn("Unable to prepare DebugTools agent in WSL", error)
                DebugToolsNotifierUtil.notifyError(project, DebugToolsBundle.message("error.wsl.prepare.failed", wslTarget.distribution, error.message.orEmpty()))
                return
            }
        } else if (settingState.autoAttach) {
            FileUtil.writeUtf8String("0", DebugToolsFileUtils.getAutoAttachFile())
        }
        javaParameters.vmParametersList.add("-javaagent:$targetAgentPath=${agentArgs.format()}")
    }

    /**
     * 按 JDK 版本准备热部署所需 JVM 参数和 agent 配置。
     */
    private fun applyHotswapConfig(
        project: Project,
        settingState: DebugToolsGlobalSettingState,
        javaParameters: JavaParameters,
        agentArgs: AgentArgs,
    ): Boolean {
        val jdkPath = try {
            javaParameters.jdkPath
        } catch (e: CantRunException) {
            DebugToolsNotifierUtil.notifyError(project, e.message ?: "")
            return false
        }
        val jdkVersion = DcevmUtils.getJdkVersion(jdkPath, javaParameters.jdk?.versionString)
        if (jdkVersion == null) {
            DebugToolsNotifierUtil.notifyError(project, DebugToolsBundle.message("error.runtime.jdk.version", jdkPath))
            return false
        }
        when {
            jdkVersion.startsWith("17") || jdkVersion.startsWith("21") -> {
                javaParameters.vmParametersList.add("-XX:+EnableDynamicAgentLoading")
            }
            jdkVersion.startsWith("25") -> {
                javaParameters.vmParametersList.add("-XX:+EnableDynamicAgentLoading")
                javaParameters.vmParametersList.add("--enable-native-access=ALL-UNNAMED")
            }
        }
        when {
            jdkVersion.startsWith("11") ||
                    jdkVersion.startsWith("17") ||
                    jdkVersion.startsWith("21") ||
                    jdkVersion.startsWith("25") -> {
                agentArgs.hotswap = true.toString()
                javaParameters.vmParametersList.add("-XX:+AllowEnhancedClassRedefinition")
                addVm(javaParameters)
            }

            jdkVersion.startsWith("1.8") -> {
                if (DcevmUtils.isDcevmInstalledLikeAltJvm(jdkPath)) {
                    agentArgs.hotswap = true.toString()
                    javaParameters.vmParametersList.add("-XXaltjvm=dcevm")
                }
                if (!DcevmUtils.isDCEVMPresent(jdkPath)) {
                    DebugToolsNotifierUtil.notifyError(project, DebugToolsBundle.message("error.hotswap.dcevm.missing"))
                    return false
                }
                try {
                    DebugToolsExecUtils.findToolsJarNoCheckVersion(jdkPath)
                } catch (_: Exception) {
                    DebugToolsNotifierUtil.notifyError(
                        project,
                        DebugToolsBundle.message("error.hotswap.tools.jar.missing")
                    )
                    return false
                }
            }

            else -> {
                DebugToolsNotifierUtil.notifyError(project, DebugToolsBundle.message("error.hotswap.jdk.unsupported", jdkVersion))
                return false
            }
        }

        val confName = settingState.ignoreStaticFieldConfName
        if (StrUtil.isNotBlank(confName)) {
            IgnoreStaticFieldConfUtils.importLegacyConfigsIfMissing(project)
            val pathMap = IgnoreStaticFieldConfUtils.loadConfigPathMap()
            settingState.ignoreStaticFieldPathMap.clear()
            settingState.ignoreStaticFieldPathMap.putAll(pathMap)
            val path = pathMap[confName]
            if (StrUtil.isNotBlank(path) && FileUtil.exist(path)) {
                agentArgs.ignoreStaticFieldPath = path
            }
        }

        val disabledPlugins = settingState.disablePlugins
        agentArgs.disabledPlugins = disabledPlugins.joinToString(
            separator = AgentArgs.DISABLED_PLUGINS_SPLIT_CHAR
        )
        applyAutoHotswapConfig(agentArgs, settingState)
        return true
    }

    companion object {
        private val log = Logger.getInstance(DebugToolsJavaProgramPatcher::class.java)

        /**
         * 判断本次启动是否会通过 -javaagent 预加载功能模块，供启动监听器选择就绪策略。
         */
        internal fun requiresStartupAgent(
            executorId: String,
            settingState: DebugToolsGlobalSettingState,
        ): Boolean {
            return !PrintSqlType.NO.equals(settingState.printSql) ||
                    HotswapDebugExecutor.EXECUTOR_ID == executorId ||
                    isTraceSqlEnabled(settingState) ||
                    settingState.autoHotswap
        }

        private fun isTraceSqlEnabled(settingState: DebugToolsGlobalSettingState): Boolean {
            val traceMethodDTO = settingState.traceMethodDTO
            return traceMethodDTO != null &&
                    BooleanUtil.isTrue(traceMethodDTO.traceMethod) &&
                    BooleanUtil.isTrue(traceMethodDTO.traceSQL)
        }

        /**
         * 将自动监听 class 文件的开关传递给 agent，默认值保持关闭。
         */
        internal fun applyAutoHotswapConfig(
            agentArgs: AgentArgs,
            settingState: DebugToolsGlobalSettingState,
        ) {
            agentArgs.autoHotswap = settingState.autoHotswap.toString()
        }

        /**
         * 将全局 SQL 保存配置写入 agent 参数，确保运行进程和设置页保持一致。
         */
        internal fun applySqlSaveConfig(agentArgs: AgentArgs, settingState: DebugToolsGlobalSettingState) {
            agentArgs.autoSaveSql = settingState.autoSaveSql.toString()
        }

        /**
         * 将全局 SQL 是否保留块注释配置写入 agent 参数，确保运行进程和设置页保持一致。
         */
        internal fun applyBlockCommentsConfig(agentArgs: AgentArgs, settingState: DebugToolsGlobalSettingState) {
            agentArgs.compressSqlPreserveBlockComments = settingState.compressSqlPreserveBlockComments.toString()
        }

        /**
         * SQL 历史按项目和主类隔离；主类取不到时回退到运行配置名。
         */
        internal fun applySqlHistoryContext(agentArgs: AgentArgs, project: Project, configuration: RunProfile) {
            val context = sqlHistoryContext(
                projectName = project.name,
                projectBasePath = project.basePath,
                configurationName = configuration.name,
                mainClassName = mainClassName(configuration),
            )
            applySqlHistoryContext(agentArgs, context)
        }

        internal fun applySqlHistoryContext(
            agentArgs: AgentArgs,
            projectName: String,
            projectBasePath: String?,
            applicationName: String,
        ) {
            val context = sqlHistoryContext(
                projectName = projectName,
                projectBasePath = projectBasePath,
                configurationName = applicationName,
                mainClassName = applicationName,
            )
            applySqlHistoryContext(agentArgs, context)
        }

        private fun applySqlHistoryContext(agentArgs: AgentArgs, context: SqlHistoryContext) {
            setAgentArgIfPresent(agentArgs, "projectName", context.projectName)
            setAgentArgIfPresent(agentArgs, "projectPathHash", context.projectPathHash)
            agentArgs.applicationName = context.applicationName
        }

        internal fun sqlHistoryContext(
            projectName: String,
            projectBasePath: String?,
            configurationName: String,
            mainClassName: String?,
        ): SqlHistoryContext {
            return SqlHistoryContext(
                projectName = projectName,
                projectPathHash = projectBasePath?.takeIf { it.isNotBlank() }?.let(::projectPathHash),
                applicationName = mainClassName?.takeIf { it.isNotBlank() } ?: configurationName,
            )
        }

        internal fun projectPathHash(projectBasePath: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(projectBasePath.toByteArray(Charsets.UTF_8))
            return digest.take(4).joinToString("") { "%02x".format(it) }
        }

        private fun mainClassName(configuration: RunProfile): String? {
            return runCatching {
                configuration.javaClass.methods
                    .firstOrNull { method -> method.name == "getMainClassName" && method.parameterCount == 0 }
                    ?.invoke(configuration) as? String
            }.getOrNull()
        }

        internal data class SqlHistoryContext(
            val projectName: String,
            val projectPathHash: String?,
            val applicationName: String,
        )

        private fun setAgentArgIfPresent(agentArgs: AgentArgs, fieldName: String, value: String?) {
            if (value.isNullOrBlank()) return
            runCatching {
                val field = AgentArgs::class.java.getDeclaredField(fieldName)
                field.isAccessible = true
                field.set(agentArgs, value)
            }
        }

        private fun addVm(javaParameters: JavaParameters) {
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.base/java.lang=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.base/jdk.internal.loader=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.base/java.io=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.desktop/java.beans=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.desktop/com.sun.beans=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.desktop/com.sun.beans.introspect=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.desktop/com.sun.beans.util=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.base/sun.security.action=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.base/java.lang.reflect=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.base/java.net=ALL-UNNAMED")
            javaParameters.vmParametersList.add("--add-opens")
            javaParameters.vmParametersList.add("java.base/sun.nio.ch=ALL-UNNAMED")
        }
    }
}
