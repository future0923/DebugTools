package io.github.future0923.debug.tools.idea.ui.main

import junit.framework.TestCase.assertEquals
import org.junit.Test

/**
 * 校验 Reactive 聚合路径提示只来自已经收到的真实 JSON 字段。
 */
class StreamAggregatePathSuggesterTest {

    @Test
    fun `builds nested paths from received json objects`() {
        val paths = StreamAggregatePathSuggester.pathsFrom(
            listOf(
                """{"content":"hi","user":{"name":"Ada"},"items":[{"id":1}]}""",
                """{"content":"there","user":{"age":18},"payload":{"done":true}}""",
            )
        )

        assertEquals(
            listOf(
                "$",
                "$.content",
                "$.items",
                "$.items[0]",
                "$.items[0].id",
                "$.payload",
                "$.payload.done",
                "$.user",
                "$.user.age",
                "$.user.name",
            ),
            paths,
        )
    }

    @Test
    fun `incrementally merges paths and reports whether suggestions changed`() {
        val paths = sortedSetOf(StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH)

        assertEquals(true, StreamAggregatePathSuggester.mergePathsFrom("""{"content":"hi"}""", paths))
        assertEquals(false, StreamAggregatePathSuggester.mergePathsFrom("""{"content":"there"}""", paths))
        assertEquals(true, StreamAggregatePathSuggester.mergePathsFrom("""{"payload":{"node":"ok"}}""", paths))

        assertEquals(listOf("$", "$.content", "$.payload", "$.payload.node"), paths.toList())
    }

    @Test
    fun `adds event type scoped path suggestions`() {
        val paths = sortedSetOf(StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH)

        assertEquals(
            true,
            StreamAggregatePathSuggester.mergePathsFrom(
                rawJson = """{"content":"hi","payload":{"node":"ok"}}""",
                paths = paths,
                eventType = "agent_delta",
            )
        )

        assertEquals(
            listOf(
                "$",
                "$.content",
                "$.payload",
                "$.payload.node",
                "$[agent_delta]",
                "$[agent_delta].content",
                "$[agent_delta].payload",
                "$[agent_delta].payload.node",
            ),
            paths.toList(),
        )
    }

    @Test
    fun `limits generated path count`() {
        val json = buildString {
            append("{")
            repeat(StreamAggregatePathSuggester.MAX_PATH_COUNT + 20) { index ->
                if (index > 0) append(",")
                append("\"field").append(index).append("\":").append(index)
            }
            append("}")
        }
        val paths = StreamAggregatePathSuggester.pathsFrom(listOf(json))

        assertEquals(StreamAggregatePathSuggester.MAX_PATH_COUNT, paths.size)
    }
}
