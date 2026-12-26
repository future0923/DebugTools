package io.github.future0923.debug.tools.idea.ui.main

import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes

/**
 * 快速调试表单的一次性数据快照。
 */
data class MainPanelData(
    val itemHeaderMap: Map<String, String>,
    val classLoader: AllClassLoaderRes.Item?,
    val paramText: String,
    val xxlJobParam: String,
    val traceMethodDTO: TraceMethodDTO,
    val methodAroundName: String
)
