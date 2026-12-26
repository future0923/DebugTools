package io.github.future0923.debug.tools.idea.toolwindow.invoke

import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes

/**
 * 方法调用页的多应用自动选择策略。
 *
 * 当同一项目附着多个应用时，不能只按连接列表顺序猜测目标应用。
 * 这里用当前方法所在类的全路径，向每个候选应用询问指定 ClassLoader
 * 是否能加载该类；第一个能加载的 active 应用就是自动选择目标。
 *
 * 用户手动选择优先级由 MethodInvokePanel 控制，本类只负责纯选择判断。
 */
object MethodInvokeApplicationSelector {

    fun select(
        className: String,
        candidates: List<Candidate>,
        hasClass: (Candidate, String, String?) -> Boolean,
    ): Candidate? {
        if (className.isBlank()) {
            return null
        }
        return candidates.firstOrNull { candidate ->
            candidate.active && hasClass(candidate, className, candidate.classLoader?.identity)
        }
    }

    data class Candidate(
        val connectionId: String,
        val active: Boolean,
        val classLoader: AllClassLoaderRes.Item?,
    )
}
