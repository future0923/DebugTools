package cc.debugtools.openidea;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.tools.attach.AgentInitializationException;
import com.sun.tools.attach.AgentLoadException;
import com.sun.tools.attach.VirtualMachine;
import com.sun.tools.attach.VirtualMachineDescriptor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.channels.FileChannel;
import java.time.Instant;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Arrays;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.lang.model.SourceVersion;

final class LocalJvms {
    private record Names(String entry, String shortName, String fullName) {}

    private record Target(String pid, long startTime, Names names, boolean attachable) {
        JsonObject json() {
            var result = new JsonObject();
            result.addProperty("pid", pid);
            result.addProperty("startTime", startTime);
            result.addProperty("name", names.entry());
            result.addProperty("shortName", names.shortName());
            result.addProperty("fullName", names.fullName());
            result.addProperty("attachable", attachable);
            return result;
        }
    }

    private static final List<String> HIDDEN_PREFIXES = List.of("org.gradle", "worker.org.gradle", "org.jetbrains",
            "com.intellij", "jdk.jartool/", "sun.tools.jar.Main");
    private static final List<String> TOOL_PREFIXES = List.of("org.gradle.", "worker.org.gradle.", "org.jetbrains.",
            "com.intellij.", "jdk.", "sun.tools.", "com.sun.tools.", "org.eclipse.jdt.", "org.codehaus.plexus.",
            "org.apache.maven.", "org.mvndaemon.", "cc.debugtools.openidea.");
    private static final String WRAPPER = "com.intellij.rt.execution.CommandLineWrapper";
    private static final Pattern LAUNCH_FILE = Pattern.compile("(?i)\\.(?:jar|zip|java)(?=\\s|$)");
    private static final Pattern SAFE_OPTION = Pattern.compile(
            "--(?:(?:server|management\\.server)\\.port=[0-9]{1,5}"
            + "|spring\\.profiles\\.active=[a-zA-Z0-9_.-]{1,40}(?:,[a-zA-Z0-9_.-]{1,40}){0,5}"
            + "|(?:debug|trace)(?:=true|=false)?)");

    static boolean isOpenIdeaCompiler(String entry) {
        return "ai.openidea.javac.Server".equals(entry);
    }

    private static boolean javaEntry(String name) {
        String[] parts = name.split("/", -1);
        return parts.length <= 2 && Arrays.stream(parts).allMatch(SourceVersion::isName);
    }

    // The Attach descriptor flattens application argv into one string. Recover the
    // exact argument boundaries only when they match that public descriptor, excluding JVM options.
    private static List<String> applicationTokens(String display, ProcessHandle.Info info) {
        String[] argv = info.arguments().orElse(null);
        if (argv == null) return List.of();
        int end = display.length();
        for (int i = argv.length - 1; i >= 0; i--) {
            int start = end - argv[i].length();
            if (start < 0 || !display.startsWith(argv[i], start)) break;
            if (start == 0) return Arrays.asList(argv).subList(i, argv.length);
            if (display.charAt(start - 1) != ' ') break;
            end = start - 1;
        }
        return List.of();
    }

    private static boolean localWorkspacePath(String value) {
        if (value.isBlank() || value.length() > 4096 || value.chars().anyMatch(Character::isISOControl)
                || value.startsWith("//") || value.startsWith("\\\\") || value.matches(".*[=?#;&|<>$\"'`].*")) return false;
        String path = value.replace('\\', '/');
        if (path.matches("^[a-zA-Z]:/.*")) path = path.substring(2);
        if (!path.startsWith("/") || path.startsWith("//") || path.contains(":") || Arrays.asList(path.split("/")).contains("..")) return false;
        return !path.matches(".*\\s[-@]\\S.*");
    }

    private static Names displayNames(String display, ProcessHandle.Info info) {
        if (display.isEmpty() || display.startsWith("-") || display.startsWith("@")) return null;
        String first = display.split("\\s+", 2)[0];
        List<String> app = List.of();
        if (display.contains(" -data ") || (!first.equals(display) && LAUNCH_FILE.matcher(display).find())) {
            app = applicationTokens(display, info);
        }
        String entry = app.isEmpty() ? first : app.get(0);
        if (entry.equals(WRAPPER)) {
            String[] parts = display.split("\\s+", 4);
            if (parts.length < 3 || !javaEntry(parts[2])) return null;
            // Mirror IDEA's shortened-command-line normalization without reading its classpath file.
            display = entry = parts[2];
            app = List.of();
        }
        boolean file = LAUNCH_FILE.matcher(entry).find();
        if (!file && !javaEntry(entry)) {
            // Without exact argv, only extend a path when it cannot be a class followed by an argument.
            if (!app.isEmpty() || !first.contains("/") && !first.contains("\\")) return null;
            var suffix = LAUNCH_FILE.matcher(display);
            if (!suffix.find()) return null;
            entry = display.substring(0, suffix.end());
            if (entry.matches(".*\\s[-@].*")) return null;
            file = true;
        }
        if (entry.indexOf('=') >= 0 || entry.chars().anyMatch(Character::isISOControl)
                || HIDDEN_PREFIXES.stream().anyMatch(entry::startsWith)) return null;
        String shortName = file ? entry.substring(Math.max(entry.lastIndexOf('/'), entry.lastIndexOf('\\')) + 1)
                : entry.substring(Math.max(entry.lastIndexOf('.'), entry.lastIndexOf('/')) + 1);

        boolean exact = !app.isEmpty();
        var options = exact ? app.subList(1, app.size()) : Arrays.asList(display.substring(entry.length()).strip().split("\\s+"));
        boolean eclipse = entry.toLowerCase(Locale.ROOT).contains("equinox.launcher");
        StringBuilder full = new StringBuilder(entry);
        for (int i = 0; i < options.size(); i++) {
            String option = options.get(i);
            if (SAFE_OPTION.matcher(option).matches() || eclipse && option.equals("-nosplash")) {
                full.append(' ').append(option);
            } else if (exact && eclipse && option.equals("-data") && i + 1 < options.size()) {
                String path = options.get(++i);
                if (localWorkspacePath(path)) full.append(" -data ").append(path);
            } else if (!exact) {
                // Without token boundaries, remaining text could belong to a quoted secret.
                break;
            } else if (option.startsWith("-") && !option.contains("=")) {
                // Unknown option values (including credentials) must never be reinterpreted as flags.
                i++;
            }
        }
        return new Names(entry, shortName, full.toString());
    }

    static JsonObject list() {
        var items = new JsonArray();
        VirtualMachine.list().stream().map(LocalJvms::target).flatMap(Optional::stream)
                .sorted(Comparator.comparing((Target t) -> t.names().entry()).thenComparingLong(t -> Long.parseLong(t.pid())))
                .forEach(t -> items.add(t.json()));
        var result = new JsonObject();
        result.add("processes",items);
        return result;
    }

    private static Optional<Target> target(VirtualMachineDescriptor descriptor) {
        long pid;
        try { pid = Long.parseLong(descriptor.id()); } catch (NumberFormatException ignored) { return Optional.empty(); }
        if (pid <= 0 || pid == ProcessHandle.current().pid()) return Optional.empty();
        return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).flatMap(process -> {
            var info = process.info();
            if (info.user().isEmpty() || !info.user().equals(ProcessHandle.current().info().user())) return Optional.empty();
            String display = descriptor.displayName().strip();
            var names = displayNames(display, info);
            if (names == null || isOpenIdeaCompiler(names.entry()) || "hvigor-java-daemon.jar".equals(names.shortName())) {
                return Optional.empty();
            }
            String command = display.split("\\s+", 2)[0];
            String lower = display.toLowerCase(Locale.ROOT);
            // Some tools visible in the IDEA list were never eligible for this plugin's agent.
            boolean attachable = TOOL_PREFIXES.stream().noneMatch(command::startsWith)
                    && !lower.contains("equinox.launcher") && !lower.contains("gradle-launcher")
                    && !lower.contains("maven-server") && !lower.contains("kotlin-daemon")
                    && !names.shortName().toLowerCase(Locale.ROOT).matches("bridge(?:-[^ ]+)?\\.jar");
            return info.startInstant().map(Instant::toEpochMilli)
                    .map(start -> new Target(descriptor.id(), start, names, attachable));
        });
    }

    private static Target selected(JsonObject request) throws IOException {
        String pid = request.get("pid").getAsString();
        long start = request.get("startTime").getAsLong();
        Target target = VirtualMachine.list().stream().filter(d -> d.id().equals(pid))
                .map(LocalJvms::target).flatMap(Optional::stream).filter(t -> t.startTime() == start)
                .findFirst().orElseThrow(() -> new IOException("选中的 JVM 已退出或进程身份改变，请刷新列表"));
        if (!target.attachable()) throw new IOException("该工具进程仅供查看，无法附着");
        return target;
    }
    private static final String PROPERTY = "cc.debugtools.openidea.agent.";

    static JsonObject reconnect(JsonObject request) throws Exception {
        String entry = request.get("jvmEntry").getAsString();
        var targets = VirtualMachine.list().stream().map(LocalJvms::target).flatMap(Optional::stream)
                .filter(t -> t.attachable() && t.names().entry().equals(entry)).toList();
        if (targets.isEmpty()) throw new IOException("未找到正在运行的 " + entry);
        if (targets.size() != 1) throw new IOException("有多个同名进程，请选择 JVM");
        var target = targets.get(0);
        request.addProperty("pid",target.pid());
        request.addProperty("startTime",target.startTime());
        return attach(request);
    }

    static JsonObject attach(JsonObject request) throws Exception {
        var target = selected(request);
        Path bridge = Path.of(LocalJvms.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path lockPath = bridge.resolveSibling("attach-local.lock");
        try (var file = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = file.tryLock()) {
            if (lock == null) throw new IOException("本地 JVM 附着正在进行，请稍后重试");
            selected(request);
            VirtualMachine vm = attachListener(target.pid());
            try {
                selected(request);
                Properties props = vm.getSystemProperties();
                boolean reused = props.getProperty(PROPERTY + "instance") != null;
                if (!reused) {
                    // A stock premain agent has no loopback port metadata. Reattaching would disturb that session.
                    var arguments = ProcessHandle.of(Long.parseLong(target.pid())).flatMap(p -> p.info().arguments());
                    if (arguments.stream().flatMap(Arrays::stream).anyMatch(a ->
                            a.startsWith("-javaagent:") && a.toLowerCase(Locale.ROOT).contains("debug-tools"))) {
                        throw new IOException("该 JVM 已加载其他版本的 DebugTools，请用原 HTTP/TCP 端口连接");
                    }
                    int tcp = requestedPort(request,"tcpPort"), http = requestedPort(request,"httpPort");
                    if (tcp != 0 && tcp == http) throw new IOException("TCP 和 HTTP 需要不同的端口");
                    Path agent = Path.of(request.get("agentPath").getAsString());
                    if (!agent.isAbsolute() || !Files.isRegularFile(agent)) throw new IOException("未找到插件自带的 Agent");
                    agent = agent.toRealPath();
                    String expectedDigest = request.get("agentSha256").getAsString();
                    var digest = MessageDigest.getInstance("SHA-256");
                    try (var stream = Files.newInputStream(agent)) {
                        byte[] buffer = new byte[65536];
                        for (int n; (n = stream.read(buffer)) != -1;) digest.update(buffer, 0, n);
                    }
                    if (!HexFormat.of().formatHex(digest.digest()).equals(expectedDigest))
                        throw new IOException("随包 Agent 校验失败，请重新安装插件");
                    try (var jar = new JarFile(agent.toFile())) {
                        var manifest = jar.getManifest();
                        if (manifest == null || !"1".equals(manifest.getMainAttributes().getValue("DebugTools-OpenIDEA-Loopback")) ||
                                !"io.github.future0923.debug.tools.attach.DebugToolsAttach".equals(manifest.getMainAttributes().getValue("Agent-Class"))) {
                            throw new IOException("本地附着需要插件随附的回环监听 Agent");
                        }
                    }
                    try {
                        vm.loadAgent(agent.toString(), "server=true,tcpPort="+tcp+",httpPort="+http+",hotswap=true");
                    } catch (IOException | AgentLoadException | AgentInitializationException failure) {
                        // Some JDK combinations report a load error after agentmain has already completed.
                        // Never issue a second load. Only accept a confirmed agent of this process.
                        if (vm.getSystemProperties().getProperty(PROPERTY + "instance") == null) throw failure;
                    }
                    props = vm.getSystemProperties();
                }
                String instance = props.getProperty(PROPERTY + "instance");
                if (instance == null) throw new IOException("目标 JVM 尚未报告 Agent 端口，请检查目标 JVM 日志");
                int http = Integer.parseInt(props.getProperty(PROPERTY + "httpPort"));
                int tcp = Integer.parseInt(props.getProperty(PROPERTY + "tcpPort"));
                var result = new AgentClient(http).probe();
                if (!target.pid().equals(result.get("pid").getAsString()) || !instance.equals(result.get("instance").getAsString()))
                    throw new IOException("端口对应的 JVM 或 Agent 实例已经改变");
                if (tcp < 1 || tcp > 65535 || tcp == http) throw new IOException("目标 JVM 报告了无效的 TCP 端口");
                selected(request);
                result.addProperty("tcpPort",tcp); result.addProperty("httpPort",http);
                result.addProperty("startTime",target.startTime()); result.addProperty("reused",reused);
                result.addProperty("jvmEntry",target.names().entry());
                return result;
            } finally { vm.detach(); }
        }
    }

    private static int requestedPort(JsonObject request, String name) {
        int port = request.has(name) ? request.get(name).getAsInt() : 0;
        if (port < 0 || port > 65535) throw new IllegalArgumentException("端口应为 0–65535，0 表示自动分配");
        return port;
    }

    private static VirtualMachine attachListener(String pid) throws Exception {
        // Retry only the JDK listener's transient trigger-file collision, before any agent load.
        for (int attempt = 1; ; attempt++) {
            try { return VirtualMachine.attach(pid); }
            catch (IOException failure) {
                if (attempt >= 5 || !String.valueOf(failure.getMessage()).toLowerCase(Locale.ROOT).contains("file exists")) throw failure;
                Thread.sleep(200);
            }
        }
    }
}
