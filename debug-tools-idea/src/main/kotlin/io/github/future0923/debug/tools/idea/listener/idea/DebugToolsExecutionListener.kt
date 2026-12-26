package io.github.future0923.debug.tools.idea.listener.idea

import com.intellij.execution.ExecutionListener
import com.intellij.execution.ShortenCommandLine
import com.intellij.execution.configurations.RunProfile
import com.intellij.execution.process.KillableColoredProcessHandler
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.module.Module
import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.diagnostic.Logger
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.base.hutool.core.io.FileUtil
import io.github.future0923.debug.tools.base.hutool.core.thread.ThreadUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.base.utils.DebugToolsFileUtils
import io.github.future0923.debug.tools.idea.patcher.DebugToolsJavaProgramPatcher
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils
import io.github.future0923.debug.tools.idea.wsl.WslAutoAttachService
import java.io.File

/**
 * 监听 IDEA 运行配置启动，在自动 attach 场景下建立 DebugTools 客户端连接。
 */
class DebugToolsExecutionListener : ExecutionListener {

    /** 在控制台读取线程启动前注册，WSL agent 的 premain 握手不会丢失。 */
    override fun processStarting(executorId: String, env: ExecutionEnvironment, handler: ProcessHandler) {
        if (env.project.isDisposed) return
        WslAutoAttachService.getInstance(env.project).watchProcess(handler)
    }

    override fun processStarted(
        executorId: String,
        env: ExecutionEnvironment,
        handler: ProcessHandler
    ) {
        if (env.project.isDisposed) return
        val wslService = WslAutoAttachService.getInstance(env.project)
        wslService.watchProcess(handler)
        if (wslService.manages(handler)) return
        val silentHandler = handler as? KillableColoredProcessHandler.Silent ?: return
        val runProfile = env.runProfile
        if (!supportsRunProfile(runProfile)) return

        val project = env.project
        val pid = rememberProcessId(handler, silentHandler.process) ?: return

        rememberRunContext(project, runProfile, pid)
        rememberShortenCommandLineIfNeeded(project, runProfile, pid)
        autoAttachIfNeeded(project, pid, runProfile, executorId)
    }

    override fun processTerminated(
        executorId: String,
        env: ExecutionEnvironment,
        handler: ProcessHandler,
        exitCode: Int
    ) {
        if (env.project.isDisposed) return
        val wslService = WslAutoAttachService.getInstance(env.project)
        wslService.finishProcess(handler)
        if (wslService.manages(handler)) return
        if (handler !is KillableColoredProcessHandler.Silent) return
        val runProfile = env.runProfile
        if (!supportsRunProfile(runProfile)) return

        // 终止后的代理进程可能无法再查询 PID，只清理启动时确认过的本地进程。
        val pid = takeProcessId(handler) ?: return
        val projectState = ProjectState.getInstance(env.project)
        projectState.finishLocalAttach(pid)
        projectState.stopLocalConnectionByPid(pid)
        projectState.removeRunContext(pid)
        if (!usesClasspathFile(runProfile)) return
        projectState.removeShortenCommandLine(pid)
    }

    private fun rememberRunContext(
        project: Project,
        runProfile: RunProfile,
        pid: String
    ) {
        val mainClassName = mainClassName(runProfile)
        val configurationModuleName = configurationModule(runProfile)?.name
        ProjectState.getInstance(project).setRunContext(
            pid,
            ProjectState.RunContext(
                mainClassName = mainClassName,
                configurationName = runProfile.name,
                configurationModuleName = configurationModuleName,
                mainClassModuleName = null,
                projectName = project.name,
            )
        )
        rememberMainClassModuleNameAsync(project, pid, mainClassName)
    }

    private fun rememberMainClassModuleNameAsync(
        project: Project,
        pid: String,
        mainClassName: String?,
    ) {
        if (mainClassName.isNullOrBlank()) return
        // 主类查找会访问 Java 索引，等待 smart mode 避免 dumb mode 下抛 IndexNotReadyException。
        ReadAction.nonBlocking<String?> {
            findMainClassModuleName(project, mainClassName)
        }
            .inSmartMode(project)
            .expireWith(project)
            .submit(AppExecutorUtil.getAppExecutorService())
            .onSuccess { moduleName ->
                if (moduleName == null || project.isDisposed) return@onSuccess
                val projectState = ProjectState.getInstance(project)
                val context = projectState.getRunContext(pid) ?: return@onSuccess
                projectState.setRunContext(pid, context.copy(mainClassModuleName = moduleName))
            }
    }

    private fun findMainClassModuleName(project: Project, mainClassName: String): String? {
        val psiClass = JavaPsiFacade.getInstance(project)
            .findClass(mainClassName, GlobalSearchScope.projectScope(project))
        return psiClass?.let { ModuleUtilCore.findModuleForPsiElement(it)?.name }
    }

    private fun autoAttachIfNeeded(
        project: Project,
        pid: String,
        runProfile: RunProfile,
        executorId: String,
    ) {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        if (!settingState.autoAttach) return

        val agentPath = settingState.loadAgentPath(project)
        val mainClassName = mainClassName(runProfile)
        if (!DebugToolsJavaProgramPatcher.requiresStartupAgent(executorId, settingState)) {
            DebugToolsAttachUtils.attachLocal(project, pid, mainClassName, agentPath) {}
            return
        }

        val processStartMillis = processStartMillis(pid)
        ThreadUtil.createThreadFactory(AUTO_ATTACH_THREAD_NAME).newThread {
            waitAutoAttachReadyAndAttach(
                project = project,
                pid = pid,
                mainClassName = mainClassName,
                agentPath = agentPath,
                processStartMillis = processStartMillis,
            )
        }.start()
    }

    private fun waitAutoAttachReadyAndAttach(
        project: Project,
        pid: String,
        mainClassName: String?,
        agentPath: String?,
        processStartMillis: Long,
    ) {
        val pidReadyFile = DebugToolsFileUtils.getAutoAttachFile(pid)
        val legacyReadyFile = DebugToolsFileUtils.getAutoAttachFile()

        repeat(AUTO_ATTACH_RETRY_TIMES) { attempt ->
            ThreadUtil.sleep(AUTO_ATTACH_INTERVAL_MILLIS)

            val readyFile = selectReadyFile(
                pidReadyFile = pidReadyFile,
                legacyReadyFile = legacyReadyFile,
                processStartMillis = processStartMillis,
                allowLegacy = attempt >= LEGACY_READY_FALLBACK_ATTEMPT,
            ) ?: return@repeat
            if (readyFile == pidReadyFile) {
                FileUtil.del(pidReadyFile)
            }

            DebugToolsAttachUtils.attachLocal(
                project,
                pid,
                mainClassName,
                agentPath
            ) {}
            return
        }
    }

    private fun processStartMillis(pid: String): Long {
        val pidValue = pid.toLongOrNull() ?: return System.currentTimeMillis()
        return ProcessHandle.of(pidValue)
            .flatMap { handle -> handle.info().startInstant() }
            .map { instant -> instant.toEpochMilli() }
            .orElseGet(System::currentTimeMillis)
    }

    private fun rememberShortenCommandLineIfNeeded(
        project: Project,
        runProfile: RunProfile,
        pid: String
    ) {
        if (!usesClasspathFile(runProfile)) return

        val mainClassName = mainClassName(runProfile) ?: UNKNOWN_MAIN_CLASS
        ProjectState.getInstance(project).setShortenCommandLine(pid, mainClassName)
    }

    companion object {
        private val LOG = Logger.getInstance(DebugToolsExecutionListener::class.java)
        private val STARTED_PROCESS_ID = Key<String>("DebugTools.startedProcessId")

        /** IJent 等代理进程不保证支持 Process.pid；不可将未知 PID 用于本地附加。 */
        internal fun rememberProcessId(handler: ProcessHandler, process: Process): String? {
            val pid = try {
                process.pid().takeIf { it > 0 }?.toString()
            } catch (e: UnsupportedOperationException) {
                LOG.debug("Process does not expose a local PID: ${process.javaClass.name}", e)
                null
            }
            handler.putUserData(STARTED_PROCESS_ID, pid)
            return pid
        }

        /** PID 归属于本次 handler，消费后清除，避免终止回调重复执行清理。 */
        internal fun takeProcessId(handler: ProcessHandler): String? {
            val pid = handler.getUserData(STARTED_PROCESS_ID)
            handler.putUserData(STARTED_PROCESS_ID, null)
            return pid
        }

        private const val SPRING_BOOT_RUN_CONFIGURATION = "SpringBootApplicationRunConfiguration"
        private const val APPLICATION_CONFIGURATION = "ApplicationConfiguration"

        private const val AUTO_ATTACH_THREAD_NAME = "Auto-Attach"
        private const val AUTO_ATTACH_RETRY_TIMES = 31
        private const val AUTO_ATTACH_INTERVAL_MILLIS = 1000L
        private const val AUTO_ATTACH_READY_FLAG = "1"
        private const val LEGACY_READY_FALLBACK_ATTEMPT = 10

        private const val UNKNOWN_MAIN_CLASS = "unknown"

        /**
         * 优先识别当前 PID 的就绪文件；旧 agent 的全局标记只在等待一段时间后兜底。
         */
        internal fun selectReadyFile(
            pidReadyFile: File,
            legacyReadyFile: File,
            processStartMillis: Long,
            allowLegacy: Boolean,
        ): File? {
            if (pidReadyFile.lastModified() >= processStartMillis &&
                FileUtil.readUtf8String(pidReadyFile) == AUTO_ATTACH_READY_FLAG
            ) {
                return pidReadyFile
            }
            if (!allowLegacy || legacyReadyFile.lastModified() < processStartMillis) {
                return null
            }
            return legacyReadyFile.takeIf {
                FileUtil.readUtf8String(it) == AUTO_ATTACH_READY_FLAG
            }
        }

        internal fun supportsRunProfile(runProfile: Any): Boolean {
            val runProfileClassName = runProfile.javaClass.name
            return StrUtil.endWithIgnoreCase(runProfileClassName, SPRING_BOOT_RUN_CONFIGURATION) ||
                    StrUtil.endWithIgnoreCase(runProfileClassName, APPLICATION_CONFIGURATION)
        }

        internal fun usesClasspathFile(runProfile: Any): Boolean {
            return invokeNoArg(runProfile, "getShortenCommandLine") == ShortenCommandLine.CLASSPATH_FILE
        }

        internal fun mainClassName(runProfile: Any): String? {
            return invokeNoArg(runProfile, "getMainClassName") as? String
        }

        internal fun configurationModule(runProfile: Any): Module? {
            val configurationModule = invokeNoArg(runProfile, "getConfigurationModule")
            return invokeNoArg(configurationModule ?: return null, "getModule") as? Module
        }

        private fun invokeNoArg(target: Any, methodName: String): Any? {
            return runCatching {
                val method = target.javaClass.methods.firstOrNull { method ->
                    method.name == methodName && method.parameterCount == 0
                } ?: return null
                method.invoke(target)
            }.getOrNull()
        }
    }
}
