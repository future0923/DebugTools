package io.github.future0923.debug.tools.idea.mcp.tools.runandinvoke

import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.InvokeJavaMethodSchema

/** 复用完整调用参数契约，避免闭环工具丢失 headers、loader、trace 等能力。 */
internal object RunAndInvokeMcpSchema {
    val requiredProperties = InvokeJavaMethodSchema.requiredProperties
    val INPUT_SCHEMA_JSON = InvokeJavaMethodSchema.INPUT_SCHEMA_JSON.trim().removeSuffix("}") + """,
      "sessionName":{"type":"string","description":"Exact debugger session. Required when its PID cannot be matched to the selected connection."},
      "compileBeforeReload":{"type":"boolean"},
      "waitMillis":{"type":"integer","minimum":0,"maximum":120000,"description":"Bounded wait for startup, readiness and HotSwap completion."},
      "operationId":{"type":"string","description":"Resume an existing HotSwap operation without submitting a duplicate."},
      "springReadiness":{"type":"string","enum":["AUTO","REQUIRED","SKIP"],"description":"AUTO waits for Spring startup and permits NO_SPRING_CONTEXT for non-Spring targets; REQUIRED always requires UP; SKIP explicitly bypasses the gate."},
      "allowStart":{"type":"boolean"}, "runConfigurationName":{"type":"string"},
      "allowAttach":{"type":"boolean"}, "pid":{"type":"string"},
      "verifyLogs":{"type":"boolean"}, "verifySql":{"type":"boolean"}
    }"""
}
