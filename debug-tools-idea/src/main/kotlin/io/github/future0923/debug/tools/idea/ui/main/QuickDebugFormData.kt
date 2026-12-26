package io.github.future0923.debug.tools.idea.ui.main

import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes

/**
 * @author future0923
 */
data class QuickDebugFormData(
    val itemHeaderMap: Map<String, String>,
    val classLoader: AllClassLoaderRes.Item?,
    val paramText: String,
    val xxlJobParam: String,
    val traceMethodDTO: TraceMethodDTO,
    val methodAroundName: String,
    val streamDisplayConfig: StreamDisplayConfig = StreamDisplayConfig(),
    val initializeWebContext: Boolean = false,
)

/**
 * 流式响应的 IDEA 侧展示偏好，只影响 ToolWindow 展示，不参与远端方法执行协议。
 */
data class StreamDisplayConfig(
    val defaultView: StreamDefaultView = StreamDefaultView.EVENTS,
    val aggregatePath: String = DEFAULT_STREAM_AGGREGATE_PATH,
) {
    companion object {
        const val DEFAULT_STREAM_AGGREGATE_PATH = "$"
    }
}

enum class StreamDefaultView {
    EVENTS,
    AGGREGATE;

    val bundleKey: String
        get() = when (this) {
            EVENTS -> "main.panel.stream.default.events"
            AGGREGATE -> "main.panel.stream.default.aggregate"
        }
}
