# DebugTools for IntelliJ IDEA

在运行中的 JVM 内调用 Java 方法、查看 SQL 和 Trace，或热重载修改过的代码。插件支持 IntelliJ IDEA 2023.3 及以上版本。使用方式见[用户文档](https://debug-tools.cc/)，另有 [MCP 集成说明](MCP_INTEGRATION.md)和 [Windows 下的 WSL 自动附着](WSL_INTEGRATION.md)。

## 从源码构建

准备 JDK 21 和 Maven，在仓库根目录执行以下命令。首次运行 Gradle Wrapper 会下载 Gradle 和 IntelliJ Platform SDK。

```sh
mvn -pl debug-tools-attach,debug-tools-common -am clean install -DskipTests -Dlicense.skip=true -Dspotless.skip=true
cd debug-tools-idea
./gradlew test buildPlugin
```

Maven 将公共库安装到本地仓库，并将同版本的 Agent 复制到 `src/main/resources/lib/`。修改 Agent 或公共库后，重新执行 Maven 命令。Gradle 生成的插件 ZIP 位于本目录的 `dist/`，可在 IntelliJ IDEA 的 **Settings → Plugins → Install Plugin from Disk** 中安装。

## 开发与网络请求

在本目录运行 `./gradlew runIde -PdebugToolsEnv=dev` 可启动沙箱 IDE，使用 [gradle.properties](gradle.properties) 中配置的本地 API 和网页地址。打包任务使用默认的 `prod` 配置。

默认配置会访问 `https://api.debug-tools.cc` 恢复登录状态、检查更新和统计活跃情况。打开项目时及之后每 30 分钟，插件会发送安装 ID、插件版本、IDE 版本、系统类型、处理器架构和日期。已登录时请求携带登录令牌。实现见 [IdeaDailyActiveService](src/main/kotlin/io/github/future0923/debug/tools/idea/auth/service/IdeaDailyActiveService.kt)。

插件沿用仓库的 [GPL v3 许可](../LICENSE)。部分图标来自 IntelliJ Platform，详见 [Apache 2.0 许可与版权声明](src/main/resources/META-INF/jetbrains-icons-LICENSE.txt)。
