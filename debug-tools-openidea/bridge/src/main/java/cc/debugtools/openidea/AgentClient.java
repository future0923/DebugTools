package cc.debugtools.openidea;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;
import java.time.Duration;
import java.util.UUID;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Local client of the 5.4.1 Agent. No listener or automatic retry of business operations. */
final class AgentClient {
    private final int httpPort;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .proxy(HttpClient.Builder.NO_PROXY).build();

    AgentClient(int httpPort) { this.httpPort = port(httpPort); }

    private static int port(int value) {
        if (value < 1 || value > 65535) throw new IllegalArgumentException("端口必须在 1–65535 之间");
        return value;
    }

    String request(String path, JsonObject body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + httpPort + path))
                .timeout(Duration.ofSeconds(4)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() / 100 != 2) throw new IOException("Agent HTTP " + response.statusCode() + " " + response.body());
        return response.body();
    }

    JsonObject post(String path, JsonObject body) throws Exception {
        return JsonParser.parseString(request(path, body)).getAsJsonObject();
    }

    JsonObject recentSql(JsonObject form) throws Exception {
        var caps = post("/capabilities", new JsonObject());
        if (!caps.get("agentInstanceId").equals(form.get("instance"))) throw new IOException("目标 JVM 已重启，请重新连接");
        var query = new JsonObject(); query.addProperty("limit", 200);
        var rows = JsonParser.parseString(request("/sql/recent", query)).getAsJsonArray();
        // An OpenIDEA view message is limited to 8 MiB. Retain whole statements, newest first in priority.
        int first = rows.size(), bytes = 0;
        while (first > 0) {
            bytes += rows.get(first-1).toString().getBytes(StandardCharsets.UTF_8).length + 1;
            if (bytes > 7*1024*1024) break;
            first--;
        }
        var kept = new JsonArray();
        for (int i = first; i < rows.size(); i++) kept.add(rows.get(i));
        var result = new JsonObject(); result.add("records", kept); result.addProperty("omitted", first);
        return result;
    }

    JsonObject inspect(JsonObject form) throws Exception {
        var caps = post("/capabilities", new JsonObject());
        if (!caps.get("agentInstanceId").equals(form.get("instance"))) throw new IOException("目标 JVM 已重启，请重新连接");
        var query = new JsonObject();
        query.add("offsetPath", form.get("offsetPath"));
        var view = form.get("view").getAsString();
        if (view.equals("TRACE")) {
            var trace = new JsonObject();
            trace.add("value", JsonParser.parseString(request("/result/trace", query)));
            return trace;
        }
        if (view.equals("JSON")) {
            query.addProperty("printResultType","Json");
            String text = request("/result/type", query);
            if (text.isEmpty()) throw new IOException("410 RESULT_EXPIRED：对象结果已释放或过期");
            var result = new JsonObject();
            result.addProperty("valueText", text);
            return result;
        }
        query.addProperty("view", view);
        if (form.has("offset")) query.add("offset", form.get("offset"));
        query.addProperty("limit", 50);
        query.addProperty("maxDepth", 5);
        query.addProperty("maxNodes", 500);
        return post("/result/inspect", query);
    }

    JsonObject releaseResult(JsonObject form) throws Exception {
        var roots = new LinkedHashSet<String>();
        for (var field : new String[] {"offsetPath", "traceOffsetPath"}) {
            var value = form.get(field);
            if (value == null || value.isJsonNull()) continue;
            String path = value.getAsString();
            if (path.isBlank()) continue;
            if (path.length() > 512 || path.contains("/")) throw new IllegalArgumentException("只能释放结果或 Trace 的根节点");
            roots.add(path);
        }
        if (roots.isEmpty()) {
            var empty = new JsonObject();
            empty.add("results", new JsonArray());
            return empty;
        }
        var caps = post("/capabilities", new JsonObject());
        if (!caps.get("agentInstanceId").equals(form.get("instance"))) throw new IOException("目标 JVM 已重启，已跳过结果清理");
        var paths = new JsonArray();
        roots.forEach(paths::add);
        var request = new JsonObject();
        request.add("offsetPaths", paths);
        var response = post("/result/release", request);
        if (!response.has("results") || !response.get("results").isJsonArray()
                || response.getAsJsonArray("results").size() != roots.size()) {
            throw new IOException("Agent 未确认结果清理状态");
        }
        for (var item : response.getAsJsonArray("results")) {
            var receipt = item.getAsJsonObject();
            if (!receipt.has("removed") || !receipt.get("removed").isJsonPrimitive()
                    || !receipt.getAsJsonPrimitive("removed").isBoolean()
                    || !roots.remove(receipt.get("offsetPath").getAsString())) throw new IOException("结果清理回执无效");
        }
        return response;
    }

    JsonObject probe() throws Exception {
        var caps = post("/capabilities", new JsonObject());
        String application = request("/getApplicationName", new JsonObject()).strip();
        if (LocalJvms.isOpenIdeaCompiler(application)) {
            throw new IOException("该端口属于 OpenIDEA 编译服务，请选择实际运行的 Java 应用");
        }
        var result = new JsonObject();
        result.add("instance", caps.get("agentInstanceId"));
        result.add("pid", caps.get("processId"));
        result.addProperty("application", application);
        return result;
    }

    JsonObject probe(JsonObject request) throws Exception {
        var result = probe();
        if (request.has("expectedApplication") && !result.get("application").equals(request.get("expectedApplication"))) {
            throw new IOException("原端口已被其他 Java 应用占用，请重新选择目标");
        }
        if (request.has("expectedInstance") && !result.get("instance").equals(request.get("expectedInstance"))) {
            throw new IOException("所选 JVM 的 Agent 实例已变化，请刷新连接或重新附着");
        }
        return result;
    }

    static JsonObject checkConnections(JsonArray targets) throws InterruptedException {
        var checks = new ArrayList<Callable<String>>();
        for (var item : targets) {
            var target = item.getAsJsonObject();
            checks.add(() -> checkConnection(target));
        }
        var states = new JsonArray();
        if (!checks.isEmpty()) {
            var workers = Executors.newFixedThreadPool(Math.min(checks.size(), 8));
            try {
                for (var answer : workers.invokeAll(checks, 5, TimeUnit.SECONDS)) {
                    states.add(answer.isCancelled() ? "unreachable" : answer.get());
                }
            } catch (java.util.concurrent.ExecutionException error) {
                throw new IllegalStateException("无法核对 JVM 状态", error.getCause());
            } finally {
                workers.shutdownNow();
            }
        }
        var result = new JsonObject();
        result.add("states", states);
        return result;
    }

    private static String checkConnection(JsonObject target) {
        try {
            var expected = target.getAsJsonObject("data");
            long pid = expected.get("pid").getAsLong();
            var process = ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
            if (process.isEmpty()) return "stopped";
            var start = expected.get("startTime");
            if (start != null && !start.isJsonNull() && process.get().info().startInstant()
                    .filter(time -> time.toEpochMilli() != start.getAsLong()).isPresent()) return "stopped";
            if (target.has("disconnected") && target.get("disconnected").getAsBoolean()) return "disconnected";
            var actual = new AgentClient(target.get("httpPort").getAsInt()).post("/capabilities", new JsonObject());
            if (!process.get().isAlive()) return "stopped";
            return pid == actual.get("processId").getAsLong() && expected.get("instance").equals(actual.get("agentInstanceId"))
                    ? "connected" : "unreachable";
        } catch (Exception error) {
            return "unreachable";
        }
    }

    JsonObject targets(JsonObject source) throws Exception {
        var result = probe();
        if (source.has("expectedInstance") && !result.get("instance").equals(source.get("expectedInstance"))) {
            throw new IOException("所选应用已退出或重启，请重新选择本地进程。");
        }
        var query = new JsonObject();
        query.add("className", source.get("className"));
        query.addProperty("limit", 100);
        query.addProperty("methodLimit", source.has("method") ? 200 : 0);
        var classes = post("/runtime/classes", query);
        result.add("classes", classes.get("items"));
        return result;
    }

    JsonObject invoke(JsonObject form) throws Exception {
        String id = UUID.randomUUID().toString();
        var dto = new JsonObject();
        dto.addProperty("identity", id);
        dto.add("expectedAgentInstanceId", form.get("instance"));
        dto.add("targetClassName", form.get("className"));
        dto.add("targetMethodName", form.get("method"));
        dto.add("targetMethodParameterTypes", form.get("types"));
        var loader = new JsonObject();
        loader.add("identity", form.get("loader"));
        dto.add("classLoader", loader);
        var content = new JsonObject();
        var params = form.getAsJsonArray("parameters");
        if (form.has("paramText")) {
            var entries = JsonParser.parseString(form.get("paramText").getAsString()).getAsJsonObject();
            if (entries.size() != params.size()) throw new IllegalArgumentException("Param 中的参数个数与方法签名不一致");
            for (var p : params) {
                String name = p.getAsJsonObject().get("name").getAsString();
                if (!entries.has(name) || !entries.get(name).isJsonObject()) throw new IllegalArgumentException("缺少参数 " + name);
                var item = entries.getAsJsonObject(name);
                if (!item.has("type") || !item.has("content")) throw new IllegalArgumentException(name + " 需要 type 和 content");
                content.add(name, item);
            }
        } else {
            var args = form.getAsJsonArray("args");
            if (args.size() != params.size() || args.size() != form.getAsJsonArray("types").size())
                throw new IllegalArgumentException("参数个数与方法签名不一致");
            for (int i = 0; i < params.size(); i++) {
                var value = args.get(i);
                var entry = new JsonObject();
                entry.addProperty("type", value.isJsonPrimitive() ? "simple" : "json_entity");
                entry.add("content", value);
                content.add(params.get(i).getAsJsonObject().get("name").getAsString(), entry);
            }
        }
        for (String field : new String[]{"headers","initializeWebContext","xxlJobParam","traceMethodDTO"}) {
            if (form.has(field)) dto.add(field, form.get(field));
        }
        if (form.has("script") && !form.get("script").getAsString().isBlank()) {
            String script = form.get("script").getAsString();
            dto.addProperty("methodAroundContent", script);
            byte[] digest = java.security.MessageDigest.getInstance("MD5").digest(script.getBytes(StandardCharsets.UTF_8));
            dto.addProperty("methodAroundContentIdentity", java.util.HexFormat.of().formatHex(digest));
        }
        dto.add("targetMethodContent", content);
        boolean streamEvents = form.has("streamEvents") && form.get("streamEvents").getAsBoolean();
        byte[] payload = dto.toString().getBytes(StandardCharsets.UTF_8);
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port(form.get("tcpPort").getAsInt())), 2000);
            boolean declaredStream = streamEvents && form.has("streamingReturn") && form.get("streamingReturn").getAsBoolean();
            socket.setSoTimeout(declaredStream ? 0 : 20000);
            var out = new DataOutputStream(socket.getOutputStream());
            // PacketCodecNetty: magic, version, serializer, command, success flag, length.
            out.writeInt(20240508);
            out.write(new byte[]{0, 1, 3, 1});
            out.writeInt(payload.length);
            out.write(payload);
            out.flush();
            var in = new DataInputStream(socket.getInputStream());
            while (true) {
                if (in.readInt() != 20240508) throw new IOException("目标端口没有返回 DebugTools 协议帧");
                in.readUnsignedByte();
                if (in.readUnsignedByte() != 1) throw new IOException("未知的序列化格式");
                int command = in.readUnsignedByte(), flag = in.readUnsignedByte(), length = in.readInt();
                if (length < 0 || length > 8 * 1024 * 1024) throw new IOException("响应长度超限");
                byte[] frame = new byte[length];
                in.readFully(frame);
                if (command != 4 && command != 15) continue;
                var reply = JsonParser.parseString(new String(frame, StandardCharsets.UTF_8)).getAsJsonObject();
                if (!id.equals(reply.get("identity").getAsString())) continue;
                if (command == 15) {
                    if (!streamEvents) throw new IOException("此方法返回响应式流，请在方法窗口中运行");
                    socket.setSoTimeout(0);
                    System.out.write((reply.toString() + "\n").getBytes(StandardCharsets.UTF_8));
                    System.out.flush();
                    if (System.out.checkError()) throw new IOException("流式输出已关闭");
                    String event = reply.get("eventType").getAsString();
                    if (event.equals("COMPLETE") || event.equals("ERROR") || event.equals("CANCELLED")) {
                        var summary = new JsonObject();
                        summary.addProperty("streamComplete", true);
                        return summary;
                    }
                    continue;
                }
                if (flag != 1 && !form.has("paramText")) throw new IOException(reply.has("throwable") ? reply.get("throwable").getAsString() : reply.toString());
                reply.addProperty("resultFlag", flag);
                return reply;
            }
        } catch (SocketTimeoutException | EOFException e) {
            throw new IOException("未收到完整调用结果，方法可能已执行。调用 ID " + id, e);
        }
    }

    JsonObject reload(JsonObject form) throws Exception {
        String id = "op_" + System.currentTimeMillis() + "_" + UUID.randomUUID();
        var files = new JsonObject();
        boolean deploy = form.get("op").getAsString().equals("reload");
        String kind = "COMPILE";
        if (deploy && form.has("resources")) {
            kind = "RESOURCES";
            for (var item : form.getAsJsonArray("resources")) {
                var resource = item.getAsJsonObject();
                String name = resource.get("name").getAsString();
                if (files.has(name)) throw new IllegalArgumentException("重复的资源路径 " + name);
                files.add(name, resource.get("base64"));
            }
        } else if (form.has("sources")) {
            for (var item : form.getAsJsonArray("sources")) {
                var file = item.getAsJsonObject();
                String text = file.get("source").getAsString();
                String name = JavaSource.describe(file.get("name").getAsString(), text, 0, false).get("className").getAsString();
                if (files.has(name)) throw new IllegalArgumentException("重复的目标类 " + name);
                files.addProperty(name, text);
            }
        } else files.add(form.get("className").getAsString(), form.get("source"));
        if (files.isEmpty() || files.size() > 32) throw new IllegalArgumentException("请选择 1 到 32 个文件");
        if (kind.equals("COMPILE") && form.has("compiler") && form.get("compiler").getAsString().equals("local")) {
            var capabilities = post("/capabilities", new JsonObject());
            if (!capabilities.get("agentInstanceId").equals(form.get("instance"))) throw new IOException("目标 JVM 已重启，请重新连接");
            var query = new JsonObject();
            query.add("className", form.get("className"));
            query.add("classLoaderIdentity", form.get("loader"));
            query.addProperty("methodLimit", 0);
            var matches = post("/runtime/classes", query).getAsJsonArray("items");
            if (matches.size() != 1) throw new IOException("目标 ClassLoader 已失效，请重新连接");
            var paths = new LinkedHashSet<Path>();
            var location = matches.get(0).getAsJsonObject().get("codeSource");
            if (location != null && !location.isJsonNull()) {
                URI uri = URI.create(location.getAsString());
                if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getAuthority() == null) {
                    Path path = Path.of(uri);
                    if (Files.exists(path)) paths.add(path);
                }
            }
            if (form.has("classPath")) {
                for (String entry : form.get("classPath").getAsString().split(Pattern.quote(File.pathSeparator))) {
                    if (entry.isBlank()) continue;
                    Path path = Path.of(entry.trim());
                    if (!path.isAbsolute() || !Files.exists(path)) throw new IllegalArgumentException("请提供存在的绝对 classpath 路径：" + entry);
                    paths.add(path);
                }
            }
            files = LocalCompiler.compile(files, paths, capabilities.get("javaVersion").getAsString());
            if (!deploy) {
                var result = new JsonObject();
                result.add("compiledClasses", new Gson().toJsonTree(files.keySet()));
                result.addProperty("deployed", false);
                var operation = new JsonObject();
                operation.addProperty("state", "SUCCEEDED");
                operation.add("result", result);
                return operation;
            }
            kind = "CLASSES";
        }
        var submit = new JsonObject();
        submit.addProperty("action", "SUBMIT");
        submit.addProperty("operationId", id);
        submit.add("agentInstanceId", form.get("instance"));
        submit.add("classLoaderIdentity", form.get("loader"));
        submit.addProperty("kind", kind);
        submit.addProperty("deploy", deploy);
        submit.add("files", files);
        return post("/operations", submit);
    }
}
