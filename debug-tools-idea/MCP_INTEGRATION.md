# DebugTools MCP 集成说明

## 当前方案

DebugTools 只发布一个插件包，不拆 MCP 子插件。MCP Server 是新版 IDE 才有的内置插件，旧版 IDE 没有 `com.intellij.mcpserver.*` API，所以本项目不能在 `plugin.xml` 里声明 `com.intellij.mcpServer` 依赖，也不能在业务代码里直接 `import com.intellij.mcpserver.*`。

当前实现位于：

- `src/main/kotlin/io/github/future0923/debug/tools/idea/mcp/core`
- `src/main/kotlin/io/github/future0923/debug/tools/idea/mcp/tools/invokejavamethod`
- `src/main/kotlin/io/github/future0923/debug/tools/idea/mcp/tools/listattachablejvms`
- `src/main/kotlin/io/github/future0923/debug/tools/idea/mcp/tools/attachlocaljvm`
- `src/main/kotlin/io/github/future0923/debug/tools/idea/startup/DebugToolsStartupActivity.kt`

启动时 `DebugToolsStartupActivity` 调用 `DebugToolsMcpIntegration.registerProjectTools()`。如果当前 IDE 安装并启用了 `com.intellij.mcpServer`，插件通过字符串类名和 JDK dynamic proxy 动态注册 `com.intellij.mcpServer.mcpToolsProvider`；如果没有 MCP Server 插件，则直接跳过。

MCP 包职责划分：

- `mcp/core/DebugToolsMcpIntegration`：只做启动后的 MCP Server 插件探测和 provider 动态注册。
- `mcp/core/DebugToolsMcpConstants`：集中保存 MCP Server 插件 ID、扩展点名、反射类名、toolset 名称和工具名。
- `mcp/core/DebugToolsMcpProviderInvocationHandler`：实现 `McpToolsProvider` 动态代理分发，负责返回 DebugTools 工具列表。
- `mcp/core/DebugToolsMcpToolProxyFactory`：创建不同 MCP tool 的动态代理对象。
- `mcp/core/DebugToolsMcpDescriptorFactory`：创建新版/旧版 descriptor、input schema 和 MCP text/error result。
- `mcp/core/DebugToolsMcpProjectResolver`：从 MCP suspend continuation 中解析当前 Project。
- `mcp/tools/invokejavamethod`：`invoke_java_method` 自己的 schema、参数解析、handler、service 和 result/request 模型。
- `mcp/tools/listattachablejvms`：`list_attachable_jvms` 自己的 schema、handler 和返回模型。
- `mcp/tools/attachlocaljvm`：`attach_local_jvm` 自己的 schema、参数解析、handler、service 和 result/request 模型。

这样做的目的：

- 旧 IDE verifier 看不到 MCP API 的直接字节码引用，兼容校验可以通过。
- 新 IDE 有 MCP Server 时仍能暴露 DebugTools MCP 工具。
- MCP 支持随主插件一起打包到 `dist/DebugTools-<版本号>.zip`。

## 为什么 Exposed Tools 之前看不到

MCP API 在新旧 IDEA 中有差异。

2025.3 及更早的 `McpToolDescriptor` 构造器是：

```text
McpToolDescriptor(String, String, McpToolSchema, McpToolSchema)
```

2026.1 的 `McpToolDescriptor` 构造器是：

```text
McpToolDescriptor(String, String, McpToolCategory, String, McpToolSchema, McpToolSchema)
```

2026.2 为 category 增加了实验性和强制包含标志，并为 descriptor 增加了 title 和 annotations：

```text
McpToolCategory(String, String, boolean, boolean)
McpToolDescriptor(String, String, String, McpToolCategory, String, McpToolSchema, McpToolSchema, ToolAnnotations)
```

当前 DebugTools 工具使用 MCP Server 的默认语义：`title`、`outputSchema` 和 `annotations` 为 `null`，`isExperimental` 和 `alwaysIncluded` 为 `false`。

2026.3 为 category 增加了 `displayName`、`displayDescription`，并在 descriptor 的 `description` 后增加了 `displayDescription`：

```text
McpToolCategory(String, String, boolean, boolean, String, String)
McpToolDescriptor(String, String, String, String, McpToolCategory, String, McpToolSchema, McpToolSchema, ToolAnnotations)
```

新增展示字段均使用平台默认值 `null`，工具 name、category FQN 和稳定 tool FQN 保持原值。
若仅匹配 2026.2 构造器，provider 会在创建第一个工具时抛出异常，导致整个工具列表无法加载。

2026.3 的工具列表计算还会调用挂起入口 `McpToolsProvider.getToolsAsync()`。
JDK dynamic proxy 不会自动执行接口默认实现，因此 provider 必须同时处理 `getTools` 和
`getToolsAsync`，返回同一份非空列表；挂起入口直接返回已计算结果，不再 resume continuation。
工具代理也必须显式保留 `McpTool.isUserConfigurable()` 的平台默认值 `true`，否则工具不能正常参与用户配置。
仅验证 descriptor 构造或静态 verifier 无法覆盖这类问题，需通过真实 MCP 接口验证完整工具列表与可配置性。

新版 Exposed Tools 页面会按 `McpToolCategory` 和 fully qualified name 分组展示。如果构造器签名不匹配，工具加载会失败，页面里就看不到 DebugTools。2026.2 适配前，category 的 2 参数构造器查找失败后又回退到旧 4 参数 descriptor，导致最终只报告了误导性的 legacy `NoSuchMethodException`。

当前代码为每个工具先尝试新版 category descriptor。全部56个工具按用户工作流划分九组，
统一映射在 `DebugToolsMcpWorkflows` 中维护，不再默认把新增工具塞进方法调用组。

- 连接与 JVM：`DebugToolsConnectionsToolset`（7个）
- 运行与热重载：`DebugToolsHotswapToolset`（5个）
- 方法调用：`DebugToolsMethodInvocationToolset`（17个）
- HTTP 调试：`DebugToolsHttpToolset`（3个）
- 脚本与部署：`DebugToolsScriptsAndDeploymentToolset`（5个）
- Spring：`DebugToolsSpringToolset`（4个）
- 运行时诊断：`DebugToolsRuntimeDiagnosticsToolset`（7个）
- 日志与 SQL：`DebugToolsLogsAndSqlToolset`（6个）
- Kubernetes：`DebugToolsKubernetesToolset`（2个）

方法调用包含参数、调用、结果恢复、流、快照、trace和单次调用诊断。
所有现有工具name及FQN保持原值，category FQN独立变化；descriptor工厂显式传入稳定tool FQN，
避免分组调整顺带改变单工具身份。新分类的组级开关应在实际IDE中确认；不声称已迁移宿主未公开的组级设置。
旧 API 无 category 时继续使用原平面工具列表。

当前代码按 2026.3、2026.2、2026.1、2025.3 及更早版本的顺序匹配 descriptor。所有已知签名都不匹配时，异常会列出当前运行时实际暴露的 category 和 descriptor 构造器，避免新版 API 变化被旧版回退异常掩盖。

## 现有 MCP 方法

当前注册 56 个工具，包含连接、调用、HTTP、脚本、部署、流、Spring、SQL、观察、诊断与结果比较。
`ExtendedMcpTools.definitions` 是扩展工具注册入口；原有工具保留独立 handler。
测试 `McpContractExportTest` 从实际注册表导出完整的工具清单和输入契约，见 `build/generated/debug-tools-mcp-contracts.json`。
调用工具前先探测 Agent 的 capabilities，确认其支持对应的 endpoint。

现代工具统一返回 success/data 或 error envelope；历史工具维持旧形状。输出契约覆盖
公共 envelope 和关键执行 payload，不能将宽松历史 schema 视为所有业务结果的完整验证。

AI 调用推荐路径：

- 如果用户已经在 DebugTools UI 手动附着，并且当前项目只有一个 active connection，AI 可以直接调用 `invoke_java_method`。
- 如果当前项目有多个 active connection，AI 调用 `invoke_java_method` 时必须传 `connectionId`，避免调用到错误 JVM。
- 如果不确定当前连接状态，AI 先调用 `list_debug_tools_connections`。
- 如果没有可用连接，AI 调用 `list_attachable_jvms`，让用户或模型选择目标 `pid`，再调用 `attach_local_jvm`，连接可用后再调用 `invoke_java_method`。
- `attach_local_jvm` 通常只需要传 `pid`，不要手写 `attachName`；未传时会按 pid 从当前 JVM 列表解析。
- 目标方法有参数时，AI 优先调用 `generate_method_args_template` 生成 `invoke_java_method.argsJson` 模板，只填充模板里的 `content` 值。
- ClassLoader 恢复优先使用已暴露的 `find_class_loaders`，遍历分页后选择；仅旧插件回退到选定连接的 `/allClassLoader` 和 `/classLoader/hasClass`。多个匹配不得根据名称静默猜测。
- 如果用户要触发 IDEA 原生 `Compile and Reload Modified Files`，AI 调用 `compile_and_reload_modified_files`。该工具要求目标项目存在已附着 Java debugger session；多个 session 时必须传 `sessionName`，否则返回候选 session 名称。

### invoke_java_method

它的输入 schema 在 `tools/invokejavamethod/InvokeJavaMethodSchema.kt` 中维护，必填参数是：

- `className`
- `methodName`

可选参数是：

- `connectionId`
- `parameterTypes`
- `argsJson`
- `headers`
- `xxlJobParam`
- `traceMethodDTO`
- `methodAroundContent`
- `methodAroundName`
- `methodAroundContentIdentity`
- `classLoaderIdentity`
- `timeoutMillis`

这些参数最终会映射到 common 模块的 `RunDTO`：

- `identity`：生成后作为 invocationId 返回，支持超时恢复和流读取。
- `expectedAgentInstanceId`：支持绑定的新 agent 在业务执行前验证；旧 agent 明确返回 LEGACY_ENDPOINT_ONLY。
- `headers`：本次 MCP 调用 header，优先级最高；连接 header 次之；全局 header 最低。合并规则和 UI 调用保持一致。
- `classLoader`：由 `classLoaderIdentity` 或连接当前默认 classLoader 解析得到。
- `targetClassName`：来自 `className`。
- `targetMethodName`：来自 `methodName`。
- `targetMethodParameterTypes`：来自 `parameterTypes`。
- `targetMethodContent`：由 `argsJson` 转成 `Map<String, RunContentDTO>`。
- `xxlJobParam`：来自 `xxlJobParam`，用于 XXL-JOB 参数透传。
- `traceMethodDTO`：来自 `traceMethodDTO`，支持 trace 开关、最大深度、MyBatis、SQL、getter/setter 跳过、业务包过滤和忽略包过滤。
- `methodAroundContent`：来自 `methodAroundContent`，用于 Method Around Java 源码内容。
- `methodAroundName`：来自 `methodAroundName`，按项目 `.idea/DebugTools/MethodAround/<name>.java` 读取已保存脚本；显式 `methodAroundContent` 优先。
- `methodAroundContentIdentity`：来自 `methodAroundContentIdentity`；如果没传但传了 `methodAroundContent`，会自动使用内容 md5，和 UI 调用语义保持一致。

`traceMethodDTO` 当前支持的属性：

- `traceMethod`
- `traceMaxDepth`
- `traceMyBatis`
- `traceSQL`
- `traceSkipStartGetSetCheckBox`
- `traceBusinessPackageRegexp`
- `traceIgnorePackageRegexp`

调用流程：

1. MCP Server 调用动态代理的 `McpTool.call`。
2. `tools/invokejavamethod/DebugToolsMcpToolInvocationHandler.callTool()` 解析 MCP 参数。
3. 通过 `McpCallInfoKt.getProject(Continuation.context)` 取当前 Project。
4. 组装 `DebugToolsMcpInvokeRequest`。
5. 调用 `DebugToolsMcpMethodInvokeService.invokeJavaMethodAsync()`。
6. 等目标 JVM 返回后，用 `McpToolCallResult.text(...)` 或 `McpToolCallResult.error(...)` 回复。

### list_attachable_jvms

它的输入 schema 在 `tools/listattachablejvms/ListAttachableJvmsSchema.kt` 中维护，不需要入参。

返回结构：

- `count`：当前项目可附着 JVM 数量。
- `jvms`：可附着 JVM 列表。
- `jvms[].pid`：JVM 进程 ID。
- `jvms[].displayName`：Attach API 或运行上下文解析出的显示名称。
- `jvms[].attachName`：实际 attach 使用的应用名。
- `jvms[].configurationName`：IDEA 运行配置名称，可能为空。
- `jvms[].moduleName`：IDEA 模块名称，可能为空。
- `jvms[].projectName`：IDEA 项目名称，可能为空。

实现上复用 `DebugToolsAttachUtils.vmList(project)`，因此 MCP 返回结果和 Attach UI 的可附着 JVM 列表保持同一套筛选、shorten command line 和运行配置/模块补全逻辑。

### attach_local_jvm

它的输入 schema 在 `tools/attachlocaljvm/AttachLocalMcpSchema.kt` 中维护，必填参数是：

- `pid`

可选参数是：

- `attachName`

`pid` 是本地 JVM 进程 ID，通常来自 `list_attachable_jvms` 返回的 `jvms[].pid`。`attachName` 为空时，代码会重新调用 `DebugToolsAttachUtils.vmList(project)`，按 pid 找到当前 descriptor 的 `attachName`。这样 MCP 调用和 Attach 弹窗双击/确定按钮使用同一套目标解析逻辑。

调用流程：

1. MCP Server 调用动态代理的 `McpTool.call`。
2. `tools/attachlocaljvm/AttachLocalMcpToolInvocationHandler.callTool()` 解析 MCP 参数。
3. 通过 `McpCallInfoKt.getProject(Continuation.context)` 取当前 Project。
4. 调用 `AttachLocalMcpService.attach(project, request)`。
5. `AttachLocalMcpService` 读取 agent path，并调用 `DebugToolsAttachUtils.attachLocal(project, pid, attachName, agentPath, null)`。
6. 返回 JSON 文本结果。这里的成功表示已触发 attach 流程；目标 JVM socket 最终是否连接成功仍由现有连接状态逻辑处理。

### compile_and_reload_modified_files

它的输入 schema 在 `tools/compileandreloadmodifiedfiles/CompileAndReloadModifiedFilesMcpSchema.kt` 中维护，没有必填参数。

可选参数：

- `projectPath`：当 MCP Server 无法从调用上下文确定 Project，或同时打开多个项目时指定目标项目目录或项目内文件路径。
- `sessionName`：Java debugger session 名称。当前项目只有一个可热重载 session 时可以省略；多个 session 时必须传入。
- `compileBeforeReload`：是否先编译 IDEA Java Debugger HotSwap 跟踪的变更文件/类再热重载。为空时使用 IDEA Java Debugger 当前设置 `COMPILE_BEFORE_HOTSWAP`。这里的变更集合由 IDEA 在调试会话启动后或上一次 reload 后维护，不是 VCS/git modified files。

调用流程：

1. MCP Server 调用动态代理的 `McpTool.call`。
2. `tools/compileandreloadmodifiedfiles/CompileAndReloadModifiedFilesMcpToolInvocationHandler.callTool()` 解析 MCP 参数。
3. 通过 `DebugToolsMcpProjectResolver.project(..., args)` 优先按 `projectPath` 选择 Project，再回退 MCP context/open project。
4. `CompileAndReloadModifiedFilesMcpService` 查找当前项目已附着 Java debugger sessions。
5. 没有 session、多个 session 未指定 `sessionName`、指定 session 不存在时，返回结构化 error result 和可选候选列表。
6. 找到目标 session 后，调用 IDEA Java Debugger 的 `HotSwapUI.getInstance(project).reloadChangedClasses(...)`。该动作使用 IDEA HotSwap 自己跟踪的变更文件/类集合，不基于 VCS/git modified files。实现只直接依赖公开 Java Debugger API，session 和 reload 方法签名在本地反射边界内处理，避免业务代码直接引用 `com.intellij.debugger.impl.*`。
7. 返回 operationId 和真实编译/重载回调状态；仅 SUCCESS 确认完成。REQUESTED、COMPILING、RELOADING、TIMEOUT 必须使用 get_hotswap_operation 继续查询，不能先执行业务调用。classResults 为空仅表示不可用的逐类细节。

## 修改现有 MCP 方法

改 `invoke_java_method` 时通常涉及这些位置：

- 修改入参：更新 `tools/invokejavamethod/InvokeJavaMethodSchema` 和 `DebugToolsMcpInvokeRequest`。
- 修改参数解析：更新 `tools/invokejavamethod/DebugToolsMcpArgumentReader`。
- 修改调用逻辑：更新 `DebugToolsMcpMethodInvokeService`。
- 修改响应处理：确认 `RunTargetMethodResponseHandler` 仍会优先交给 `DebugToolsMcpMethodInvokeService.handleResponse(packet)`。
- 修改测试：更新 `DebugToolsMcpMethodInvokeServiceTest`、`DebugToolsMcpToolsetThreadingTest` 或新增聚焦测试。

注意不要把用户可见 UI 文本写进这里。MCP schema 的 description 是给外部 MCP client 看的协议说明，目前没有走 `DebugToolsBundle.message(...)`。

## 新增一个 MCP 方法

新增方法时建议按这个顺序做：

1. 新工具优先实现 `DebugToolsMcpToolDefinition` 并加入 `ExtendedMcpTools.definitions`，共用后台执行、参数类型检查及错误协议。以下独立 handler 路径保留供旧工具维护。
2. 在 `mcp/tools/<toolname>` 下新增该方法自己的 schema、handler、result/request/service。
3. 扩展 `DebugToolsMcpToolProxyFactory`，为新方法创建 tool proxy，并复用 `DebugToolsMcpDescriptorFactory.createDescriptor(...)`。
4. 让 `ProviderInvocationHandler.getTools` 返回多个 tool，例如 `listOf(invokeJavaMethodTool, listAttachableJvmsTool, newTool)`。
5. 为新方法新增独立 input schema，不要和已有方法混用。
6. 在新 handler 中分发到对应 service。
7. 如果新方法要等待 DebugTools agent 响应，复用 `DebugToolsMcpMethodInvokeService` 的 pending request 模式；如果是即时查询，则直接构造 MCP text/error result。
8. 更新 `DebugToolsMcpPluginConfigTest`，确保仍没有 `plugin.xml` MCP 依赖、没有 `import com.intellij.mcpserver`、没有直接实现 MCP API。
9. 增加聚焦测试覆盖新方法的参数解析、成功响应、失败响应和超时/无项目等错误路径。

DTO 设计规则：

- 如果已有 DTO 字段名本身不准确，例如进程 ID 叫成泛泛的 `id`，优先改原 DTO 字段并同步更新调用方。
- 不要为了把 `id` 改名成 `pid` 这类纯命名差异，新建一个 MCP-only DTO 再复制字段。
- 只有在 MCP 协议确实需要和内部模型表达不同语义、不同字段集合或不同稳定性承诺时，才新增独立 MCP DTO。

新增方法时必须保持这些规则：

- 不要在 `plugin.xml` 加 `com.intellij.mcpServer` depends。
- 不要新增 `src/main/resources/META-INF/debug.tools.mcp.xml`。
- 不要直接 import 或实现 `McpTool`、`McpToolsProvider`、`McpToolDescriptor`、`McpToolset`。
- 不要在字节码里产生 `com/intellij/mcpserver/...` 直接类引用。
- 新版 descriptor 要带 category 和 fully qualified name，旧版 descriptor 要保留回退。

## 验证命令

修改 MCP 后至少跑：

```bash
JENV_VERSION=21 \
JAVA_HOME=/Library/Java/JavaVirtualMachines/jbr_jcef-21.0.6-osx-x64-b631.42/Contents/Home \
./gradlew --offline :test --rerun-tasks \
  --tests io.github.future0923.debug.tools.idea.mcp.DebugToolsMcpPluginConfigTest \
  --tests io.github.future0923.debug.tools.idea.mcp.DebugToolsMcpToolsetThreadingTest \
  --tests io.github.future0923.debug.tools.idea.mcp.DebugToolsMcpMethodInvokeServiceTest \
  --tests io.github.future0923.debug.tools.idea.client.socket.handler.RunTargetMethodResponseHandlerTest \
  --tests io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtilsTest \
  --tests io.github.future0923.debug.tools.idea.toolwindow.connection.ConnectionManagementPanelTest \
  -Pkotlin.daemon.jvmargs=-Xmx2g
```

发布前跑：

```bash
JENV_VERSION=21 \
JAVA_HOME=/Library/Java/JavaVirtualMachines/jbr_jcef-21.0.6-osx-x64-b631.42/Contents/Home \
./gradlew --offline buildPlugin verifyPlugin -Pkotlin.daemon.jvmargs=-Xmx2g
```

还要人工检查：

```bash
unzip -l build/distributions/DebugTools-5.3.0.zip
```

结果应仍是单插件结构，主 jar 位于：

```text
DebugTools/lib/DebugTools-5.3.0.jar
```

不应该出现：

```text
DebugTools.mcp.jar
lib/modules/
```

再检查主 jar 中的 `META-INF/plugin.xml`，只能有常规依赖，不应出现 `com.intellij.mcpServer` 或 `mcpServer.mcpToolsProvider`。

## 常见问题

### 为什么不用 optional dependency

optional dependency 需要额外 descriptor 文件。这个方案容易变成双模块或额外插件内容，且旧版 verifier 仍可能扫描到 MCP API 直接引用。当前方案用运行时动态注册，兼容面更可控。

### 为什么要用字符串类名和反射

因为旧 IDE 没有 MCP API。只要编译产物里出现直接类型引用，旧版 verifier 就可能报 `NoSuchClassError`、`MISSING_DEPENDENCIES` 或兼容性问题。字符串常量不会触发同样的静态链接问题。

### 为什么 `McpTool.call` 要处理 `Continuation`

MCP 的 `call` 是 Kotlin suspend 方法。JDK dynamic proxy 看到的是普通 JVM 方法，最后一个参数是 `Continuation`。代码从 `Continuation.context` 里取 MCP call info，再异步 resume 返回结果。

### 为什么局部 `@Suppress("UNCHECKED_CAST")`

JVM 运行时无法验证 `Continuation<Any>` 的泛型参数。代码先判断它至少是 `Continuation<*>`，再在 MCP 反射边界局部 suppress，避免 unchecked cast 警告散在主流程里。
