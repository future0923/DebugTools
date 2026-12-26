package cc.debugtools.openidea;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class Bridge {
    public static void main(String[] args) {
        try {
            var form = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonObject();
            String op = form.get("op").getAsString();
            JsonObject result;
            if (op.equals("describe")) {
                result = JavaSource.describe(form.get("name").getAsString(), form.get("source").getAsString(),
                        form.get("offset").getAsInt(), form.get("methodMode").getAsBoolean(), form.getAsJsonArray("dependencies"));
            } else if (op.equals("controllerHttp")) {
                result = ControllerHttp.send(form.getAsJsonObject("request"));
            } else if (op.equals("springRoutes")) {
                result = SpringRoutes.collect(form.getAsJsonArray("files"));
            } else if (op.equals("listLocalJvms")) {
                result = LocalJvms.list();
            } else if (op.equals("checkConnections")) {
                result = AgentClient.checkConnections(form.getAsJsonArray("targets"));
            } else if (op.equals("traceLocation")) {
                result = TraceSource.locate(form);
            } else if (op.equals("attachLocalJvm")) {
                result = LocalJvms.attach(form);
            } else if (op.equals("reconnectLocalJvm")) {
                result = LocalJvms.reconnect(form);
            } else {
                var agent = new AgentClient(form.get("httpPort").getAsInt());
                result = switch (op) {
                    case "probe" -> agent.probe(form);
                    case "recentSql" -> agent.recentSql(form);
                    case "connect" -> agent.targets(form);
                    case "invoke" -> agent.invoke(form);
                    case "inspect" -> agent.inspect(form);
                    case "releaseResult" -> agent.releaseResult(form);
                    case "compile", "reload" -> agent.reload(form);
                    case "poll" -> {
                        var req = new JsonObject();
                        req.addProperty("action", "GET");
                        req.add("operationId", form.get("operationId"));
                        req.add("agentInstanceId", form.get("instance"));
                        yield agent.post("/operations", req);
                    }
                    default -> throw new IllegalArgumentException("未知操作 " + op);
                };
            }
            System.out.write(result.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.err.println(e.getMessage() == null ? e.toString() : e.getMessage());
            System.exit(1);
        }
    }
}
