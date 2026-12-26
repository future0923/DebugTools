package io.github.future0923.debug.tools.idea.startup

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.idea.auth.service.IdeaDailyActiveService
import io.github.future0923.debug.tools.idea.auth.service.IdeaAuthService
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpIntegration
import io.github.future0923.debug.tools.idea.search.HttpUrlIndexService
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.util.concurrent.TimeUnit

/**
 * 项目打开时调用
 *
 * @author future0923
 */
class DebugToolsStartupActivity : ProjectActivity {

    /**
     * 启动初始化使用的本地常量。
     *
     * 只保存 coalesce key 和延迟时间，不持有 Project，避免跨项目生命周期引用。
     */
    private companion object {

        /**
         * 项目打开后延迟扫描 HTTP URL 的秒数，给索引和项目模型初始化留出时间。
         */
        private const val STARTUP_SCAN_DELAY_SECONDS = 10L
    }

    /**
     * 项目打开后的统一初始化入口。
     *
     * 这里会重置项目打开时间、启动活跃统计和更新检查，并在运行时尝试注册
     * DebugTools MCP 工具。MCP 注册必须放在启动阶段按需探测，不能通过
     * plugin.xml 静态声明依赖，否则旧 IDE verifier 会扫描到新平台 MCP API。
     * HTTP URL 扫描延迟到项目进入 smart mode 后在后台 read action 执行，
     * 避免项目刚打开时阻塞 EDT 或触碰尚未可用的索引。
     */
    override suspend fun execute(project: Project) {
        ProjectState.getInstance(project).resetProjectOpenTime()
        IdeaDailyActiveService.getInstance().start()
        IdeaAuthService.getInstance().restoreFromTokenAsync(project)
        IdeaAuthService.getInstance().checkUpdateAsync(project, false)
        DebugToolsMcpIntegration.registerProjectTools()
        AppExecutorUtil.getAppScheduledExecutorService().schedule(
            {
                if (project.isDisposed) {
                    return@schedule
                }

                HttpUrlIndexService.getInstance(project).warmUp()
            },
            STARTUP_SCAN_DELAY_SECONDS,
            TimeUnit.SECONDS
        )
    }
}
