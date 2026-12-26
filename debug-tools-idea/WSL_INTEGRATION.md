# Windows IDEA 中的 WSL 自动附着

## 使用方式

1. 在 Windows IDEA 的运行配置中选择 WSL 内的 JDK。支持 `\\wsl.localhost\Debian\...` 和 `\\wsl$\Debian\...` 两种 SDK 路径，发行版以实际选择的 SDK 为准。
2. 在 DebugTools 设置中开启自动附着，然后正常 Run 或 Debug 应用。该选项默认关闭；全部相关功能关闭时，插件不额外检查 JDK、加载 agent 或添加 VM 参数。
3. 插件把 agent 及 SQL/静态字段忽略配置复制到目标发行版独占的 `/tmp/debug-tools-<UUID>` 目录。即使仅开启自动附着，WSL 目标也会在 JVM 启动时预加载 agent。
4. agent 在 Linux 内启动 TCP、HTTP 服务并由操作系统分配端口。IDEA 验证启动 UUID、agent 实例 ID 和目标 PID 后自动显示连接。

JDK 版本和热重载环境检查只发生在使用 DebugTools 热重载执行器，或开启自动热重载时。普通自动附着及 SQL 功能不触发该检查。已经启动且未预加载 agent 的 WSL JVM 不属于这条启动时自动附着流程。

## 实现边界

- Windows 不使用 `VirtualMachine.attach(Linux PID)`、`ProcessHandle.of(Linux PID)` 或 IJent 内部 API。
- `ExecutionListener.processStarting` 在 `startNotify` 之前注册控制台监听，按行处理分块输出。`DEBUG_TOOLS_STARTING_V1` 先关联运行实例；`DEBUG_TOOLS_READY_V1` 携带 Base64 编码的 Java Properties，就绪信息必须符合协议版本、UUID 和端口校验。
- 默认尝试 Windows 的 `127.0.0.1` / `::1` 转发。若端口属于其他实例或不可达，再通过 `wsl.exe --distribution <发行版> --exec hostname -I` 查询目标发行版的 IPv4 地址。HTTP 探测有大小/时间限制，不跟随重定向。
- 只有 HTTP 实例身份核验成功才连接对应 TCP 端口。连接记录使用 WSL 启动 UUID 标识，Linux PID 只作为目标元数据；显式重连也必须匹配原实例。
- 停止应用时取消后台连接、停止该会话 client，并清理独占目录。项目释放时清理连接、监听器、后台任务和尚未绑定的准备文件，不停止其他运行实例。
- 同版本内置 agent 缓存可能来自旧构建，WSL 准备流程直接从当前插件资源复制内置 agent。自定义 agent 必须包含新的启动握手实现，否则在注入前报告错误。

## 源码与验证

插件实现位于 [wsl](src/main/kotlin/io/github/future0923/debug/tools/idea/wsl/)。Agent 端由 [DebugToolsStartupHandshake.java](../debug-tools-attach/src/main/java/io/github/future0923/debug/tools/attach/DebugToolsStartupHandshake.java) 处理握手，Server 回传实际绑定端口。构建 `debug-tools-attach` 时，Maven AntRun 会把新 JAR 复制到插件的 `src/main/resources/lib/` 资源目录，该目录由 Git 忽略。

Kotlin 回归测试覆盖路径识别、分块/超长协议、真实 agent 握手、并行实例隔离、错误身份拒绝、停止前后取消、显式重连及项目服务释放。真实 Windows + WSL 的 UNC 访问和网络转发仍需在对应运行环境中验证。
