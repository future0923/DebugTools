# DebugTools for OpenIDEA

在 OpenIDEA 中调用本机运行中 JVM 的 Java 方法，查看返回值、异常和 Trace，并在同一进程中验证修改后的代码。适配 OpenIDEA 0.1.56（插件 API 1.19）和随包提供的 DebugTools Agent 5.4.1。

## 安装和启动

1. 打开 **Settings → Plugins → ⚙ → Install Plugin from Package File…**，选择 `dist/debug-tools-openidea-0.1.0.oiplugin`。如果使用截图中的 **Install Plugin from Disk…**，直接选 **dist 文件夹**。该文件夹包含清单、WASM、界面和 Agent。
2. 在受信任项目中启用插件。OpenIDEA 提示选择 Java 时，为 `process:java` 指定完整 JDK 17 或更高版本的 `bin/java`。
3. **附着已运行的 Java 应用**。打开右侧 **DebugTools → 连接**，点击工具栏最左侧的 **⊕（本地附着）**。在 **JVM Process** 列表中选择 PID 和应用名，下方 **Full name** 显示所选进程的启动入口。可以直接键入名称或 PID 筛选，点 **Attach** 即可附着。方法页与热重载窗口的 **本地附着** 打开同一列表。首次使用须允许插件的 `java.agent` 权限。插件加载随包提供的 Agent，自动连接并保存实际端口。
4. **启动新应用**。Application、Spring Boot 或 JAR Application 的运行菜单提供 **Run with DebugTools**。已加载 DebugTools 的 JVM 也可以从连接页的端口入口连接。默认启动端口为 HTTP 22222、TCP 12345。使用 JBR 17、21 或 25 时，两个 DebugTools 启动入口都会自动传入增强类重定义和原版的模块开放参数。这些参数在 JVM 启动时生效。

## 调用方法

点击 Java 方法声明行号旁的蓝色圆圈图标 ![快速调试](web/request_full.svg)，或在方法中右键选择 **快速调试**（Ctrl+Shift+M），即可打开该方法的页签。在插件设置的「行头执行方法按钮」中可切换图标显示。右侧工作台依次提供连接、方法调用、调用历史、SQL 历史、设置和项目 Spring MVC 接口搜索。连接页可验证并保存本机端口，方法页可打开多个方法，切换时保留参数和上次结果。点击某次调用历史可恢复那一次的请求表单。命令搜索中的 **在独立窗口调用方法** 可单独打开调用面板。

1. 在上方的应用下拉框选择已连接的 JVM，核对 PID、ClassLoader 和方法签名。悬停可看完整类型名。同名方法按运行中的 JVM 提供的参数类型区分。
2. 在 **Param** 编辑参数。首次打开时自动填入可从项目源码读取的实体字段和继承字段。再次打开会恢复已保存的请求。在对象内键入字段名前缀或按 Ctrl+Space 会显示补全列表，包含声明类、Java 类型和源码注释。方向键选择，Enter 或 Tab 插入。行号旁可以折叠对象与数组，工具栏的 // 开关控制行尾类型和 JavaDoc 提示。工具栏也可以切换示例或导入、导出 JSON、Query 和 Path 参数。比如 `hello(String name)` 可以使用以下请求。

   ~~~json
   {"name":{"type":"simple","content":"张三"}}
   ~~~
3. **Header** 显示当前请求、连接和全局的有效请求头，同名时按这个顺序取值。**Script** 可以选择、重载项目的 `.idea/DebugTools/MethodAround/` 脚本或编辑内联 Java 环绕脚本，**XXL-JOB** 填任务参数，**Trace** 设置追踪深度、包名过滤与 SQL 选项。点击 **保存请求** 可在下次打开同一方法时恢复。源码可确定路由的 Spring Controller 方法可点击 **转 HTTP**，在方法页编辑地址、Params、Header 和 Body，点 **Send** 后查看状态、耗时、Body、Header 和 Actual Request。支持复制 cURL、导出 .http、取消请求及返回原方法草稿。单次 HTTP 请求体和响应体各限 4 MiB。
4. 点击 **运行**，或按 **⌘ Enter / Ctrl Enter**。普通返回默认打开 ToString，可切换 JSON。简单值和对象支持 Debug，展开对象时按需加载字段。异常打开 Console，可在 Debug 查看异常对象。开启 Trace 后可查看调用树。重新运行、替换结果或关闭方法页会清理其 JVM 对象和 Trace 引用，历史保留已查看的 ToString 和 JSON 文本（每种最多 256 KiB）。Reactive Streams Publisher 支持 Events 和 Aggregate，展示 Spring ServerSentEvent 元数据，保留本次调用的事件供修改路径后重算。取消或关闭正在推送的结果会取消订阅。

## 热重载

Java 应用处于 **Debug** 状态时，点击 **Tools → Compile and Reload Modified Files**、Java 编辑器右键菜单中的同名项，或 DebugTools 方法页工具栏上的热重载图标。这个动作需要可选的 `ide.commands` 权限。OpenIDEA 会保存编辑、编译项目，再将变更类加载到当前窗口支持热替换的 Java 调试会话。

在多模块项目中，可用项目级插件设置 **热重载时编译当前 Java 文件**，并将 Java Debugger 的 **Reload classes after compilation** 设为 **Always**。同一入口会使用 OpenIDEA 的 **Recompile** 编译当前 Java 文件，再由调试器自动热替换编译成功的变更类。方法页工具栏使用当前方法所属的 Java 文件。

需要手动指定文件、编译器或 ClassLoader 时，在 Java 编辑器中右键选择 **DebugTools：热部署选定文件…**，核对目标应用和加载该类的 ClassLoader。双击变更文件可查看 Git 中的版本与当前编辑内容的差异。已删除的文件仅可预览。打开的编辑器会出现在列表里，也可手动添加项目文件，或使用 **加入 Git 变更**（可选授权 `process:git`）。

- **Java 源文件**。勾选相互依赖的文件，先点 **仅编译检查**，或直接点 **热重载**。默认在目标 JVM 编译，可读取应用 ClassLoader 的依赖。选择 **本地 JDK 编译** 时，插件按目标 Java 版本编译，使用目标类的本地代码来源，并可手动填写额外 classpath（macOS 使用冒号分隔）。本地编译不运行注解处理器。两种方式都在内存中生成字节码。
- **项目资源**。选择 `src/main/resources/` 下的文件，点击 **更新资源**。单个资源最大 1 MiB，Agent 必须为所选 ClassLoader 配置唯一的本地文件系统 `watchResources` 根目录。结果逐文件显示已写入或失败，应用何时重新读取资源取决于使用它的框架。
- 一次最多提交 32 个文件。Java 编辑器支持尚未保存的修改。打开窗口后若继续修改了勾选的文件，重新打开热重载窗口即可提交新版本。部署通过 JVM 的类重定义接口替换已加载的方法体。编译产生的每个类都必须已由所选 ClassLoader 加载并可修改；新增顶层类、内部类或匿名类可能编译通过但部署失败。新增字段、修改签名等结构变更还取决于目标 JVM 的重定义能力。

## 构建和验证

构建需要完整 JDK（推荐 JDK 21）、Maven、Python 3.9+、Git、`patch` 和带 `wasm32-wasip2` 目标的 Rust 工具链。从仓库根目录开始，先构建 Agent，再打包插件。首次构建插件会下载指定版本的 OpenIDEA SDK。

~~~sh
mvn -pl debug-tools-attach -am clean package -DskipTests -Dlicense.skip=true -Dspotless.skip=true
cd debug-tools-openidea
./scripts/build.sh
~~~

安装包位于 `debug-tools-openidea/dist/`。构建脚本默认从仓库根目录读取源码和 `dist/debug-tools-agent.jar`，为 OpenIDEA 单独生成仅监听 `127.0.0.1` 的 Agent。可用 `DEBUG_TOOLS_SOURCE_ROOT` 和 `DEBUG_TOOLS_AGENT_JAR` 指定其他源码目录和 Agent 文件。两者均须与 5.4.1 版本匹配。

在 `debug-tools-openidea/` 目录中执行统一测试。脚本构建一次，再用同一安装包验证原版 SVG、行号按钮、浏览器操作、官方宿主和真实 JVM。测试会创建临时项目和进程，最后打印每组结果和安装包 SHA-256，任何一组失败都会返回非零退出码。

~~~sh
./scripts/test.py
~~~

复验已安装的同一份构建可运行 `./scripts/test.py --skip-build`，脚本会直接检查 `dist` 中的包。

界面回归需要 Node.js 和 Chrome 或 Chromium，可以用 `CHROMIUM_BIN` 指定。宿主回归需要 OpenIDEA 0.1.56 的官方 `openidea-server`（放在 PATH 上或设置 `OPENIDEA_SERVER`），以及当前 Python 环境中的 `blake3`。本地工具也可放在未提交的 `.build/test-tools/` 下。

真实 SSE 回归使用 Reactor Core 3.4.2、Reactive Streams 1.0.3、Spring Web 和 Spring Context 5.3.3。脚本从本机 Maven 缓存读取测试依赖，也可用 `DEBUGTOOLS_STREAM_CLASSPATH` 指定这些库及其传递依赖的完整 classpath。

插件使用 [GPL v3](LICENSE)。随包提供的 [CodeMirror](web/vendor/codemirror-5.65.21/LICENSE) 和 [IntelliJ Platform 图标](web/jetbrains-icons-LICENSE.txt)各自保留原有许可。
